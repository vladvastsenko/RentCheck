package fi.vladi.rentpdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.exchange.*
import fi.vladi.rentpdf.media.PhotoStore
import fi.vladi.rentpdf.pdf.PdfOptions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class ExchangeTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val ctx=instrumentation.targetContext
    private fun stage()=File(ctx.cacheDir,"exchange-test-"+newId()).apply{mkdirs()}
    private fun fixture(name:String):PortableSession=instrumentation.context.assets.open(name).use{Container.extract(it,stage())}
    private fun bytes(s:PortableSession)=ByteArrayOutputStream().also{Container.write(s,it)}.toByteArray()
    private fun roundtrip(s:PortableSession)=Container.extract(ByteArrayInputStream(bytes(s)),stage())
    private val ink=listOf(listOf(Point(.1f,.2f),Point(.8f,.8f)))
    @Test fun draftStructureAndAssetsRoundTripWithoutChangingFrozenRevision(){
        val original=fixture("v1-ready.rentpdf")
        val draft=roundtrip(original)
        try{
            draft.revise()
            val oldHash=original.hash
            draft.addRoom(RoomKind.KITCHEN,"New kitchen")
            val room=draft.current.rooms.last().room
            draft.renameRoom(room.id,"Renamed kitchen")
            draft.addItem(room.id,ElementKind.OTHER,"Door seal")
            val item=draft.current.rooms.last().items.last().item
            draft.editItem(item.copy(condition="DAMAGED",comment="Crack",damageSize="2 cm",needsRepair=true,repairCost="50",repairDue="2027-01-02",repairStatus="Pending"))
            val bmp=Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888)
            val png=ByteArrayOutputStream();bmp.compress(Bitmap.CompressFormat.PNG,100,png);bmp.recycle()
            val evidence=png.toByteArray()
            draft.addPhoto(item.id,evidence.inputStream())
            val photo=draft.current.rooms.last().items.last().photos.single()
            draft.copyRoom(room.id,"Second kitchen")
            val copy=draft.current.rooms.last()
            assertTrue(copy.items.all{it.item.condition=="UNCHECKED"&&it.photos.isEmpty()})
            val record=HandoverRecord(inspectionId=draft.current.inspection.id,category="INVENTORY",label="Fridge",manufacturer="Example",recordDate="2027-01-02")
            draft.putRecord(record);draft.putRecord(record.copy(serialNumber="A1"))
            draft.addRecordPhoto(record.id,evidence.inputStream())
            draft.removePhoto(item.id,photo.id)
            assertTrue(draft.file(photo.original).exists()) // record still references the bytes
            draft.addAttachment("A","text/plain","example".byteInputStream())
            draft.addAttachment("B","text/plain","example".byteInputStream())
            val attachments=draft.document.getJSONArray("attachments").objects()
            val path=attachments.last().text("path")
            draft.removeAttachment(attachments.lastIndex)
            assertTrue(draft.file(path).exists())
            val reopened=roundtrip(draft)
            try{
                assertEquals("Renamed kitchen",reopened.current.rooms.first{it.room.id==room.id}.room.name)
                assertEquals("2 cm",reopened.current.rooms.first{it.room.id==room.id}.items.single{it.item.id==item.id}.item.damageSize)
                assertEquals("A1",reopened.current.records.single{it.id==record.id}.serialNumber)
                reopened.removeRoom(copy.room.id)
                reopened.removeItem(item.id)
                reopened.removeRecord(record.id)
                assertFalse(reopened.file(photo.original).exists())
                reopened.removeAttachment(reopened.document.getJSONArray("attachments").length()-1)
                assertFalse(reopened.file(path).exists())
                reopened.prepare()
                assertThrows(IllegalStateException::class.java){reopened.removeRoom(room.id)}
                assertThrows(IllegalStateException::class.java){reopened.putRecord(record)}
                roundtrip(reopened).close()
            }finally{reopened.close()}
            assertEquals(oldHash,original.hash);assertEquals(oldHash,original.contentHash())
        }finally{draft.close();original.close()}
    }
    @Test fun canonicalFixtureParallelMergeAndConflict()=runBlocking{
        val a=fixture("v1-signed-a.rentpdf")
        val b=fixture("v1-signed-b.rentpdf")
        val conflict=fixture("v1-signed-conflict.rentpdf")
        val different=fixture("v1-different-revision.rentpdf")
        try{
            val expected=instrumentation.context.assets.open("canonical-payload.sha256").bufferedReader().use{it.readText().trim()}
            assertEquals(expected,a.hash);assertEquals(a.hash,b.hash);assertEquals(DocumentStatus.PARTIAL,a.status)
            a.merge(b);assertEquals(3,a.signed.size);assertEquals(DocumentStatus.SIGNED,a.status)
            a.merge(b);assertEquals(3,a.signed.size)
            assertThrows(ExchangeConflict::class.java){a.merge(conflict)}
            assertThrows(ExchangeConflict::class.java){a.merge(different)}
            assertEquals(3,a.signed.size)
            val reopened=roundtrip(a)
            try{
                assertEquals(expected,reopened.hash);assertEquals(DocumentStatus.SIGNED,reopened.status)
                val pdf=finalPdf(ctx,reopened,PdfOptions("en","fi","A4",4))
                try{PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use{assertTrue(it.pageCount>=2)}}finally{pdf.delete()}
            }finally{reopened.close()}
        }finally{listOf(a,b,conflict,different).forEach{it.close()}}
    }
    @Test fun sequentialMultiPartySigningLocksContentAndPersistsPng(){
        val s=fixture("v1-ready.rentpdf")
        try{
            s.revise();s.prepare()
            val ids=s.parties.map{it.id("id")}
            val revision=s.revision
            val hash=s.hash
            s.useDevice(testDevice("A"))
            assertThrows(IllegalArgumentException::class.java){s.sign(ids[0],ink,false)}
            s.sign(ids[0],ink,true)
            assertEquals(hash,s.hash)
            assertThrows(IllegalStateException::class.java){s.editItem(s.current.rooms.first().items.first().item.id,"DAMAGED","Changed")}
            assertThrows(IllegalStateException::class.java){s.sign(ids[0],ink,true)}
            assertThrows(IllegalStateException::class.java){s.sign(ids[1],ink,true)}
            assertThrows(IllegalStateException::class.java){s.reject(ids[2],"Wrong device")}
            val first=s.decision(ids[0])!!
            val png=BitmapFactory.decodeFile(s.file(first.text("path")).path)
            try{assertTrue(png.hasAlpha());assertEquals(0,png.getPixel(0,0) ushr 24)}finally{png.recycle()}
            val remote=roundtrip(s)
            try{
                remote.useDevice(testDevice("B"));remote.sign(ids[1],ink,true)
                assertFalse(remote.canDecide(ids[2]))
                val third=roundtrip(remote)
                try{third.useDevice(testDevice("C"));third.sign(ids[2],ink,true);remote.merge(third)}finally{third.close()}
                s.merge(remote);assertEquals(DocumentStatus.SIGNED,s.status)
                val oldHash=s.hash
                val revised=roundtrip(s)
                try{
                    revised.revise();assertEquals(revision+1,revised.revision);assertNotEquals(oldHash,revised.hash);assertTrue(revised.signed.isEmpty())
                    assertEquals(3,s.signed.size);assertEquals(DocumentStatus.DRAFT,revised.status)
                    revised.editItem(revised.current.rooms.first().items.first().item.id,"DAMAGED","New comment")
                    assertEquals("DAMAGED",revised.current.rooms.first().items.first().item.condition)
                    assertEquals("GOOD",s.current.rooms.first().items.first().item.condition)
                }finally{revised.close()}
            }finally{remote.close()}
        }finally{s.close()}
    }
    @Test fun readyButUnsignedContentCannotBeRehashedOnSave(){
        val s=fixture("v1-ready.rentpdf")
        try{
            s.document.getJSONObject("inspection").put("address","Tampered before signature")
            assertThrows(IllegalArgumentException::class.java){Container.write(s,ByteArrayOutputStream())}
        }finally{s.close()}
    }
    @Test fun encryptedEnvelopeRoundTripAndWrongPassword(){
        val zip=instrumentation.context.assets.open("v1-ready.rentpdf").use{it.readBytes()}
        val password="Test-ÄΩ-12345"
        // Independent PBKDF2-HMAC-SHA256 test vector, one iteration.
        val expected="120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b"
        assertEquals(expected,Envelope.key("password","salt".toByteArray(),1).joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')})
        val encrypted=ByteArrayOutputStream().also{Envelope.encrypt(zip.inputStream(),it,password)}.toByteArray()
        val temp=File(ctx.cacheDir,"decrypt-test-"+newId())
        try{
            assertThrows(PasswordRequired::class.java){Envelope.decode(encrypted.inputStream(),null,temp)}
            assertThrows(Exception::class.java){Envelope.decode(encrypted.inputStream(),"wrong password",temp)}
            val golden=instrumentation.context.assets.open("v1-encrypted.rentpdf").use{Envelope.decode(it,password,temp).use{zipStream->Container.extract(zipStream,stage())}}
            try{assertEquals(3,golden.parties.size)}finally{golden.close()}
            val s=Envelope.decode(encrypted.inputStream(),password,temp).use{Container.extract(it,stage())}
            try{assertEquals(3,s.parties.size)}finally{s.close()}
        }finally{temp.delete()}
    }
    @Test fun invalidContainerRejectsTraversalCorruptionAndTampering(){
        val malicious=ByteArrayOutputStream().also{out->ZipOutputStream(out).use{z->z.putNextEntry(ZipEntry("../outside"));z.write(1);z.closeEntry()}}.toByteArray()
        // Android 14+ may reject traversal in ZipFile itself before our path validator.
        assertThrows(Exception::class.java){Container.extract(ByteArrayInputStream(malicious),stage())}
        val good=instrumentation.context.assets.open("v1-ready.rentpdf").use{it.readBytes()}
        assertThrows(Exception::class.java){Container.extract(ByteArrayInputStream(good.copyOf(good.size/2)),stage())}
        val damaged=good.copyOf()
        val pngMagic=byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a)
        val index=(0..damaged.size-pngMagic.size).first{at->pngMagic.indices.all{damaged[at+it]==pngMagic[it]}}
        damaged[index+10]=(damaged[index+10].toInt() xor 127).toByte()
        assertThrows(Exception::class.java){Container.extract(ByteArrayInputStream(damaged),stage())}
        val s=fixture("v1-signed-a.rentpdf")
        try{
            s.document.getJSONObject("inspection").put("address","Tampered")
            assertThrows(IllegalArgumentException::class.java){Container.validate(s)}
            assertThrows(IllegalArgumentException::class.java){Container.write(s,ByteArrayOutputStream())}
        }finally{s.close()}
    }
    @Test fun localCreationDraftEditingAndStoreReopen()=runBlocking{
        val p=Property(name="Exchange test",owner="Owner",tenant="Tenant")
        val i=Inspection(propertyId=p.id,kind="MOVE_IN",propertyName=p.name,address="Street",owner=p.owner,tenant=p.tenant)
        val r=InspectionRoom(inspectionId=i.id,sourceId=newId(),kind="KITCHEN")
        val item=Item(roomId=r.id,logicalId="FLOOR",kind="FLOOR")
        val record=HandoverRecord(inspectionId=i.id,category=RecordKind.KEY.name,label="Key",recordDate="2026-01-02")
        val detail=InspectionDetails(i.copy(observedDate="2026-01-01"),listOf(RoomItems(r,listOf(ItemPhotos(item,emptyList())))),listOf(record),emptyList())
        val store=ExchangeStore(ctx)
        val id=store.create(detail,null,PhotoStore(ctx))
        try{
            val s=store.open(id)
            try{
                assertEquals(2,s.parties.size);assertTrue(s.editable)
                s.addParty("Witness",PartyRole.WITNESS,"")
                assertEquals("2026-01-01",s.current.inspection.observedDate)
                s.setInspectionDate("2026-01-03")
                s.setRecordDate(record.id,"2026-01-04")
                s.editItem(item.id,"GOOD","Checked","2026-02-15")
                val bmp=Bitmap.createBitmap(2000,2000,Bitmap.Config.ARGB_8888)
                val png=ByteArrayOutputStream();bmp.compress(Bitmap.CompressFormat.PNG,100,png);bmp.recycle()
                s.addPhoto(item.id,ByteArrayInputStream(png.toByteArray()))
                assertEquals(1,s.current.rooms.first().items.first().photos.size)
                s.addAttachment("Test notes","text/plain","example".byteInputStream())
                assertEquals(1,s.document.getJSONArray("attachments").length())
                s.prepare();s.sign(s.parties.first().id("id"),ink,true)
                store.save(id,s)
            }finally{s.close()}
            val restored=ExchangeStore(ctx).open(id)
            try{
                assertEquals(DocumentStatus.PARTIAL,restored.status);assertEquals(3,restored.parties.size)
                assertEquals("Checked",restored.current.rooms.first().items.first().item.comment)
                assertEquals("2026-02-15",restored.current.rooms.first().items.first().item.repairDue)
                assertEquals("2026-01-03",restored.current.inspection.observedDate)
                assertEquals("2026-01-04",restored.current.records.single().recordDate)
                assertTrue(runCatching{restored.setRecordDate(record.id,"2026-02-01")}.isFailure)
                assertTrue(runCatching{restored.setInspectionDate("2026-02-01")}.isFailure)
                val outcome=store.import(store.saved(id).inputStream().use{it.readBytes()}.inputStream())
                assertEquals(ImportResult.Accepted(id),outcome)
                assertFalse(restored.canDecide(restored.parties[1].id("id")))
                assertThrows(IllegalStateException::class.java){restored.reject(restored.parties[1].id("id"),"Not agreed")}
                restored.useDevice(testDevice("remote-reject"))
                restored.reject(restored.parties[1].id("id"),"Not agreed")
                assertEquals(DocumentStatus.REJECTED,restored.status)
            }finally{restored.close()}
        }finally{store.saved(id).delete()}
    }
}
