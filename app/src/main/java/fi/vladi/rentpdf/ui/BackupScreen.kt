package fi.vladi.rentpdf.ui

import android.net.Uri
import android.content.Intent
import android.content.ClipData
import androidx.core.content.FileProvider
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.backup.*
import fi.vladi.rentpdf.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.*

@Composable fun BackupScreen(l:Labels,entitlement:Entitlement,settingsRepo:SettingsRepository,onBusyChange:(Boolean)->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    val store=remember{BackupStore(ctx.applicationContext,RentDatabase.get(ctx))}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    var failed by remember{mutableStateOf(false)}
    var exporting by remember{mutableStateOf(false)}
    var exportMode by remember{mutableStateOf("picker")}
    val folderStore=remember{BackupFolder(ctx.contentResolver)}
    val folderUri by settingsRepo.backupFolder.collectAsStateWithLifecycle(initialValue=null)
    // Only the URI is persisted; the Android provider controls its actual permission.
    val folder=folderUri?.let(Uri::parse)
    val folderLabel by produceState<String?>(null,folder){value=withContext(Dispatchers.IO){folder?.takeIf{folderStore.hasWriteAccess(it)}?.let(folderStore::displayName)}}
    val folderAvailable=folder?.let(folderStore::hasWriteAccess)==true
    var restoreUri by remember{mutableStateOf<Uri?>(null)}
    var pendingPresentation by remember{mutableStateOf<BackupPresentation?>(null)}
    // Passwords remain only in memory and never enter saved state or settings.
    var exportPassword by remember{mutableStateOf("")}
    fun runWork(block:suspend ()->Unit){
        if(busy)return
        busy=true;onBusyChange(true);failed=false;message=""
        scope.launch{
            try{block()}catch(e:CancellationException){throw e}
            catch(e:BackupConflict){failed=true;message=l.s(R.string.backup_conflict)}
            catch(_:Exception){failed=true;message=l.s(R.string.backup_error)}
            finally{busy=false;onBusyChange(false)}
        }
    }
    val chooseFolder=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        if(uri!=null&&entitlement.permits(Feature.DRIVE))runWork{
            val previous=settingsRepo.backupFolder.first()?.let(Uri::parse)
            val alreadyHeld=withContext(Dispatchers.IO){folderStore.hasWriteAccess(uri)}
            try{
                withContext(Dispatchers.IO){folderStore.retain(uri)}
                settingsRepo.setBackupFolder(uri.toString())
            }catch(t:Throwable){
                if(!alreadyHeld)withContext(NonCancellable+Dispatchers.IO){folderStore.release(uri)}
                throw t
            }
            if(previous!=null&&previous!=uri)withContext(Dispatchers.IO){folderStore.release(previous)}
        }
    }
    val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        val password=exportPassword;exportPassword=""
        if(uri!=null&&password.isNotEmpty())runWork{
            val presentation=BackupPresentation.from(settingsRepo.values.first())
            withContext(Dispatchers.IO){requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use{store.export(it,password,presentation)}}
            message=l.s(R.string.backup_saved)
        }
    }
    val open=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->restoreUri=uri}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=12.dp).testTag("backup-screen"),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text(l.s(R.string.backup_intro))
        Text(l.s(R.string.backup_cloud_note),style=MaterialTheme.typography.bodyMedium)
        Button(enabled=!busy&&entitlement.permits(Feature.BACKUPS),onClick={exportMode="picker";exporting=true},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.backup_create))}
        if(entitlement.permits(Feature.DRIVE))OutlinedButton(enabled=!busy,onClick={exportMode="share";exporting=true},modifier=Modifier.fillMaxWidth().testTag("backup-share")){Text(l.s(R.string.share)+" / Google Drive")}
        if(entitlement.permits(Feature.DRIVE)){
            Text(l.s(R.string.backup_folder),style=MaterialTheme.typography.titleMedium)
            if(folderAvailable)Text(folderLabel?:l.s(R.string.backup_folder),style=MaterialTheme.typography.bodyMedium)
            OutlinedButton(enabled=!busy,onClick={
                try{chooseFolder.launch(folder)}catch(_:Exception){failed=true;message=l.s(R.string.backup_error)}
            },modifier=Modifier.fillMaxWidth().testTag("backup-choose-folder")){Text(l.s(R.string.backup_choose_folder))}
            if(folderAvailable)Button(enabled=!busy,onClick={exportMode="folder";exporting=true},modifier=Modifier.fillMaxWidth().testTag("backup-save-folder")){Text(l.s(R.string.backup_save_folder))}
            if(folderUri!=null)TextButton(enabled=!busy,onClick={runWork{
                settingsRepo.setBackupFolder(null)
                folder?.let{withContext(Dispatchers.IO){folderStore.release(it)}}
            }}){Text(l.s(R.string.backup_forget_folder))}
            Text(l.s(R.string.backup_folder_note),style=MaterialTheme.typography.bodySmall)
        }
        if(!entitlement.permits(Feature.BACKUPS))Text(l.s(R.string.premium),color=MaterialTheme.colorScheme.primary)
        OutlinedButton(enabled=!busy,onClick={open.launch(arrayOf("*/*"))},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.backup_restore))}
        Text(l.s(R.string.backup_merge_note),style=MaterialTheme.typography.bodyMedium)
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(message.isNotBlank())Text(message,color=if(failed)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    }
    if(exporting)BackupPasswordDialog(l,true,{exporting=false}){password->
        exporting=false
        if(exportMode=="folder")runWork{
            val target=requireNotNull(folder)
            val presentation=BackupPresentation.from(settingsRepo.values.first())
            withContext(Dispatchers.IO){
                val temp=File.createTempFile("rentpdf-folder-export-",".rentbackup",ctx.cacheDir)
                try{
                    temp.outputStream().use{store.export(it,password,presentation)}
                    folderStore.save(target,temp)
                }finally{temp.delete()}
            }
            message=l.s(R.string.backup_saved)
        }else if(exportMode=="share")runWork{
            val presentation=BackupPresentation.from(settingsRepo.values.first())
            val file=withContext(Dispatchers.IO){
                val dir=File(ctx.cacheDir,"backup-share/"+newId()).apply{check(mkdirs())}
                val output=File(dir,"RentPDF_"+DateOnly.today()+".rentbackup")
                try{output.outputStream().use{store.export(it,password,presentation)};output}
                catch(t:Throwable){dir.deleteRecursively();throw t}
            }
            val uri=FileProvider.getUriForFile(ctx,ctx.packageName+".files",file)
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{
                type="application/octet-stream";putExtra(Intent.EXTRA_STREAM,uri);clipData=ClipData.newRawUri(file.name,uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },l.s(R.string.share)))
        }else{exportPassword=password;create.launch("RentPDF_"+DateOnly.today()+".rentbackup")}
    }
    restoreUri?.let{uri->BackupPasswordDialog(l,false,{restoreUri=null}){password->
        restoreUri=null;runWork{
            val result=withContext(Dispatchers.IO){requireNotNull(ctx.contentResolver.openInputStream(uri)).use{store.restore(it,password)}}
            message=l.s(R.string.backup_restored,result.inserted,result.reused,result.files)
            pendingPresentation=result.presentation
        }
    }}
    if(!LocalProtectionLocked.current)pendingPresentation?.let{presentation->
        AlertDialog(onDismissRequest={pendingPresentation=null},title={Text(l.s(R.string.backup_settings_title))},
            text={Text(l.s(R.string.backup_settings_note))},
            confirmButton={TextButton(onClick={
                pendingPresentation=null
                val restoredMessage=message
                runWork{
                    try{settingsRepo.restorePresentation(presentation);message=restoredMessage}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){failed=true;message=l.s(R.string.backup_settings_failed)}
                }
            }){Text(l.s(R.string.confirm))}},
            dismissButton={TextButton(onClick={pendingPresentation=null}){Text(l.s(R.string.cancel))}})
    }
}
@Composable private fun BackupPasswordDialog(l:Labels,create:Boolean,dismiss:()->Unit,submit:(String)->Unit){
    var password by remember{mutableStateOf("")}
    var repeat by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=dismiss,title={Text(l.s(if(create)R.string.backup_create else R.string.backup_restore))},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(l.s(if(create)R.string.backup_password_note else R.string.backup_merge_note))
            OutlinedTextField(password,{password=it},label={Text(l.s(R.string.exchange_password))},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
            if(create)OutlinedTextField(repeat,{repeat=it},label={Text(l.s(R.string.backup_password_repeat))},singleLine=true,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
        }
    },confirmButton={TextButton(enabled=password.length in 8..1024&&(!create||repeat==password),onClick={val value=password;password="";repeat="";submit(value)}){Text(l.s(R.string.confirm))}},dismissButton={TextButton(onClick=dismiss){Text(l.s(R.string.cancel))}})
}
