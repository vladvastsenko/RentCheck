package fi.vladi.rentpdf

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatActivity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import fi.vladi.rentpdf.security.AppLock
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.ui.*
import fi.vladi.rentpdf.media.PhotoStore
import fi.vladi.rentpdf.calendar.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity:AppCompatActivity(){
    companion object{private val cacheCleanupStarted=java.util.concurrent.atomic.AtomicBoolean(false)}
    private lateinit var appLock:AppLock
    private val offReceiver=object:BroadcastReceiver(){override fun onReceive(context:Context,intent:Intent){if(intent.action==Intent.ACTION_SCREEN_OFF)appLock.screenOff()}}
    override fun onStart(){super.onStart();appLock.onStart()}
    override fun onStop(){appLock.onStop();super.onStop()}
    override fun onDestroy(){unregisterReceiver(offReceiver);appLock.cancelAuthentication();super.onDestroy()}
    private var incoming by mutableStateOf<Uri?>(null)
    private fun receive(intent:Intent?){
        val uri=when(intent?.action){Intent.ACTION_VIEW->intent.data;Intent.ACTION_SEND->@Suppress("DEPRECATION") (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM));else->null}
        if(uri?.scheme=="content")incoming=uri
    }
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);receive(intent)}
    override fun onSaveInstanceState(outState:Bundle){
        incoming?.let{outState.putString("pending_exchange_uri",it.toString())}
        super.onSaveInstanceState(outState)
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null)receive(intent) else incoming=savedInstanceState.getString("pending_exchange_uri")?.let(Uri::parse)
        appLock=AppLock(this)
        ContextCompat.registerReceiver(this,offReceiver,IntentFilter(Intent.ACTION_SCREEN_OFF),ContextCompat.RECEIVER_NOT_EXPORTED)
        enableEdgeToEdge()
        val repo=Repository(RentDatabase.get(this))
        val settingsRepo=SettingsRepository(applicationContext)
        val store=PhotoStore(applicationContext)
        setContent{
            LaunchedEffect(Unit){
                withContext(Dispatchers.IO){
                    // Stale plaintext work directories from an interrupted backup are private and removed.
                    cacheDir.listFiles().orEmpty().filter{it.isDirectory&&it.name.startsWith("rentbackup-")&&System.currentTimeMillis()-it.lastModified()>24L*60*60*1000}.forEach{it.deleteRecursively()}
                    // Shared encrypted copies are temporary; never remove a current share.
                    java.io.File(cacheDir,"backup-share").listFiles().orEmpty().filter{it.isDirectory&&System.currentTimeMillis()-it.lastModified()>24L*60*60*1000}.forEach{it.deleteRecursively()}
                    if(cacheCleanupStarted.compareAndSet(false,true)){
                        val cutoff=System.currentTimeMillis()-24L*60*60*1000
                        listOf("exchange-stage","exchange-out","camera-captures").forEach{name->
                            java.io.File(cacheDir,name).listFiles().orEmpty().filter{it.lastModified()<cutoff}.forEach{it.deleteRecursively()}
                        }
                    }
                    repo.dao.unhashedPhotos().forEach{photo->
                    runCatching{val file=store.file(photo.original);repo.dao.fillPhotoMetadata(photo.id,store.hash(file),store.captureDate(file))}
                }}
            }
            val settings by settingsRepo.values.collectAsStateWithLifecycle(initialValue=Settings())
            LaunchedEffect(settings.remindersEnabled){Reminders.schedule(applicationContext,settings.remindersEnabled)}
            val dark=when(settings.theme){"dark"->true;"light"->false;else->isSystemInDarkTheme()}
            val colors=remember(dark){rentPdfColors(dark)}
            SideEffect{
                androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).apply{
                    isAppearanceLightStatusBars=!dark
                    isAppearanceLightNavigationBars=!dark
                }
            }
            val labels=remember(settings.language){Labels(localizedContext(this,settings.language))}
            MaterialTheme(colorScheme=colors){
                val showRegularWelcome=remember{!appLock.locked}
                ProtectionGate(appLock.locked,labels,appLock.authenticating,appLock.available(),{done->appLock.unlock(labels,done)},welcomeName=settings.name){
                    RentApp(repo,settingsRepo,settings,labels,store,if(appLock.locked)null else incoming,appLock=appLock,showInitialWelcome=showRegularWelcome){incoming=null}
                }
            }
        }
    }
}
