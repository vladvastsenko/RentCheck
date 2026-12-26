package fi.vladi.rentpdf

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsDeveloperFooterTest {
    @get:Rule val ui=createComposeRule()
    @Test fun settingsFooterOpensExactlyDeveloperHomepageOnTap(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val l=Labels(localizedContext(context,"en"))
        val opened=mutableListOf<String>()
        val handler=object: UriHandler {
            override fun openUri(uri:String){opened.add(uri)}
        }
        ui.setContent{
            CompositionLocalProvider(LocalUriHandler provides handler){
                MaterialTheme{
                    SettingsScreen(l,Settings(),PrototypeEntitlements.current(),null,{},{}){}
                }
            }
        }
        val footer=ui.onNodeWithTag("settings-developer-website")
        footer.performScrollTo().assertIsDisplayed().assertHasClickAction()
        footer.assertTextContains("VLADI Mobile Tools & Vision · vladi.fi")
        ui.runOnIdle{assertTrue(opened.isEmpty())}
        footer.performClick()
        ui.runOnIdle{assertEquals(listOf("https://vladi.fi/"),opened)}
    }
}
