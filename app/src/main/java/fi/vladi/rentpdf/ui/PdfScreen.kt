@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package fi.vladi.rentpdf.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.media.PhotoStore
import fi.vladi.rentpdf.pdf.*
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale
import kotlin.math.sqrt

fun languageName(l:Labels,id:String)=when(id){"system"->l.s(R.string.system);""->l.s(R.string.none);else->Locale.forLanguageTag(id).getDisplayLanguage(Locale.forLanguageTag(id)).replaceFirstChar{it.titlecase(Locale.forLanguageTag(id))}}
@Composable fun PdfScreen(l:Labels,settings:Settings,d:InspectionDetails,repo:Repository,store:PhotoStore,entitlement:Entitlement,selectedBefore:InspectionDetails?=null,onBusyChange:(Boolean)->Unit={}){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val bilingual=entitlement.permits(Feature.BILINGUAL_PDF,d.inspection.propertyId)
    val extended=entitlement.permits(Feature.EXTENDED_COMPARISON,d.inspection.propertyId)
    val manualComparison=selectedBefore!=null
    var options by remember(d.inspection.id,selectedBefore?.inspection?.id,bilingual,extended){
        mutableStateOf(PdfOptions(language=settings.pdfLanguage,second=settings.pdfSecondLanguage.takeIf{bilingual}.orEmpty(),paper=settings.pdfProfile.paper,
            photosPerPage=settings.pdfProfile.photosPerPage,comparison=manualComparison&&extended,profile=settings.pdfProfile))
    }
    var file by remember(d.inspection.id,selectedBefore?.inspection?.id){mutableStateOf<File?>(null)}
    var error by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var editProfile by rememberSaveable{mutableStateOf(false)}
    val types=ReportKind.entries.map{it.name}+(if(d.inspection.baselineId!=null&&extended)listOf("COMPARISON")else emptyList())
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=12.dp).testTag("pdf-screen"),verticalArrangement=Arrangement.spacedBy(10.dp)){
        if(manualComparison){
            Text(l.s(R.string.comparison),style=MaterialTheme.typography.titleLarge)
            Text(l.s(R.string.before)+": "+l.inspectionChoice(requireNotNull(selectedBefore).inspection))
            Text(l.s(R.string.after)+": "+l.inspectionChoice(d.inspection))
        }else PdfChoice(l.s(R.string.pdf_report_type),types,if(options.comparison)"COMPARISON"else options.kind.name,{id->l.s(if(id=="COMPARISON")R.string.comparison else reportTitle(ReportKind.valueOf(id)))},"pdf-report-kind"){
            options=options.copy(comparison=it=="COMPARISON",kind=if(it=="COMPARISON")ReportKind.FULL else ReportKind.valueOf(it));file=null
        }
        if(!options.comparison&&options.kind==ReportKind.CUSTOM){
            OutlinedTextField(options.customTitle,{options=options.copy(customTitle=it.take(150))},label={Text(l.s(R.string.pdf_custom_title))},modifier=Modifier.fillMaxWidth())
            OutlinedTextField(options.customNotes,{options=options.copy(customNotes=it.take(20000))},label={Text(l.s(R.string.comment))},modifier=Modifier.fillMaxWidth(),maxLines=8)
        }
        PdfChoice(l.s(R.string.pdf_language),listOf("system")+supportedLanguages,options.language,{languageName(l,it)}){options=options.copy(language=it)}
        if(bilingual)PdfChoice(l.s(R.string.second_language),listOf("")+supportedLanguages,options.second,{languageName(l,it)}){options=options.copy(second=it)}
        PdfChoice(l.s(R.string.paper),listOf("A4","A3"),options.paper,{it}){options=options.copy(paper=it)}
        PdfChoice(l.s(R.string.photos_per_page),listOf("2","4","6","9","12"),options.photosPerPage.toString(),{it}){options=options.copy(photosPerPage=it.toInt())}
        if(options.comparison&&options.photosPerPage==9)Text(l.s(R.string.pdf_photo_pairs_note),style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick={editProfile=!editProfile},modifier=Modifier.fillMaxWidth().testTag("pdf-edit-layout")){Text(l.s(R.string.pdf_profile))}
        if(editProfile){
            PdfProfileFields(l,options.profile){options=options.copy(profile=it)}
            if(settings.pdfProfile.logo.isNotBlank()){
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(options.profile.logo.isNotBlank(),{options=options.copy(profile=options.profile.copy(logo=if(it)settings.pdfProfile.logo else ""))});Text(l.s(R.string.pdf_logo))}
                if(options.profile.logo.isNotBlank())Row(verticalAlignment=Alignment.CenterVertically){Checkbox(options.profile.logoAllPages,{options=options.copy(profile=options.profile.copy(logoAllPages=it))});Text(l.s(R.string.pdf_logo_all))}
            }
            TextButton(onClick={options=options.copy(profile=settings.pdfProfile,paper=settings.pdfProfile.paper,photosPerPage=settings.pdfProfile.photosPerPage)}){Text(l.s(R.string.pdf_reset_layout))}
        }
        Button(enabled=!busy&&(!manualComparison||extended)&& (options.comparison||options.kind!=ReportKind.CUSTOM||options.customTitle.isNotBlank()),onClick={
            busy=true;onBusyChange(true);error=false;file=null
            val selected=options.forEntitlement(entitlement,d.inspection.propertyId)
            scope.launch{try{
                val baseline=if(selected.comparison)selectedBefore?:d.inspection.baselineId?.let{repo.dao.load(it)}else null
                file=ReportPdf.generate(context,d,baseline,selected,store)
            }catch(e:CancellationException){throw e}catch(_:Exception){error=true}finally{busy=false;onBusyChange(false)}}
        },modifier=Modifier.fillMaxWidth().testTag("generate-pdf")){Text(l.s(R.string.generate_pdf))}
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(error)Text(l.s(R.string.failed),color=MaterialTheme.colorScheme.error)
        file?.let{PdfViewer(l,it)}
    }
}
@Composable internal fun PdfChoice(label:String,values:List<String>,selected:String,display:(String)->String,tag:String="",choose:(String)->Unit){
    var open by remember{mutableStateOf(false)}
    Column{Text(label,style=MaterialTheme.typography.labelMedium);Box{
        OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth().then(if(tag.isNotBlank())Modifier.testTag(tag)else Modifier)){Text(display(selected))}
        DropdownMenu(open,{open=false}){values.forEach{v->DropdownMenuItem(text={Text(display(v))},onClick={choose(v);open=false},modifier=if(tag.isNotBlank())Modifier.testTag("$tag-$v")else Modifier)}}
    }}
}
/** Bound decoder allocations even for imported PDFs with unusual page sizes. */
fun previewSize(width:Int,height:Int,maxSide:Int=2400,maxPixels:Long=5_000_000L):IntSize{
    require(width>0&&height>0&&maxSide>0&&maxPixels>0)
    val factor=minOf(3.0,maxSide.toDouble()/maxOf(width,height),sqrt(maxPixels.toDouble()/(width.toDouble()*height)))
    return IntSize((width*factor).toInt().coerceAtLeast(1),(height*factor).toInt().coerceAtLeast(1))
}
@Composable fun PdfViewer(l:Labels,file:File){
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var page by rememberSaveable(file.path){mutableIntStateOf(0)}
    var error by remember(file){mutableStateOf(false)}
    var total by remember(file){mutableIntStateOf(0)}
    var full by rememberSaveable(file.path){mutableStateOf(false)}
    val image by produceState<Bitmap?>(null,file,page){
        value=null;error=false
        try{
            val result=withContext(Dispatchers.IO){
                ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{fd->
                    PdfRenderer(fd).use{renderer->
                        val total=renderer.pageCount
                        require(total>0)
                        renderer.openPage(page.coerceIn(0,total-1)).use{p->
                            val dimensions=previewSize(p.width,p.height)
                            val bmp=Bitmap.createBitmap(dimensions.width,dimensions.height,Bitmap.Config.ARGB_8888)
                            try{bmp.eraseColor(android.graphics.Color.WHITE);p.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);total to bmp}
                            catch(t:Throwable){bmp.recycle();throw t}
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
    image?.let{bitmap->
        Image(bitmap.asImageBitmap(),l.s(R.string.pdf_preview),Modifier.fillMaxWidth().clickable{full=true}.testTag("pdf-preview-image"),contentScale=ContentScale.Fit)
        OutlinedButton(onClick={full=true},modifier=Modifier.fillMaxWidth().testTag("pdf-preview-full")){Text(l.s(R.string.pdf_preview))}
    }
    if(image==null&&!error)LinearProgressIndicator(Modifier.fillMaxWidth())
    PdfPageControls(l,page,total,{page--},{page++})
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        OutlinedButton(onClick={save.launch(file.name)},modifier=Modifier.weight(1f)){Text(l.s(R.string.save))}
        Button(onClick={
            try{val uri=FileProvider.getUriForFile(context,context.packageName+".files",file)
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{type="application/pdf";putExtra(Intent.EXTRA_STREAM,uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);clipData=android.content.ClipData.newRawUri(file.name,uri)},l.s(R.string.share)))
            }catch(_:Exception){error=true}
        },modifier=Modifier.weight(1f)){Text(l.s(R.string.share))}
    }
    if(error)Text(l.s(R.string.failed),color=MaterialTheme.colorScheme.error)
    if(full)PdfFullPreview(l,image,page,total,error,{page--},{page++}){full=false}
}
@Composable private fun PdfPageControls(l:Labels,page:Int,total:Int,previous:()->Unit,next:()->Unit){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        OutlinedButton(enabled=page>0,onClick=previous,modifier=Modifier.weight(1f)){Text(l.s(R.string.previous))}
        Text(if(total>0)"${page+1} / $total" else "—",style=MaterialTheme.typography.labelMedium)
        OutlinedButton(enabled=page+1<total,onClick=next,modifier=Modifier.weight(1f)){Text(l.s(R.string.next))}
    }
}
@Composable private fun PdfFullPreview(l:Labels,image:Bitmap?,page:Int,total:Int,error:Boolean,previous:()->Unit,next:()->Unit,close:()->Unit){
    var scale by remember(page){mutableFloatStateOf(1f)}
    var offset by remember(page){mutableStateOf(Offset.Zero)}
    var viewport by remember{mutableStateOf(IntSize.Zero)}
    fun clamp(value:Offset,zoom:Float):Offset{
        val bitmap=image?:return Offset.Zero
        val fit=minOf(viewport.width.toFloat()/bitmap.width,viewport.height.toFloat()/bitmap.height)
        val maxX=((bitmap.width*fit*zoom-viewport.width)/2).coerceAtLeast(0f)
        val maxY=((bitmap.height*fit*zoom-viewport.height)/2).coerceAtLeast(0f)
        return Offset(value.x.coerceIn(-maxX,maxX),value.y.coerceIn(-maxY,maxY))
    }
    fun setZoom(zoom:Float){scale=zoom.coerceIn(1f,5f);offset=clamp(offset,scale)}
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.surface){
            Column(Modifier.fillMaxSize().padding(10.dp).testTag("pdf-full-preview"),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){Text(l.s(R.string.pdf_preview),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge);IconButton(onClick=close,modifier=Modifier.testTag("pdf-preview-close")){Icon(Icons.Default.Close,l.s(R.string.back))}}
                Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFFE4E8E8)).clipToBounds().onSizeChanged{viewport=it;offset=clamp(offset,scale)},contentAlignment=Alignment.Center){
                    if(image!=null)Image(image.asImageBitmap(),l.s(R.string.pdf_report),Modifier.fillMaxSize()
                        .pointerInput(image,page){detectTransformGestures{_,pan,zoom,_->val updated=(scale*zoom).coerceIn(1f,5f);offset=clamp(offset+pan,updated);scale=updated}}
                        .pointerInput(image,page){detectTapGestures(onDoubleTap={if(scale>1f){scale=1f;offset=Offset.Zero}else setZoom(2f)})}
                        .graphicsLayer{scaleX=scale;scaleY=scale;translationX=offset.x;translationY=offset.y},contentScale=ContentScale.Fit)
                    else if(error)Text(l.s(R.string.failed),color=MaterialTheme.colorScheme.error)else CircularProgressIndicator()
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
                    OutlinedButton(enabled=scale>1f,onClick={setZoom(scale/1.5f)},modifier=Modifier.testTag("pdf-zoom-out")){Text("−")}
                    TextButton(onClick={scale=1f;offset=Offset.Zero},modifier=Modifier.testTag("pdf-zoom-reset")){Text("${(scale*100).toInt()} %")}
                    OutlinedButton(enabled=scale<5f,onClick={setZoom(scale*1.5f)},modifier=Modifier.testTag("pdf-zoom-in")){Text("+")}
                }
                PdfPageControls(l,page,total,previous,next)
            }
        }
    }
}
