package fi.vladi.rentpdf
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.media.PhotoStore
import fi.vladi.rentpdf.pdf.*
import fi.vladi.rentpdf.ui.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ReportFlowTest {
    @Test fun allLocalesAndRuntimeSwitching(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(25,supportedLanguages.size)
        val en=Labels(localizedContext(ctx,"en"))
        supportedLanguages.forEach{lang->
            val l=Labels(localizedContext(ctx,lang))
            assertEquals(lang,l.context.resources.configuration.locales[0].language)
            assertEquals("RentPDF",l.s(R.string.app_name))
            if(lang!="en")assertNotEquals(lang,en.s(R.string.new_check),l.s(R.string.new_check))
            assertTrue(l.s(R.string.summary_counts,1,2).contains("1"))
        }
        assertEquals("New inspection",Labels(localizedContext(ctx,"en")).s(R.string.new_check))
        assertEquals("Uusi tarkastus",Labels(localizedContext(ctx,"fi")).s(R.string.new_check))
    }
    @Test fun v1DataSurvivesMigration()=runBlocking{
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val ctx=instrumentation.targetContext
        val name="migration-"+newId()+".db"
        val file=ctx.getDatabasePath(name);file.parentFile!!.mkdirs()
        val schema=JSONObject(instrumentation.context.assets.open("fi.vladi.rentpdf.data.RentDatabase/1.json").bufferedReader().use{it.readText()}).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file,null).use{db->
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()){
                val e=entities.getJSONObject(i);val table=e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("${'$'}{TABLE_NAME}",table))
                val indexes=e.optJSONArray("indices")
                if(indexes!=null)for(j in 0 until indexes.length())db.execSQL(indexes.getJSONObject(j).getString("createSql").replace("${'$'}{TABLE_NAME}",table))
            }
            val sql=schema.getJSONArray("setupQueries")
            for(i in 0 until sql.length())db.execSQL(sql.getString(i))
            db.execSQL("INSERT INTO properties (id,name,address,type,area,owner,tenant,contact,leaseStart,leaseEnd,deposit,currency) VALUES ('old','Old home','','','','','','','','','','EUR')")
            db.version=1
        }
        val db=Room.databaseBuilder(ctx,RentDatabase::class.java,name).addMigrations(RentDatabase.MIGRATION_1_2,RentDatabase.MIGRATION_2_3,RentDatabase.MIGRATION_3_4,RentDatabase.MIGRATION_4_5,RentDatabase.MIGRATION_5_6,RentDatabase.MIGRATION_6_7).build()
        try{
            assertEquals("Old home",db.dao().property("old")!!.name)
            db.dao().saveRoom(RoomSpec(propertyId="old",kind="KITCHEN"))
            val id=Repository(db).start("old",CheckKind.MOVE_IN,null)
            assertEquals(1,db.dao().load(id)!!.inspection.revision)
        }finally{db.close();ctx.deleteDatabase(name)}
    }
    @Test fun v2PhotoDataSurvivesMigration()=runBlocking{
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val ctx=instrumentation.targetContext
        val name="migration-photo-"+newId()+".db"
        val file=ctx.getDatabasePath(name);file.parentFile!!.mkdirs()
        val schema=JSONObject(instrumentation.context.assets.open("fi.vladi.rentpdf.data.RentDatabase/2.json").bufferedReader().use{it.readText()}).getJSONObject("database")
        val hash="a".repeat(64)
        SQLiteDatabase.openOrCreateDatabase(file,null).use{db->
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()){
                val e=entities.getJSONObject(i);val table=e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("${'$'}{TABLE_NAME}",table))
                val indexes=e.optJSONArray("indices")
                if(indexes!=null)for(j in 0 until indexes.length())db.execSQL(indexes.getJSONObject(j).getString("createSql").replace("${'$'}{TABLE_NAME}",table))
            }
            val sql=schema.getJSONArray("setupQueries")
            for(i in 0 until sql.length())db.execSQL(sql.getString(i))
            db.execSQL("INSERT INTO properties VALUES ('old','Old home','','','','','','','','','','EUR')")
            db.execSQL("INSERT INTO inspections VALUES ('inspection','old','MOVE_IN',NULL,'Old home','','','',100,200,NULL,1)")
            db.execSQL("INSERT INTO inspection_rooms VALUES ('room','inspection','source','KITCHEN','')")
            db.execSQL("INSERT INTO items VALUES ('item','room','FLOOR','FLOOR','','GOOD','Existing comment','',0,'','','')")
            db.execSQL("INSERT INTO photos VALUES ('photo','item','original.img','preview.jpg',100,?,'2026:12:24 00:00:00')",arrayOf(hash))
            db.version=2
        }
        val db=Room.databaseBuilder(ctx,RentDatabase::class.java,name).addMigrations(RentDatabase.MIGRATION_1_2,RentDatabase.MIGRATION_2_3,RentDatabase.MIGRATION_3_4,RentDatabase.MIGRATION_4_5,RentDatabase.MIGRATION_5_6,RentDatabase.MIGRATION_6_7).build()
        try{
            val p=requireNotNull(db.dao().photo("photo"))
            assertEquals("original.img",p.original);assertEquals("preview.jpg",p.preview);assertEquals(hash,p.sha256)
            assertEquals("2026:12:24 00:00:00",p.capturedAt)
            assertNull(p.annotation);assertEquals("",p.annotationSha256);assertEquals("",p.marks)
            val old=requireNotNull(db.dao().load("inspection"))
            assertEquals("Existing comment",old.rooms.first().items.first().item.comment)
            assertEquals(200L,requireNotNull(old.inspection.completedAt))
        }finally{db.close();ctx.deleteDatabase(name)}
    }
    @Test fun v3DatesAndRecordsSurviveMigration()=runBlocking{
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val ctx=instrumentation.targetContext
        val name="migration-dates-"+newId()+".db"
        val file=ctx.getDatabasePath(name);file.parentFile!!.mkdirs()
        val schema=JSONObject(instrumentation.context.assets.open("fi.vladi.rentpdf.data.RentDatabase/3.json").bufferedReader().use{it.readText()}).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file,null).use{db->
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()){
                val e=entities.getJSONObject(i);val table=e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("${'$'}{TABLE_NAME}",table))
                val indexes=e.optJSONArray("indices")
                if(indexes!=null)for(j in 0 until indexes.length())db.execSQL(indexes.getJSONObject(j).getString("createSql").replace("${'$'}{TABLE_NAME}",table))
            }
            val sql=schema.getJSONArray("setupQueries")
            for(i in 0 until sql.length())db.execSQL(sql.getString(i))
            db.execSQL("INSERT INTO properties VALUES ('old','Old home','','','','','','','31.12.2025','unspecified','','EUR')")
            db.execSQL("INSERT INTO inspections VALUES ('inspection','old','MOVE_IN',NULL,'Old home','','','',100,200,NULL,1)")
            db.execSQL("INSERT INTO handover VALUES ('record','inspection','key','KEY','Key','','2','','','','','GOOD','Original')")
            db.version=3
        }
        val db=Room.databaseBuilder(ctx,RentDatabase::class.java,name).addMigrations(RentDatabase.MIGRATION_3_4,RentDatabase.MIGRATION_4_5,RentDatabase.MIGRATION_5_6,RentDatabase.MIGRATION_6_7).build()
        try{
            val p=requireNotNull(db.dao().property("old"))
            assertEquals("31.12.2025",p.leaseStart);assertEquals("unspecified",p.leaseEnd)
            val old=requireNotNull(db.dao().load("inspection"))
            assertEquals("",old.inspection.observedDate);assertEquals("2",old.records.single().issued)
            assertEquals("Original",old.records.single().note);assertEquals("",old.records.single().recordDate)
        }finally{db.close();ctx.deleteDatabase(name)}
    }
    @Test fun v6MigrationPreservesCompletedInspectionAndCreatesTemplateTable()=runBlocking{
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val ctx=instrumentation.targetContext
        val name="migration-template-"+newId()+".db"
        val file=ctx.getDatabasePath(name);file.parentFile!!.mkdirs()
        val schema=JSONObject(instrumentation.context.assets.open("fi.vladi.rentpdf.data.RentDatabase/6.json").bufferedReader().use{it.readText()}).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file,null).use{db->
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()){
                val e=entities.getJSONObject(i);val table=e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("${'$'}{TABLE_NAME}",table))
                val indexes=e.optJSONArray("indices")
                if(indexes!=null)for(j in 0 until indexes.length())db.execSQL(indexes.getJSONObject(j).getString("createSql").replace("${'$'}{TABLE_NAME}",table))
            }
            val sql=schema.getJSONArray("setupQueries")
            for(i in 0 until sql.length())db.execSQL(sql.getString(i))
            db.execSQL("INSERT INTO properties VALUES ('old','Old home','','','','','','','','','','EUR')")
            db.execSQL("INSERT INTO inspections VALUES ('inspection','old','MOVE_IN',NULL,'Old home','','','',100,200,NULL,1,'2026-12-25')")
            db.execSQL("INSERT INTO inspection_rooms VALUES ('room','inspection','source','KITCHEN','')")
            db.execSQL("INSERT INTO items VALUES ('item','room','FLOOR','FLOOR','','GOOD','Existing comment','',0,'','','')")
            db.version=6
        }
        val db=Room.databaseBuilder(ctx,RentDatabase::class.java,name).addMigrations(RentDatabase.MIGRATION_6_7).build()
        try{
            val old=db.dao().load("inspection")!!
            assertEquals("Existing comment",old.rooms.single().items.single().item.comment)
            assertEquals(200L,old.inspection.completedAt!!);assertNull(old.inspection.layoutTemplateId)
            val t=InspectionTemplate(name="Kitchen",layout=TemplateCodec.encode(listOf(TemplateRoom.standard(RoomKind.KITCHEN))))
            Repository(db).saveTemplate(t,Entitlement(Plan.PREMIUM))
            assertEquals(t,db.dao().inspectionTemplate(t.id))
        }finally{db.close();ctx.deleteDatabase(name)}
    }
    @Test fun completedReportRevisionComparisonAndBilingualPdf()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(ctx,RentDatabase::class.java).build()
        val store=PhotoStore(ctx)
        var photo:Photo?=null
        var output:File?=null
        val source=File(ctx.cacheDir,"test-image-"+newId()+".png")
        try{
            val repo=Repository(db);val p=Property(name="Test apartment",address="Example address")
            repo.dao.saveProperty(p);repo.dao.saveRoom(RoomSpec(propertyId=p.id,kind="KITCHEN"))
            val start=repo.start(p.id,CheckKind.MOVE_IN,null)
            val item=repo.dao.load(start)!!.rooms.first().items.first().item
            repo.update(item.copy(condition="GOOD",comment="Original"))
            val bmp=Bitmap.createBitmap(20,20,Bitmap.Config.ARGB_8888)
            source.outputStream().use{bmp.compress(Bitmap.CompressFormat.PNG,100,it)};bmp.recycle()
            val originalPhoto=store.importPhoto(item.id,Uri.fromFile(source));photo=originalPhoto
            assertEquals(64,originalPhoto.sha256.length);assertTrue(store.verify(originalPhoto));repo.addPhoto(originalPhoto)
            val rec=HandoverRecord(inspectionId=start,category="METER",label="Electricity",identifier="123",reading="100",unit="kWh")
            repo.saveRecord(rec)
            val sig=Signature(inspectionId=start,name="Tester",role="Tenant",strokes=SignatureCodec.encode(listOf(listOf(Point(0f,0f),Point(1f,1f)))))
            repo.dao.insertSignature(sig);repo.finish(start) // legacy stored signature
            val corrected=repo.revise(start)
            val revision=repo.dao.load(corrected)!!
            assertEquals(2,revision.inspection.revision);assertEquals(start,revision.inspection.revisionOf);assertTrue(revision.signatures.isEmpty())
            val shared=revision.rooms.flatMap{it.items}.flatMap{it.photos}.first()
            assertFalse(repo.removePhoto(shared));assertTrue(store.verify(originalPhoto))
            val moveOut=repo.start(p.id,CheckKind.MOVE_OUT,start)
            val current=repo.dao.load(moveOut)!!
            val same=current.rooms.flatMap{it.items}.first{it.item.logicalId==item.logicalId}
            repo.update(same.item.copy(condition="DAMAGED"))
            repo.saveRecord(current.records.first().copy(reading="125"))
            val after=repo.dao.load(moveOut)!!;val before=repo.dao.load(start)!!
            assertEquals("25",meterDifference(before.records.first(),after.records.first()))
            assertTrue(compare(before,after).any{it.change==Change.NEW_DAMAGE})
            val pdf=ReportPdf.generate(ctx,after,before,PdfOptions("en","fi","A4",4,true),store);output=pdf
            assertEquals("RentPDF_Example address_"+after.inspection.observedDate+".pdf",pdf.name)
            assertTrue(ReportFiles.list(File(ctx.filesDir,"reports")).contains(pdf))
            assertTrue(pdf.length()>1000)
            PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use{assertTrue(it.pageCount>=1)}
            assertEquals("Original",repo.dao.load(start)!!.rooms.first().items.first().item.comment)
        }finally{output?.delete();photo?.let(store::discard);source.delete();db.close()}
    }
    @Test fun independentComparisonPdfDoesNotAttachBaselineOrChangeData()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(ctx,RentDatabase::class.java).build()
        val repo=Repository(db);val store=PhotoStore(ctx)
        var file:File?=null
        try{
            val p=Property(name="Independent apartment",address="Comparison address")
            repo.dao.saveProperty(p)
            repo.dao.saveRoom(RoomSpec(propertyId=p.id,kind=RoomKind.KITCHEN.name))
            val first=repo.start(p.id,CheckKind.MOVE_IN,null,"2025-01-01")
            val second=repo.start(p.id,CheckKind.PERIODIC,null,"2026-01-01")
            val a=repo.dao.load(first)!!.rooms.first().items.first().item
            val b=repo.dao.load(second)!!.rooms.first().items.first().item
            repo.update(a.copy(condition="GOOD"));repo.update(b.copy(condition="DAMAGED"))
            val before=repo.dao.load(first)!!;val after=repo.dao.load(second)!!
            assertNull(after.inspection.baselineId)
            assertTrue(compare(before,after).any{it.change==Change.NEW_DAMAGE})
            val pdf=ReportPdf.generate(ctx,after,before,PdfOptions("ru","en","A4",4,true),store)
            file=pdf
            assertEquals("RentPDF_Comparison address_2026-01-01.pdf",pdf.name)
            PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use{assertTrue(it.pageCount>=1)}
            assertNull(repo.dao.inspection(second)!!.baselineId)
            assertEquals("GOOD",repo.dao.load(first)!!.rooms.first().items.first().item.condition)
            // Signed output must still reject an arbitrary, non-frozen baseline.
            assertTrue(runCatching{ReportPdf.generate(ctx,after,before,PdfOptions(comparison=true),{store.file(it.displayFile)},SigningAppendix("signed",1,"hash",emptyList()))}.isFailure)
        }finally{file?.parentFile?.deleteRecursively();db.close()}
    }

}
