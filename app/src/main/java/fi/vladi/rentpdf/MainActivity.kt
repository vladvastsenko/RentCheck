package fi.vladi.rentpdf

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.ui.*
import fi.vladi.rentpdf.media.PhotoStore
import fi.vladi.rentpdf.calendar.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity:ComponentActivity(){
    private var incoming by mutableStateOf<Uri?>(null)
    private fun receive(intent:Intent?){
        val uri=when(intent?.action){Intent.ACTION_VIEW->intent.data;Intent.ACTION_SEND->@Suppress("DEPRECATION") (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM));else->null}
        if(uri?.scheme=="content")incoming=uri
    }
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);receive(intent)}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null)receive(intent)
        enableEdgeToEdge()
        val repo=Repository(RentDatabase.get(this))
        val settingsRepo=SettingsRepository(applicationContext)
        val store=PhotoStore(applicationContext)
        setContent{
            LaunchedEffect(Unit){
                withContext(Dispatchers.IO){
                    // Stale plaintext work directories from an interrupted backup are private and removed.
                    cacheDir.listFiles().orEmpty().filter{it.isDirectory&&it.name.startsWith("rentbackup-")&&System.currentTimeMillis()-it.lastModified()>24L*60*60*1000}.forEach{it.deleteRecursively()}
                    repo.dao.unhashedPhotos().forEach{photo->
                    runCatching{val file=store.file(photo.original);repo.dao.fillPhotoMetadata(photo.id,store.hash(file),store.captureDate(file))}
                }}
            }
            val settings by settingsRepo.values.collectAsStateWithLifecycle(initialValue=Settings())
            LaunchedEffect(settings.remindersEnabled){Reminders.schedule(applicationContext,settings.remindersEnabled)}
            val dark=when(settings.theme){"dark"->true;"light"->false;else->isSystemInDarkTheme()}
            val colors=if(dark)darkColorScheme(primary=Color(0xFF9EF3D8),secondary=Color(0xFFBCC7C8),surface=Color(0xFF182425),background=Color(0xFF101A1B))
                else lightColorScheme(primary=Color(0xFF087F83),secondary=Color(0xFF26343D),tertiary=Color(0xFF9EF3D8),background=Color(0xFFF2F5F5),surface=Color.White)
            val labels=remember(settings.language){Labels(localizedContext(this,settings.language))}
            MaterialTheme(colorScheme=colors){RentApp(repo,settingsRepo,settings,labels,store,incoming){incoming=null}}
        }
    }
}
