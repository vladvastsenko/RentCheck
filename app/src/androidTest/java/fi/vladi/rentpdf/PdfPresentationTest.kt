package fi.vladi.rentpdf

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.pdf.*
import fi.vladi.rentpdf.ui.supportedLanguages
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PdfPresentationTest {
    private fun details(property:String,kind:String,date:String,condition:String,photoCount:Int):InspectionDetails{
        val check=Inspection(propertyId=property,kind=kind,propertyName="Sample apartment",address="Example Street 12",owner="Alex Example",tenant="Taylor Example",observedDate=date)
        val room=InspectionRoom(inspectionId=check.id,sourceId="kitchen",kind="KITCHEN")
        val floor=Item(roomId=room.id,logicalId="FLOOR",kind="FLOOR",condition=condition,comment=if(condition=="DAMAGED")"Sample damage observation. Scratch on flooring." else "Sample observation. Floor in good condition.")
        val walls=Item(roomId=room.id,logicalId="WALLS",kind="WALLS",condition="GOOD",comment="Sample wall observation.")
        val photos=(0 until photoCount).map{Photo(itemId=floor.id,original="$it.img",preview="$it.jpg",capturedAt="2026-01-01 09:00")}
        val records=listOf(HandoverRecord(inspectionId=check.id,logicalId="key",category="KEY",label="Entrance key",issued="2",returned=if(condition=="DAMAGED")"2"else""),
            HandoverRecord(inspectionId=check.id,logicalId="meter",category="METER",label="Electricity",identifier="123",reading=if(condition=="DAMAGED")"125"else"100",unit="kWh"))
        val sig=Signature(inspectionId=check.id,name="Sample signer",role="Inspector",strokes=SignatureCodec.encode(listOf(listOf(fi.vladi.rentpdf.data.Point(0.1f,0.5f),fi.vladi.rentpdf.data.Point(.3f,.2f),fi.vladi.rentpdf.data.Point(.45f,.7f),fi.vladi.rentpdf.data.Point(.85f,.2f)))))
        return InspectionDetails(check,listOf(RoomItems(room,listOf(ItemPhotos(floor,photos),ItemPhotos(walls,emptyList())))),records,listOf(sig))
    }
    @Test fun renderAllLanguagesAndProfessionalComparisonSample()=runBlocking{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val logoStore=LogoStore(context)
        val scratch=File(context.cacheDir,"pdf-presentation-"+newId()).apply{mkdirs()}
        val source=File(scratch,"sample.png")
        val bitmap=Bitmap.createBitmap(640,420,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap);canvas.drawColor(Color.rgb(218,228,224))
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(37,76,73);textSize=36f;typeface=Typeface.DEFAULT_BOLD}
        canvas.drawText("TEST SAMPLE",55f,110f,paint);canvas.drawText("Photo layout only",55f,170f,paint)
        source.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        val logoBitmap=Bitmap.createBitmap(320,120,Bitmap.Config.ARGB_8888)
        val lp=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(8,127,131);textSize=34f;typeface=Typeface.DEFAULT_BOLD}
        Canvas(logoBitmap).drawText("SAMPLE",10f,65f,lp)
        val logoBytes=java.io.ByteArrayOutputStream().apply{logoBitmap.compress(Bitmap.CompressFormat.PNG,100,this)}.toByteArray();logoBitmap.recycle()
        val logoName=logoStore.importStream(logoBytes.inputStream())
        val profile=PdfProfile("Example inspector","Example contact","SAMPLE · Property management","Sample document · Not a real inspection",logoName,true,"A4",4)
        val property=newId()
        val before=details(property,"MOVE_IN","2025-01-01","GOOD",2)
        val after=details(property,"MOVE_OUT","2026-01-01","DAMAGED",2)
        val outputs=mutableListOf<File>()
        try{
            for(lang in supportedLanguages){
                val short=after.copy(rooms=after.rooms.map{r->r.copy(items=r.items.map{e->e.copy(photos=emptyList())})},signatures=emptyList())
                val pdf=ReportPdf.generate(context,short,null,PdfOptions(language=lang,kind=ReportKind.CONDITION,profile=profile),{source},null)
                outputs+=pdf
                PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use{r->assertTrue(r.pageCount>0);r.openPage(0).use{p->assertEquals(595,p.width);assertEquals(842,p.height)}}
                pdf.parentFile!!.deleteRecursively()
            }
            val comparison=ReportPdf.generate(context,after,before,PdfOptions("ru","en","A4",4,true,profile=profile),{source},null);outputs+=comparison
            PdfRenderer(ParcelFileDescriptor.open(comparison,ParcelFileDescriptor.MODE_READ_ONLY)).use{r->assertTrue(r.pageCount>=3)}
            // Only synthetic demo data is exposed to the CI artifact for visual QA.
            val sample=File(context.filesDir,"qa-pdf").apply{mkdirs()}
            val sampleFile=comparison.copyTo(File(sample,"RentPDF-layout-sample.pdf"),overwrite=true)
            // Only synthetic fixture bytes, never user reports. AGP uninstalls the
            // app after testing; split the small sample into bounded logcat records.
            val sampleBytes=sampleFile.readBytes()
            require(sampleBytes.size<=512*1024)
            val chunks=android.util.Base64.encodeToString(sampleBytes,android.util.Base64.NO_WRAP).chunked(2500)
            val hash=java.security.MessageDigest.getInstance("SHA-256").digest(sampleBytes).joinToString(""){"%02x".format(it)}
            android.util.Log.i("RentPDF-QA","SAMPLE_BEGIN ${chunks.size} $hash")
            chunks.forEachIndexed{index,chunk->android.util.Log.i("RentPDF-QA","SAMPLE_PART $index $chunk");Thread.sleep(4)}
            android.util.Log.i("RentPDF-QA","SAMPLE_END")
            val keyReport=ReportPdf.generate(context,after,null,PdfOptions(language="en",paper="A3",kind=ReportKind.KEYS,profile=profile),{source},null);outputs+=keyReport
            PdfRenderer(ParcelFileDescriptor.open(keyReport,ParcelFileDescriptor.MODE_READ_ONLY)).use{r->r.openPage(0).use{p->assertEquals(842,p.width);assertEquals(1191,p.height)}}
            // A corrupt photo must fail rather than be silently omitted.
            assertTrue(runCatching{ReportPdf.generate(context,after,null,PdfOptions(),{File(scratch,"missing.png")},null)}.isFailure)
        }finally{outputs.forEach{it.parentFile?.deleteRecursively()};logoStore.file(logoName).delete();scratch.deleteRecursively()}
    }
    @Test fun persistedPdfPreferencesDoNotReplaceOtherSettings()=runBlocking{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val repo=SettingsRepository(context)
        val old=repo.values.first()
        try{
            val profile=PdfProfile(preparedBy="Example",header="Header",footer="Footer",paper="A3",photosPerPage=12)
            repo.savePdfProfile(profile)
            assertEquals(profile,repo.values.first().pdfProfile)
            assertEquals(old.language,repo.values.first().language)
            repo.save(old.copy(name="Changed"))
            assertEquals(profile,repo.values.first().pdfProfile)
        }finally{repo.save(old);repo.savePdfProfile(old.pdfProfile)}
    }
}
