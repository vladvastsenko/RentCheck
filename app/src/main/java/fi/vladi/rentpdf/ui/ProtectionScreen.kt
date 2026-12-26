package fi.vladi.rentpdf.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.security.AppLock

internal val LocalProtectionLocked=compositionLocalOf{false}

/** Never mount private content before the first unlock. Afterwards a modal
 * covers it without discarding in-progress forms and pending file operations. */
@Composable fun ProtectionGate(locked:Boolean,l:Labels,authenticating:Boolean,available:Boolean,unlock:((Boolean)->Unit)->Unit,welcomeName:String="",content:@Composable ()->Unit){
    var mounted by remember{mutableStateOf(!locked)}
    if(!locked&&!mounted)SideEffect{mounted=true}
    if(mounted)CompositionLocalProvider(LocalProtectionLocked provides locked){
        Box(Modifier.fillMaxSize().then(if(locked)Modifier.clearAndSetSemantics{} else Modifier)){content()}
    }
    if(locked){
        // Keep private content behind the secure modal, including on relock.
        // Attempt exactly once per lock; cancellation leaves a retry on the same welcome screen.
        var attempted by remember{mutableStateOf(false)}
        val latestUnlock by rememberUpdatedState(unlock)
        val lifecycle=LocalLifecycleOwner.current.lifecycle
        val lifecycleState by lifecycle.currentStateFlow.collectAsState()
        val resumed=lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
        fun requestUnlock(){attempted=true;latestUnlock{}}
        Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false,usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn,decorFitsSystemWindows=false)){
            BackHandler{}
            Surface(Modifier.fillMaxSize().testTag("protection-locked"),color=MaterialTheme.colorScheme.background){
                BrandWelcome(l,welcomeName){
                    if(!available)Text(l.s(R.string.protection_unavailable),color=MaterialTheme.colorScheme.error)
                    if(attempted&&!authenticating&&available){
                        Button(enabled=resumed,onClick=::requestUnlock,modifier=Modifier.widthIn(max=320.dp).fillMaxWidth().testTag("protection-unlock")){Text(l.s(R.string.protection_unlock))}
                    }
                }
            }
        }
        // Let the welcome window attach before the Android-owned authentication UI opens.
        LaunchedEffect(resumed,available,authenticating){
            if(resumed&&available&&!authenticating&&!attempted){
                withFrameNanos{}
                if(!attempted)requestUnlock()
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
