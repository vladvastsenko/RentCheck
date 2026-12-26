package fi.vladi.rentpdf.ui

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.documents.DocumentStore
import fi.vladi.rentpdf.media.MarkRenderer
import fi.vladi.rentpdf.media.PhotoStore
import java.io.File
import kotlinx.coroutines.*

/** Image attachments with a property identity, independent of any inspection or revision. */
@Composable fun PropertyPhotosScreen(l:Labels,repo:Repository,property:Property,photos:PhotoStore,active:Boolean,onBusyChange:(Boolean)->Unit){
    val ctx=LocalContext.current
    val store=remember{DocumentStore(ctx.applicationContext)}
    val images by remember(property.id){repo.dao.propertyPhotos(property.id)}.collectAsStateWithLifecycle(emptyList())
    val scope=rememberCoroutineScope()
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf(false)}
    var zoom by remember{mutableStateOf<ImportedDocument?>(null)}
    var deletion by remember{mutableStateOf<ImportedDocument?>(null)}
    var cameraPath by rememberSaveable(property.id){mutableStateOf("")}
    fun work(block:suspend ()->Unit){
        if(busy)return
        busy=true;error=false;onBusyChange(true)
        scope.launch{
            try{block()}catch(e:CancellationException){throw e}catch(_:Exception){error=true}
            finally{busy=false;onBusyChange(false)}
        }
    }
    suspend fun add(uri:Uri){
        val value=store.importPropertyPhoto(uri,property.id)
        try{repo.dao.insertDocument(value)}catch(t:Throwable){withContext(NonCancellable+Dispatchers.IO){store.discard(value)};throw t}
    }
    val gallery=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(active&&uris.isNotEmpty())work{
            // Continue with the remaining selected images if one is unreadable.
            for(uri in uris)try{add(uri)}catch(e:CancellationException){throw e}catch(_:Exception){error=true}
        }
    }
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
        val path=cameraPath;cameraPath=""
        if(path.isNotBlank()){
            val f=File(path)
            if(ok&&active&&!busy&&f.length()>0)work{try{add(Uri.fromFile(f))}finally{f.delete()}}
            else f.delete()
        }
    }
    fun share(value:ImportedDocument){
        try{
            val file=store.file(value);require(file.isFile)
            val uri=FileProvider.getUriForFile(ctx,ctx.packageName+".files",file)
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{
                type=value.mime;putExtra(Intent.EXTRA_STREAM,uri);clipData=ClipData.newRawUri(value.name,uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },l.s(R.string.share)))
        }catch(_:Exception){error=true}
    }
    LazyColumn(Modifier.testTag("property-photo-gallery"),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)){
        item{Text(property.name,style=MaterialTheme.typography.titleLarge)}
        if(active)item{
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedButton(enabled=!busy,onClick={
                    try{val f=photos.cameraFile();cameraPath=f.path;camera.launch(photos.cameraUri(f))}
                    catch(_:Exception){if(cameraPath.isNotBlank())File(cameraPath).delete();cameraPath="";error=true}
                },modifier=Modifier.weight(1f).testTag("property-photo-camera")){Text(l.s(R.string.camera))}
                OutlinedButton(enabled=!busy,onClick={gallery.launch(arrayOf("image/*"))},modifier=Modifier.weight(1f).testTag("property-photo-import")){Text(l.s(R.string.gallery))}
            }
        }
        if(images.isEmpty())item{Text(l.s(R.string.property_photos_empty))}
        items(images,key={it.id}){value->
            Card(Modifier.fillMaxWidth()){
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    val file=remember(value){store.file(value)}
                    val preview by produceState<Bitmap?>(null,file){this.value=withContext(Dispatchers.IO){runCatching{MarkRenderer.oriented(file,900)}.getOrNull()}}
                    val captured by produceState<String?>(null,file){this.value=withContext(Dispatchers.IO){photos.captureDate(file)}}
                    var verified by remember(value.id){mutableStateOf<Boolean?>(null)}
                    preview?.let{Image(it.asImageBitmap(),value.name,Modifier.fillMaxWidth().height(180.dp).clickable{zoom=value},contentScale=ContentScale.Fit)}
                    Text(value.name,style=MaterialTheme.typography.titleMedium)
                    Text(l.s(R.string.added_date)+": "+l.date(value.addedAt),style=MaterialTheme.typography.bodySmall)
                    captured?.let{Text(l.s(R.string.capture_date)+": "+it,style=MaterialTheme.typography.bodySmall)}
                    Text("SHA-256: "+value.sha256,style=MaterialTheme.typography.labelSmall)
                    TextButton(enabled=!busy,onClick={scope.launch{verified=store.verify(value)}}){Text(l.s(R.string.verify_photo))}
                    verified?.let{Text(l.s(if(it)R.string.hash_matches else R.string.hash_mismatch))}
                    Row{
                        TextButton(enabled=!busy,onClick={share(value)},modifier=Modifier.weight(1f)){Text(l.s(R.string.share))}
                        if(active)TextButton(enabled=!busy,onClick={deletion=value},modifier=Modifier.weight(1f)){Text(l.s(R.string.delete),color=MaterialTheme.colorScheme.error)}
                    }
                }
            }
        }
        if(busy)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
        if(error)item{Text(l.s(R.string.failed),color=MaterialTheme.colorScheme.error)}
    }
    zoom?.let{PhotoZoom(l,store.file(it),null){zoom=null}}
    deletion?.let{value->AlertDialog(onDismissRequest={deletion=null},text={Text(l.s(R.string.property_photo_delete))},
        confirmButton={TextButton(onClick={deletion=null;work{repo.dao.deleteDocument(value);withContext(Dispatchers.IO){store.discard(value)}}}){Text(l.s(R.string.delete))}},
        dismissButton={TextButton(onClick={deletion=null}){Text(l.s(R.string.cancel))}})}
}
