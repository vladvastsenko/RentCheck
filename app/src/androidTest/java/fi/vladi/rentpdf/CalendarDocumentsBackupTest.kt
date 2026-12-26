package fi.vladi.rentpdf

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentpdf.backup.*
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.documents.DocumentStore
import fi.vladi.rentpdf.exchange.Canonical
import java.io.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CalendarDocumentsBackupTest {
    @Test fun backupRoundTripAndConflictAreNonDestructive()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val source=Room.inMemoryDatabaseBuilder(ctx,RentDatabase::class.java).build()
        val dest=Room.inMemoryDatabaseBuilder(ctx,RentDatabase::class.java).build()
        val a=File(ctx.cacheDir,"test-backup-"+newId()).apply{mkdirs()}
        val b=File(ctx.cacheDir,"test-restore-"+newId()).apply{mkdirs()}
        try{
            val repo=Repository(source)
            val p=Property(name="Apartment",leaseStart="2026-12-25")
            repo.dao.saveProperty(p)
            val check=repo.start(p.id,CheckKind.MOVE_IN,null)
            val room=repo.addInspectionRoom(check,RoomKind.KITCHEN,"Kitchen")
            val item=repo.dao.load(check)!!.rooms.single().items.first().item
            repo.update(item.copy(comment="Existing evidence",condition="GOOD"))
            val photoId=newId()
            val photoDir=File(a,"photos").apply{mkdirs()}
            val original=File(photoDir,"$photoId-original.img").apply{writeText("original bytes")}
            val preview=File(photoDir,"$photoId-preview.jpg").apply{writeText("preview bytes")}
            repo.addPhoto(Photo(id=photoId,itemId=item.id,original=original.name,preview=preview.name,sha256=Canonical.hash(original)))
            val e=CalendarEvent(propertyId=p.id,kind="MAINTENANCE",title="Service",date="2026-12-25")
            repo.dao.saveEvent(e)
            val documentId=newId()
            val document=File(File(File(a,"documents"),documentId).apply{mkdirs()},"Lease.pdf").apply{writeText("document bytes")}
            repo.dao.insertDocument(ImportedDocument(id=documentId,propertyId=p.id,name=document.name,mime="application/pdf",size=document.length(),sha256=Canonical.hash(document)))
            val report=File(File(File(a,"reports"),newId()).apply{mkdirs()},"Report.pdf").apply{writeText("report")}
            File(report.parentFile,"property.id").writeText(p.id)
            val encrypted=ByteArrayOutputStream()
            BackupStore(ctx,source,a).export(encrypted,"backup-password")
            val bytes=encrypted.toByteArray()
            val restore=BackupStore(ctx,dest,b)
            assertTrue(runCatching{restore.restore(bytes.inputStream(),"wrong-password")}.isFailure)
            assertTrue(dest.dao().properties().first().isEmpty())
            val result=restore.restore(bytes.inputStream(),"backup-password")
            assertTrue(result.inserted>0);assertEquals(5,result.files)
            assertEquals("Existing evidence",dest.dao().load(check)!!.rooms.single().items.first{it.item.id==item.id}.item.comment)
            assertEquals(e,dest.dao().events().first().single())
            assertEquals(documentId,dest.dao().documents().first().single().id)
            assertEquals(Canonical.hash(original),Canonical.hash(File(File(b,"photos"),original.name)))
            assertEquals(Canonical.hash(document),Canonical.hash(File(b,"documents/$documentId/Lease.pdf")))
            val repeated=restore.restore(bytes.inputStream(),"backup-password");assertEquals(0,repeated.inserted);assertEquals(0,repeated.files)
            dest.dao().saveProperty(p.copy(name="Different existing name"))
            assertTrue(runCatching{restore.restore(bytes.inputStream(),"backup-password")}.exceptionOrNull() is BackupConflict)
            assertEquals("Different existing name",dest.dao().property(p.id)!!.name)
            assertEquals(e,dest.dao().events().first().single())
        }finally{source.close();dest.close();a.deleteRecursively();b.deleteRecursively()}
    }
    @Test fun versionThreeIncludesOnlyReferencedLogoAndPresentation()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val source=Room.inMemoryDatabaseBuilder(ctx,RentDatabase::class.java).build()
        val dest=Room.inMemoryDatabaseBuilder(ctx,RentDatabase::class.java).build()
        val a=File(ctx.cacheDir,"test-profile-"+newId()).apply{mkdirs()}
        val b=File(ctx.cacheDir,"test-profile-"+newId()).apply{mkdirs()}
        try{
            val logo=newId()+".png"
            val folder=File(a,"pdf-profile").apply{mkdirs()}
            val bitmap=android.graphics.Bitmap.createBitmap(32,32,android.graphics.Bitmap.Config.ARGB_8888)
            try{File(folder,logo).outputStream().use{assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}}finally{bitmap.recycle()}
            val unused=newId()+".png";File(folder,unused).writeText("unused")
            val profile=BackupPresentation.from(Settings("Vlad","dark","ru","fi","en",remindersEnabled=true,pdfProfile=PdfProfile(preparedBy="Inspector",logo=logo,photosPerPage=6)))
            val out=ByteArrayOutputStream()
            BackupStore(ctx,source,a).export(out,"backup-password",profile)
            val result=BackupStore(ctx,dest,b).restore(out.toByteArray().inputStream(),"backup-password")
            assertEquals(profile,result.presentation);assertEquals(1,result.files)
            assertEquals(Canonical.hash(File(folder,logo)),Canonical.hash(File(b,"pdf-profile/$logo")))
            assertFalse(File(b,"pdf-profile/$unused").exists())
            val badProfile=profile.json().put("device_auth",true)
            assertTrue(runCatching{BackupPresentation.parse(badProfile)}.isFailure)
            val unsafe=profile.json().apply{getJSONObject("profile").put("logo","../private.png")}
            assertTrue(runCatching{BackupPresentation.parse(unsafe)}.isFailure)
        }finally{source.close();dest.close();a.deleteRecursively();b.deleteRecursively()}
    }
    @Test fun versionFourRestoresTemplatesAndSnapshotMarker()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val source=Room.inMemoryDatabaseBuilder(ctx,RentDatabase::class.java).build()
        val dest=Room.inMemoryDatabaseBuilder(ctx,RentDatabase::class.java).build()
        val a=File(ctx.cacheDir,"test-templates-"+newId()).apply{mkdirs()}
        val b=File(ctx.cacheDir,"test-templates-"+newId()).apply{mkdirs()}
        try{
            val repo=Repository(source);val p=Property(name="Example");repo.dao.saveProperty(p)
            val t=InspectionTemplate(name="Entry",layout=TemplateCodec.encode(listOf(TemplateRoom.standard(RoomKind.ENTRY))))
            repo.saveTemplate(t,Entitlement(Plan.PREMIUM))
            val id=repo.start(p.id,CheckKind.MOVE_IN,null,entitlement=Entitlement(Plan.PREMIUM),templateId=t.id)
            val out=ByteArrayOutputStream();BackupStore(ctx,source,a).export(out,"backup-password")
            val restore=BackupStore(ctx,dest,b)
            val result=restore.restore(out.toByteArray().inputStream(),"backup-password")
            assertTrue(result.inserted>0)
            assertEquals(t,dest.dao().inspectionTemplate(t.id))
            assertEquals(t.id,dest.dao().inspection(id)!!.layoutTemplateId)
            assertEquals(0,restore.restore(out.toByteArray().inputStream(),"backup-password").inserted)
            val invalid=t.copy(layout=t.layout.replace("ENTRY","NOT_A_ROOM"))
            assertTrue(runCatching{TemplateCodec.validate(invalid)}.isFailure)
        }finally{source.close();dest.close();a.deleteRecursively();b.deleteRecursively()}
    }
    @Test fun propertyPhotoOriginalIsValidatedAndSurvivesEncryptedBackup()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val source=Room.inMemoryDatabaseBuilder(ctx,RentDatabase::class.java).build()
        val dest=Room.inMemoryDatabaseBuilder(ctx,RentDatabase::class.java).build()
        val a=File(ctx.cacheDir,"test-property-photo-"+newId()).apply{mkdirs()}
        val b=File(ctx.cacheDir,"test-property-photo-"+newId()).apply{mkdirs()}
        val store=DocumentStore(ctx)
        var imported:ImportedDocument?=null
        try{
            val p=Property(name="Apartment");val other=Property(name="Other")
            source.dao().saveProperty(p);source.dao().saveProperty(other)
            val bitmap=android.graphics.Bitmap.createBitmap(64,48,android.graphics.Bitmap.Config.ARGB_8888)
            val output=ByteArrayOutputStream()
            try{assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output))}finally{bitmap.recycle()}
            val bytes=output.toByteArray()
            val photo=store.importPropertyPhoto(bytes.inputStream(),"Interior.png",p.id);imported=photo
            assertEquals("image/png",photo.mime)
            assertArrayEquals(bytes,store.file(photo).readBytes())
            assertTrue(store.verify(photo))
            assertTrue(runCatching{store.importPropertyPhoto("not an image".byteInputStream(),"Fake.jpg",p.id)}.isFailure)
            source.dao().insertDocument(photo)
            assertEquals(photo,source.dao().propertyPhotos(p.id).first().single())
            assertTrue(source.dao().propertyPhotos(other.id).first().isEmpty())
            val asset=File(a,"documents/${photo.id}/${photo.name}")
            asset.parentFile!!.mkdirs();store.file(photo).copyTo(asset)
            val encrypted=ByteArrayOutputStream();BackupStore(ctx,source,a).export(encrypted,"backup-password")
            BackupStore(ctx,dest,b).restore(encrypted.toByteArray().inputStream(),"backup-password")
            val restored=dest.dao().propertyPhotos(p.id).first().single()
            assertEquals(photo,restored)
            assertArrayEquals(bytes,File(b,"documents/${photo.id}/${photo.name}").readBytes())
            store.file(photo).appendText("changed")
            assertFalse(store.verify(photo))
        }finally{imported?.let(store::discard);source.close();dest.close();a.deleteRecursively();b.deleteRecursively()}
    }
    @Test fun folderBackupRequiresPersistedWritePermission(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val folder=BackupFolder(ctx.contentResolver)
        val local=android.net.Uri.parse("file:///data")
        val missing=android.net.Uri.parse("content://fi.vladi.nonexistent/tree/folder")
        val file=File.createTempFile("test-folder-", ".rentbackup",ctx.cacheDir)
        try{
            file.writeText("encrypted backup fixture")
            assertFalse(folder.hasWriteAccess(local))
            assertFalse(folder.hasWriteAccess(missing))
            assertTrue(runCatching{folder.save(missing,file)}.isFailure)
            assertTrue(runCatching{folder.save(local,file)}.isFailure)
        }finally{file.delete()}
    }
    @Test fun documentImportCopiesAndHashesWithoutOverwriting(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val store=DocumentStore(ctx)
        val bytes="lease document".toByteArray()
        val a=store.importStream(bytes.inputStream(),"../Contract.pdf","application/pdf",null)
        val b=store.importStream("other".byteInputStream(),"../Contract.pdf","application/pdf",null)
        try{
            assertEquals(a.name,b.name);assertNotEquals(store.file(a),store.file(b))
            assertEquals(Canonical.hash(bytes),a.sha256);assertArrayEquals(bytes,store.file(a).readBytes())
            assertTrue(runCatching{store.importStream(ByteArrayInputStream(byteArrayOf()),"Empty.pdf","application/pdf",null)}.isFailure)
        }finally{store.discard(a);store.discard(b)}
    }
}
