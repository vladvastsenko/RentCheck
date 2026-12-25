@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package fi.vladi.rentpdf.ui
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.media.PhotoStore
import fi.vladi.rentpdf.pdf.*
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale

fun languageName(l:Labels,id:String)=when(id){"system"->l.s(R.string.system);""->l.s(R.string.none);else->Locale.forLanguageTag(id).getDisplayLanguage(Locale.forLanguageTag(id)).replaceFirstChar{it.titlecase(Locale.forLanguageTag(id))}}
@Composable fun PdfScreen(l:Labels,settings:Settings,d:InspectionDetails,repo:Repository,store:PhotoStore,entitlement:Entitlement){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val bilingual=entitlement.permits(Feature.BILINGUAL_PDF,d.inspection.propertyId)
    val extended=entitlement.permits(Feature.EXTENDED_COMPARISON,d.inspection.propertyId)
    var options by remember(d.inspection.id,bilingual,extended){mutableStateOf(PdfOptions(language=settings.pdfLanguage,second=settings.pdfSecondLanguage.takeIf{bilingual}.orEmpty()))}
    var file by remember(d.inspection.id){mutableStateOf<File?>(null)}
    var error by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        PdfChoice(l.s(R.string.pdf_language),listOf("system")+supportedLanguages,options.language,{languageName(l,it)}){options=options.copy(language=it)}
        if(bilingual)PdfChoice(l.s(R.string.second_language),listOf("")+supportedLanguages,options.second,{languageName(l,it)}){options=options.copy(second=it)}
        PdfChoice(l.s(R.string.paper),listOf("A4","A3"),options.paper,{it}){options=options.copy(paper=it)}
        PdfChoice(l.s(R.string.photos_per_page),listOf("2","4","6","9","12"),options.photosPerPage.toString(),{it}){options=options.copy(photosPerPage=it.toInt())}
        if(d.inspection.baselineId!=null&&extended)Row{Checkbox(options.comparison,{options=options.copy(comparison=it)});Text(l.s(R.string.comparison),Modifier.padding(top=14.dp))}
        Button(enabled=!busy,onClick={
            busy=true;error=false
            val selected=options.forEntitlement(entitlement,d.inspection.propertyId)
            scope.launch{try{
                val baseline=if(selected.comparison)d.inspection.baselineId?.let{repo.dao.load(it)}else null
                file=ReportPdf.generate(context,d,baseline,selected,store)
            }catch(e:CancellationException){throw e}catch(_:Exception){error=true}finally{busy=false}}
        },modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.generate_pdf))}
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(error)Text(l.s(R.string.failed),color=MaterialTheme.colorScheme.error)
        file?.let{PdfViewer(l,it)}
    }
}
@Composable private fun PdfChoice(label:String,values:List<String>,selected:String,display:(String)->String,choose:(String)->Unit){
    var open by remember{mutableStateOf(false)}
    Column{Text(label,style=MaterialTheme.typography.labelMedium);Box{OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth()){Text(display(selected))};DropdownMenu(open,{open=false}){values.forEach{v->DropdownMenuItem(text={Text(display(v))},onClick={choose(v);open=false})}}}}
}
@Composable fun PdfViewer(l:Labels,file:File){
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var page by remember(file){mutableIntStateOf(0)}
    var error by remember(file){mutableStateOf(false)}
    var total by remember(file){mutableIntStateOf(0)}
    val image by produceState<Bitmap?>(null,file,page){
        value=null
        try{
            val result=withContext(Dispatchers.IO){
                ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{fd->
                    PdfRenderer(fd).use{renderer->
                        val total=renderer.pageCount
                        renderer.openPage(page.coerceIn(0,total-1)).use{p->
                            val bmp=Bitmap.createBitmap(p.width*2,p.height*2,Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE);p.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            total to bmp
                        }
                    }
                }
            }
            total=result.first;value=result.second
        }catch(e:CancellationException){throw e}catch(_:Exception){error=true}
    }
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->
        if(uri!=null)scope.launch{try{withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{out->file.inputStream().use{it.copyTo(out)}}?:kotlin.error("Output unavailable")}}catch(e:CancellationException){throw e}catch(_:Exception){error=true}}
    }
    Text(file.name,style=MaterialTheme.typography.labelSmall)
    image?.let{bitmap->Image(bitmap.asImageBitmap(),l.s(R.string.pdf_report),Modifier.fillMaxWidth())}
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
        OutlinedButton(enabled=page>0,onClick={page--}){Text(l.s(R.string.previous))}
        Text("${page+1} / $total",Modifier.padding(top=12.dp))
        OutlinedButton(enabled=page+1<total,onClick={page++}){Text(l.s(R.string.next))}
    }
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        OutlinedButton(onClick={save.launch(file.name)},modifier=Modifier.weight(1f)){Text(l.s(R.string.save))}
        Button(onClick={
            try{val uri=FileProvider.getUriForFile(context,context.packageName+".files",file)
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="application/pdf";putExtra(Intent.EXTRA_STREAM,uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)},l.s(R.string.share)))
            }catch(_:Exception){error=true}
        },modifier=Modifier.weight(1f)){Text(l.s(R.string.share))}
    }
    if(error)Text(l.s(R.string.failed),color=MaterialTheme.colorScheme.error)
}
@Composable fun DocumentsScreen(l:Labels){
    val context=LocalContext.current
    val files=remember{ReportFiles.list(File(context.filesDir,"reports"))}
    var selected by remember{mutableStateOf<File?>(null)}
    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(selected==null){if(files.isEmpty())Text(l.s(R.string.no_documents));files.forEach{f->Card(onClick={selected=f},modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp)){Text(f.name);Text(l.date(f.lastModified()),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}}}}
        else {TextButton(onClick={selected=null}){Text(l.s(R.string.back))};PdfViewer(l,selected!!)}
    }
}
