package fi.vladi.rentpdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.exchange.*
import fi.vladi.rentpdf.media.*
import fi.vladi.rentpdf.pdf.PdfOptions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PhotoMarksTest {
    private val ctx=InstrumentationRegistry.getInstrumentation().targetContext
    private val marks=MarkKind.entries.mapIndexed{i,k->
        PhotoMark(k,MarkColor.entries[i],if(k==MarkKind.TEXT)listOf(MarkPoint(1500,7000))else listOf(MarkPoint(1000+i*500,1000),MarkPoint(8500,8500)),if(k==MarkKind.TEXT)"Scratch" else "")
    }
    @Test fun nonDestructiveMarkupAndSignedPortableRevision()=runBlocking{
        val db=Room.inMemoryDatabaseBuilder(ctx,RentDatabase::class.java).build()
        val repo=Repository(db);val store=PhotoStore(ctx);val exchange=ExchangeStore(ctx)
        val source=File(ctx.cacheDir,"marks-test-"+newId()+".png")
        var imported:Photo?=null
        val annotations=mutableListOf<String>()
        var slot:String?=null
        try{
            assertEquals(marks,MarkCodec.decode(MarkCodec.encode(marks)))
            assertTrue(runCatching{MarkCodec.validate(listOf(marks.first().copy(points=listOf(MarkPoint(-1,0),MarkPoint(1,1)))))}.isFailure)
            val p=Property(name="Marked home",owner="Owner",tenant="Tenant")
            repo.dao.saveProperty(p);repo.dao.saveRoom(RoomSpec(propertyId=p.id,kind="KITCHEN"))
            val inspection=repo.start(p.id,CheckKind.MOVE_IN,null)
            val item=repo.dao.load(inspection)!!.rooms.first().items.first().item
            val bitmap=Bitmap.createBitmap(320,240,Bitmap.Config.ARGB_8888).apply{eraseColor(Color.WHITE)}
            try{source.outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}}finally{bitmap.recycle()}
            val original=store.importPhoto(item.id,Uri.fromFile(source));imported=original;repo.addPhoto(original)
            val marked=store.withMarks(original,marks);annotations.add(requireNotNull(marked.annotation))
            assertNull(repo.savePhotoMarks(original,marked))
            assertTrue(store.verify(original));assertEquals(original.sha256,store.hash(store.file(original.original)))
            assertNotEquals(original.sha256,marked.annotationSha256)
            assertEquals(store.file(original.original),store.reportFile(original))
            assertEquals(store.file(marked.displayFile),store.reportFile(marked))
            assertTrue(runCatching{store.reportFile(marked.copy(annotationSha256="0".repeat(64)))}.isFailure)
            assertTrue(runCatching{store.reportFile(original.copy(sha256="0".repeat(64)))}.isFailure)
            val rendered=BitmapFactory.decodeFile(store.file(marked.displayFile).path)
            try{assertTrue((0 until rendered.height).any{y->(0 until rendered.width).any{x->rendered.getPixel(x,y)!=Color.WHITE}})}finally{rendered.recycle()}
            repo.finish(inspection)
            assertTrue(runCatching{repo.savePhotoMarks(marked,marked.copy(annotation=null,annotationSha256="",marks=""))}.isFailure)
            val revision=repo.revise(inspection)
            val copied=repo.dao.load(revision)!!.rooms.first().items.first().photos.first()
            assertEquals(marked.annotation,copied.annotation)
            val cleared=store.withMarks(copied,emptyList())
            assertNull(repo.savePhotoMarks(copied,cleared))
            assertEquals(marked.annotation,repo.dao.photo(marked.id)!!.annotation)
            assertTrue(store.file(marked.displayFile).isFile)
            val id=exchange.create(repo.dao.load(inspection)!!,null,store);slot=id
            val session=exchange.open(id)
            try{
                val photo=session.current.rooms.first().items.first().photos.first()
                assertEquals(marked.annotationSha256,photo.annotationSha256)
                assertEquals(marks,MarkCodec.decode(photo.marks))
                val before=session.hash
                session.annotatePhoto(photo.id,listOf(marks.first()))
                assertNotEquals(before,session.hash)
                assertEquals(photo.sha256,session.current.rooms.first().items.first().photos.first().sha256)
                session.prepare()
                val ink=listOf(listOf(Point(.1f,.2f),Point(.8f,.8f)))
                session.parties.forEachIndexed{index,p->session.useDevice(testDevice("marks-$index"));session.sign(p.id("id"),ink,true)}
                assertEquals(DocumentStatus.SIGNED,session.status)
                assertTrue(runCatching{session.annotatePhoto(photo.id,emptyList())}.isFailure)
                exchange.save(id,session)
            }finally{session.close()}
            val restored=exchange.open(id)
            try{
                val photo=restored.current.rooms.first().items.first().photos.first()
                assertEquals(1,MarkCodec.decode(photo.marks).size)
                assertEquals(DocumentStatus.SIGNED,restored.status)
                val pdf=finalPdf(ctx,restored,PdfOptions("en","fi","A4",4))
                try{PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use{assertTrue(it.pageCount>=2)}}finally{pdf.delete()}
                val asset=restored.file(requireNotNull(photo.annotation))
                asset.appendBytes(byteArrayOf(1))
                assertTrue(runCatching{Container.validate(restored)}.isFailure)
            }finally{restored.close()}
        }finally{slot?.let{exchange.saved(it).delete()};annotations.forEach(store::discardAnnotation);imported?.let(store::discard);source.delete();db.close()}
    }
}
