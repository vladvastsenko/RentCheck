package fi.vladi.rentcheck

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.vladi.rentcheck.data.*
import fi.vladi.rentcheck.ui.*
import fi.vladi.rentcheck.media.PhotoStore

class MainActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo=Repository(RentDatabase.get(this))
        val settingsRepo=SettingsRepository(applicationContext)
        setContent{
            val settings by settingsRepo.values.collectAsStateWithLifecycle(initialValue=Settings())
            val dark=when(settings.theme){"dark"->true;"light"->false;else->isSystemInDarkTheme()}
            val colors=if(dark)darkColorScheme(primary=Color(0xFF76D7D1),secondary=Color(0xFFBCC7C8),surface=Color(0xFF182425),background=Color(0xFF101A1B))
                else lightColorScheme(primary=Color(0xFF087F80),secondary=Color(0xFF354D51),background=Color(0xFFF2F5F5),surface=Color.White)
            val labels=remember(settings.language){Labels(localizedContext(this,settings.language))}
            MaterialTheme(colorScheme=colors){RentApp(repo,settingsRepo,settings,labels,PhotoStore(applicationContext))}
        }
    }
}
