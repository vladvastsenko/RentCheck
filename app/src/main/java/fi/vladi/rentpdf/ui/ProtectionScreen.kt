package fi.vladi.rentpdf.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.security.AppLock

internal val LocalProtectionLocked=compositionLocalOf{false}

/** Never mount private content before the first unlock. Afterwards a modal
 * covers it without discarding in-progress forms and pending file operations. */
@Composable fun ProtectionGate(locked:Boolean,l:Labels,authenticating:Boolean,available:Boolean,unlock:((Boolean)->Unit)->Unit,content:@Composable ()->Unit){
    var mounted by remember{mutableStateOf(!locked)}
    if(!locked&&!mounted)SideEffect{mounted=true}
    if(mounted)CompositionLocalProvider(LocalProtectionLocked provides locked){
        Box(Modifier.fillMaxSize().then(if(locked)Modifier.clearAndSetSemantics{} else Modifier)){content()}
    }
    if(locked){
        var failed by remember{mutableStateOf(false)}
        Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false,usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn,decorFitsSystemWindows=false)){
            BackHandler{}
            Surface(Modifier.fillMaxSize().testTag("protection-locked"),color=MaterialTheme.colorScheme.background){
                Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),contentAlignment=Alignment.Center){
                    Column(Modifier.widthIn(max=420.dp).fillMaxWidth().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)){
                        Icon(Icons.Default.Lock,null,Modifier.size(64.dp),tint=MaterialTheme.colorScheme.primary)
                        Text("RentPDF",style=MaterialTheme.typography.headlineMedium)
                        Text(l.s(R.string.protection_locked))
                        if(!available)Text(l.s(R.string.protection_unavailable),color=MaterialTheme.colorScheme.error)
                        Button(enabled=available&&!authenticating,onClick={failed=false;unlock{ok->failed=!ok}},modifier=Modifier.fillMaxWidth().testTag("protection-unlock")){Text(l.s(R.string.protection_unlock))}
                        if(failed)Text(l.s(R.string.protection_failed),color=MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable fun ProtectionSettings(l:Labels,lock:AppLock){
    var failed by remember{mutableStateOf(false)}
    val available=lock.available()
    Card{
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text(l.s(R.string.protection_title),style=MaterialTheme.typography.titleMedium);Text(l.s(R.string.protection_device))}
                Switch(checked=lock.enabled,enabled=available&&!lock.authenticating,onCheckedChange={value->failed=false;lock.configure(value,l){ok->failed=!ok}},modifier=Modifier.testTag("protection-toggle"))
            }
            Text(l.s(R.string.protection_note),style=MaterialTheme.typography.bodyMedium)
            if(!available)Text(l.s(R.string.protection_unavailable),color=MaterialTheme.colorScheme.error)
            if(failed)Text(l.s(R.string.protection_failed),color=MaterialTheme.colorScheme.error)
        }
    }
}
