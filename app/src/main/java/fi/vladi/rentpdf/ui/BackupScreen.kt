package fi.vladi.rentpdf.ui

import android.net.Uri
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
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.backup.*
import fi.vladi.rentpdf.data.*
import kotlinx.coroutines.*

@Composable fun BackupScreen(l:Labels,entitlement:Entitlement,onBusyChange:(Boolean)->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    val store=remember{BackupStore(ctx.applicationContext,RentDatabase.get(ctx))}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    var failed by remember{mutableStateOf(false)}
    var exporting by remember{mutableStateOf(false)}
    var restoreUri by remember{mutableStateOf<Uri?>(null)}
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
    val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        val password=exportPassword;exportPassword=""
        if(uri!=null&&password.isNotEmpty())runWork{
            withContext(Dispatchers.IO){requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use{store.export(it,password)}}
            message=l.s(R.string.backup_saved)
        }
    }
    val open=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->restoreUri=uri}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=12.dp).testTag("backup-screen"),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text(l.s(R.string.backup_intro))
        Button(enabled=!busy&&entitlement.permits(Feature.BACKUPS),onClick={exporting=true},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.backup_create))}
        if(!entitlement.permits(Feature.BACKUPS))Text(l.s(R.string.premium),color=MaterialTheme.colorScheme.primary)
        OutlinedButton(enabled=!busy,onClick={open.launch(arrayOf("*/*"))},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.backup_restore))}
        Text(l.s(R.string.backup_merge_note),style=MaterialTheme.typography.bodyMedium)
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(message.isNotBlank())Text(message,color=if(failed)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    }
    if(exporting)BackupPasswordDialog(l,true,{exporting=false}){password->
        exporting=false;exportPassword=password;create.launch("RentPDF_"+DateOnly.today()+".rentbackup")
    }
    restoreUri?.let{uri->BackupPasswordDialog(l,false,{restoreUri=null}){password->
        restoreUri=null;runWork{
            val result=withContext(Dispatchers.IO){requireNotNull(ctx.contentResolver.openInputStream(uri)).use{store.restore(it,password)}}
            message=l.s(R.string.backup_restored,result.inserted,result.reused,result.files)
        }
    }}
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
