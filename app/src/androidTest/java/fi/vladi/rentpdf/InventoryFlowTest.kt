package fi.vladi.rentpdf

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import fi.vladi.rentpdf.backup.BackupStore
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.exchange.*
import fi.vladi.rentpdf.media.*
import fi.vladi.rentpdf.pdf.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(AndroidJUnit4::class)
class InventoryFlowTest{
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun inventoryPhotosRevisionBackupAndPortableReport()=runBlocking{
        val db=Room.inMemoryDatabaseBuilder(context,RentDatabase::class.java).build()
        val restored=Room.inMemoryDatabaseBuilder(context,RentDatabase::class.java).build()
        val repo=Repository(db);val store=PhotoStore(context);val exchange=ExchangeStore(context)
        val a=File(context.cacheDir,"inventory-backup-"+newId()).apply{mkdirs()}
        val b=File(context.cacheDir,"inventory-restore-"+newId()).apply{mkdirs()}
        val image=File(a,"sample.png")
        val bitmap=Bitmap.createBitmap(640,320,Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(Color.WHITE)
        image.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        var imported:Photo?=null
        var slot:String?=null
        var report:File?=null
        try{
            val p=Property(name="Inventory test",currency="EUR");repo.dao.saveProperty(p)
            val id=repo.start(p.id,CheckKind.MOVE_IN,null)
            val record=HandoverRecord(inspectionId=id,category="INVENTORY",label="Fridge",inventoryKind="APPLIANCES",manufacturer="Example",model="RX",serialNumber="A123",barcode="12345",estimatedValue="120.50",valueCurrency="EUR",quantity="1",condition="GOOD")
            repo.saveRecord(record)
            val photo=store.importPhoto(record.id,Uri.fromFile(image)).also{imported=it}
            repo.addRecordPhoto(photo)
            val source=repo.dao.load(id)!!
            assertEquals(record,source.records.single());assertEquals(photo.sha256,source.recordPhotos.single().sha256)
            assertTrue(store.verify(photo))
            // Backup must preserve all metadata and actual evidence files.
            val media=File(a,"photos").apply{mkdirs()}
            listOf(photo.original,photo.preview).forEach{store.file(it).copyTo(File(media,it))}
            val encoded=ByteArrayOutputStream();BackupStore(context,db,a).export(encoded,"inventory-password")
            BackupStore(context,restored,b).restore(encoded.toByteArray().inputStream(),"inventory-password")
            assertEquals(record,restored.dao().load(id)!!.records.single())
            assertEquals(photo.sha256,restored.dao().load(id)!!.recordPhotos.single().sha256)
            repo.finish(id)
            assertTrue(runCatching{repo.saveRecord(record.copy(model="changed"))}.isFailure)
            assertTrue(runCatching{repo.removeRecordPhoto(photo)}.isFailure)
            val revision=repo.revise(id)
            val revised=repo.dao.load(revision)!!
            assertEquals(record.logicalId,revised.records.single().logicalId)
            val revisedPhoto=revised.recordPhotos.single().asPhoto()
            assertFalse(repo.removeRecordPhoto(revisedPhoto))
            assertTrue(store.verify(photo))
            val out=repo.start(p.id,CheckKind.MOVE_OUT,id)
            val outgoing=repo.dao.load(out)!!
            assertEquals("A123",outgoing.records.single().serialNumber)
            assertEquals("UNCHECKED",outgoing.records.single().condition);assertTrue(outgoing.recordPhotos.isEmpty())
            slot=exchange.create(repo.dao.load(id)!!,null,store)
            val session=exchange.open(slot!!)
            try{
                assertEquals(3,session.manifest.getInt("formatVersion"))
                assertEquals("RX",session.current.records.single().model)
                assertEquals(photo.sha256,session.current.recordPhotos.single().sha256)
                session.manifest.put("formatVersion",1);assertTrue(runCatching{Container.validate(session)}.isFailure)
                session.manifest.put("formatVersion",3)
                session.editRecord(session.current.records.single().copy(note="Verified locally"))
                image.inputStream().use{session.addRecordPhoto(record.id,it)}
                session.addParty("Owner",PartyRole.OWNER,"");session.addParty("Tenant",PartyRole.TENANT,"")
                session.prepare()
                assertTrue(runCatching{session.editRecord(record)}.isFailure)
                val ink=listOf(listOf(fi.vladi.rentpdf.data.Point(.1f,.2f),fi.vladi.rentpdf.data.Point(.8f,.8f)))
                session.parties.forEachIndexed{index,p->session.useDevice(testDevice("inventory-$index"));session.sign(p.getString("id"),ink,true)}
                val pdf=finalPdf(context,session,PdfOptions("ru","en"));report=pdf
                PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use{assertTrue(it.pageCount>=3)}
                val zip=ByteArrayOutputStream();Container.write(session,zip)
                val stage=File(context.cacheDir,"inventory-roundtrip-"+newId()).apply{mkdirs()}
                val reopened=Container.extract(zip.toByteArray().inputStream(),stage)
                try{assertTrue(reopened.allSigned);assertEquals(2,reopened.current.recordPhotos.size);assertEquals("Verified locally",reopened.current.records.single().note)}finally{reopened.close()}
            }finally{session.close()}
        }finally{report?.parentFile?.deleteRecursively();slot?.let{exchange.saved(it).delete()};imported?.let(store::discard);db.close();restored.close();a.deleteRecursively();b.deleteRecursively()}
    }
    @Test fun legacyV1BackupRestoresWithEmptyInventoryExtensions()=runBlocking{
        val source=Room.inMemoryDatabaseBuilder(context,RentDatabase::class.java).build()
        val dest=Room.inMemoryDatabaseBuilder(context,RentDatabase::class.java).build()
        val a=File(context.cacheDir,"legacy-src-"+newId()).apply{mkdirs()}
        val b=File(context.cacheDir,"legacy-dst-"+newId()).apply{mkdirs()}
        try{
            val repo=Repository(source);val p=Property(name="Legacy");repo.dao.saveProperty(p)
            val id=repo.start(p.id,CheckKind.MOVE_IN,null)
            val r=HandoverRecord(inspectionId=id,category="INVENTORY",label="Old chair",quantity="1")
            repo.saveRecord(r)
            val encoded=ByteArrayOutputStream();BackupStore(context,source,a).export(encoded,"legacy-password")
            val zip=ByteArrayOutputStream();fi.vladi.rentpdf.backup.BackupCipher.decrypt(encoded.toByteArray().inputStream(),zip,"legacy-password")
            val files=linkedMapOf<String,ByteArray>()
            java.util.zip.ZipInputStream(zip.toByteArray().inputStream()).use{input->
                while(true){val e=input.nextEntry?:break;files[e.name]=input.readBytes()}
            }
            val data=org.json.JSONObject(String(files.getValue("data.json"),Charsets.UTF_8))
            val tables=data.getJSONObject("tables");tables.remove("record_photos")
            val rows=tables.getJSONArray("handover");for(i in 0 until rows.length())inventoryFields.forEach{rows.getJSONObject(i).remove(it)}
            data.put("version",1);val bytes=data.toString().toByteArray(Charsets.UTF_8);files["data.json"]=bytes
            val manifest=org.json.JSONObject(String(files.getValue("manifest.json"),Charsets.UTF_8))
            manifest.put("version",1).put("dataSha256",Canonical.hash(bytes)).put("dataSize",bytes.size)
            files["manifest.json"]=manifest.toString().toByteArray(Charsets.UTF_8)
            val oldZip=ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(oldZip).use{out->files.forEach{(n,v)->out.putNextEntry(java.util.zip.ZipEntry(n));out.write(v);out.closeEntry()}}
            val old=ByteArrayOutputStream();fi.vladi.rentpdf.backup.BackupCipher.encrypt(oldZip.toByteArray().inputStream(),old,"legacy-password")
            BackupStore(context,dest,b).restore(old.toByteArray().inputStream(),"legacy-password")
            assertEquals(r,dest.dao().load(id)!!.records.single());assertTrue(dest.dao().load(id)!!.recordPhotos.isEmpty())
        }finally{source.close();dest.close();a.deleteRecursively();b.deleteRecursively()}
    }
    @Test fun offlineBarcodeAndOcrFromLocalImage()=runBlocking{
        val scratch=File(context.cacheDir,"scan-test-"+newId()+".png")
        fun save(bmp:Bitmap){scratch.outputStream().use{bmp.compress(Bitmap.CompressFormat.PNG,100,it)};bmp.recycle()}
        try{
            val matrix=MultiFormatWriter().encode("SERIAL-123",BarcodeFormat.QR_CODE,500,500)
            val bitmap=Bitmap.createBitmap(matrix.width,matrix.height,Bitmap.Config.ARGB_8888)
            val pixels=IntArray(matrix.width*matrix.height){i->if(matrix[i%matrix.width,i/matrix.width])Color.BLACK else Color.WHITE}
            bitmap.setPixels(pixels,0,matrix.width,0,0,matrix.width,matrix.height);save(bitmap)
            val scanner=InventoryScanner(context)
            assertEquals("SERIAL-123",scanner.scan(Uri.fromFile(scratch),null))
            val textBitmap=Bitmap.createBitmap(1150,400,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(textBitmap);canvas.drawColor(Color.WHITE)
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.BLACK;textSize=80f;typeface=Typeface.MONOSPACE}
            canvas.drawText("MODEL: RX-100",50f,130f,paint);canvas.drawText("SERIAL: A123",50f,270f,paint)
            save(textBitmap)
            val text=scanner.scan(Uri.fromFile(scratch),"en")
            assertTrue(text.contains("MODEL",true)&&text.contains("RX",true))
        }finally{scratch.delete()}
    }
}
