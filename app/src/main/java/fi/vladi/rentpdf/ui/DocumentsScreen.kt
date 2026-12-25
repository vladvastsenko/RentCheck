package fi.vladi.rentpdf.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.documents.DocumentStore
import fi.vladi.rentpdf.pdf.ReportFiles
import java.io.File
import kotlinx.coroutines.*

@Composable fun DocumentsScreen(l:Labels,repo:Repository,properties:List<Property>,initialProperty:String?=null,onBusyChange:(Boolean)->Unit={}){
    val ctx=LocalContext.current
    val store=remember{DocumentStore(ctx.applicationContext)}
    val docs by repo.dao.documents().collectAsStateWithLifecycle(emptyList())
    val reports=remember{ReportFiles.list(File(ctx.filesDir,"reports"))}
    val scope=rememberCoroutineScope()
    var filter by rememberSaveable(initialProperty){mutableStateOf(initialProperty.orEmpty())}
    var importProperty by rememberSaveable(initialProperty){mutableStateOf(initialProperty.orEmpty())}
    var selectedReport by remember{mutableStateOf<File?>(null)}
    var selectedDocument by remember{mutableStateOf<ImportedDocument?>(null)}
    var adding by remember{mutableStateOf(false)}
    var deleting by remember{mutableStateOf<ImportedDocument?>(null)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf(false)}
    fun runWork(block:suspend ()->Unit){if(busy)return;busy=true;onBusyChange(true);error=false;scope.launch{try{block()}catch(e:CancellationException){throw e}catch(_:Exception){error=true}finally{busy=false;onBusyChange(false)}}}
    val import=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)runWork{
            val pid=importProperty.takeIf{it.isNotBlank()}
            val value=store.import(uri,pid)
            try{repo.dao.insertDocument(value)}catch(t:Throwable){withContext(Dispatchers.IO){store.discard(value)};throw t}
            filter=pid.orEmpty()
        }
    }
    fun external(doc:ImportedDocument,share:Boolean){
        try{
            val file=store.file(doc);require(file.isFile)
            val uri=FileProvider.getUriForFile(ctx,ctx.packageName+".files",file)
            val intent=Intent(if(share)Intent.ACTION_SEND else Intent.ACTION_VIEW).apply{
                if(share){type=doc.mime;putExtra(Intent.EXTRA_STREAM,uri)}else setDataAndType(uri,doc.mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData=android.content.ClipData.newRawUri(doc.name,uri)
            }
            ctx.startActivity(Intent.createChooser(intent,l.s(if(share)R.string.share else R.string.document_open)))
        }catch(_:Exception){error=true}
    }
    fun closeViewer(){selectedReport=null;selectedDocument=null}
    BackHandler(enabled=!busy&&(selectedReport!=null||selectedDocument!=null)){closeViewer()}
    val selected=selectedDocument
    if(selectedReport!=null||selected!=null){
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            TextButton(onClick=::closeViewer){Text(l.s(R.string.back))}
            if(selectedReport!=null)PdfViewer(l,selectedReport!!)
            else if(selected!=null){
                Text(selected.name,style=MaterialTheme.typography.titleLarge)
                if(selected.mime=="application/pdf"||selected.name.endsWith(".pdf",true))PdfViewer(l,store.file(selected))
                else{
                    Button(onClick={external(selected,false)},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.document_open))}
                    OutlinedButton(onClick={external(selected,true)},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.share))}
                }
                TextButton(enabled=!busy,onClick={deleting=selected}){Text(l.s(R.string.delete),color=MaterialTheme.colorScheme.error)}
            }
            if(error)Text(l.s(R.string.failed),color=MaterialTheme.colorScheme.error)
        }
    }else{
        LazyColumn(Modifier.testTag("documents-screen"),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(vertical=12.dp)){
            item{
                Button(enabled=!busy,onClick={importProperty=filter;adding=true},modifier=Modifier.fillMaxWidth().testTag("import-document")){Text(l.s(R.string.document_import))}
                SimpleChoice(l.s(R.string.properties),listOf("")+properties.map{it.id},filter,{id->properties.find{it.id==id}?.name?:l.s(R.string.document_all)}){filter=it}
            }
            val visible=docs.filter{filter.isBlank()||it.propertyId==filter}
            if(visible.isEmpty())item{Text(l.s(R.string.document_empty))}
            items(visible,key={it.id}){doc->
                Card(onClick={selectedDocument=doc},modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
                    Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Icon(Icons.Default.Description,null,tint=MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)){Text(doc.name,style=MaterialTheme.typography.titleMedium);Text(listOfNotNull(properties.find{it.id==doc.propertyId}?.name,l.date(doc.addedAt)).joinToString(" · "),style=MaterialTheme.typography.bodySmall)}
                    }
                }
            }
            // Legacy reports remain in the global archive; existing files never get guessed property links.
            val reportList=reports.filter{filter.isBlank()||ReportFiles.propertyId(it)==filter}
            if(reportList.isNotEmpty())item{Text(l.s(R.string.pdf_report),style=MaterialTheme.typography.titleLarge)}
            items(reportList,key={it.absolutePath}){f->Card(onClick={selectedReport=f},modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp)){Text(f.name);Text(l.date(f.lastModified()),style=MaterialTheme.typography.bodySmall)}}}
            if(busy)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
            if(error)item{Text(l.s(R.string.failed),color=MaterialTheme.colorScheme.error)}
        }
    }
    if(adding)AlertDialog(onDismissRequest={adding=false},title={Text(l.s(R.string.document_import))},text={
        Column{Text(l.s(R.string.document_limit));SimpleChoice(l.s(R.string.properties),listOf("")+properties.map{it.id},importProperty,{id->properties.find{it.id==id}?.name?:l.s(R.string.none)}){importProperty=it}}
    },confirmButton={TextButton(onClick={adding=false;import.launch(arrayOf("*/*"))}){Text(l.s(R.string.document_import))}},dismissButton={TextButton(onClick={adding=false}){Text(l.s(R.string.cancel))}})
    deleting?.let{doc->AlertDialog(onDismissRequest={deleting=null},text={Text(l.s(R.string.document_delete))},confirmButton={TextButton(onClick={deleting=null;runWork{repo.dao.deleteDocument(doc);withContext(Dispatchers.IO){store.discard(doc)};closeViewer()}}){Text(l.s(R.string.delete))}},dismissButton={TextButton(onClick={deleting=null}){Text(l.s(R.string.cancel))}})}
}
