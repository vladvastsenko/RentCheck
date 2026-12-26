package fi.vladi.rentpdf

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentpdf.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.compose.foundation.text.BasicTextField

@RunWith(AndroidJUnit4::class)
class ProtectionGateTest{
    @get:Rule val ui=createComposeRule()
    @Test fun startsLockedAndPreservesDraftAfterRelocking(){
        val l=Labels(localizedContext(InstrumentationRegistry.getInstrumentation().targetContext,"en"))
        var locked by mutableStateOf(true)
        var allow by mutableStateOf(false)
        ui.setContent{
            MaterialTheme{
                ProtectionGate(locked,l,false,true,{done->if(allow)locked=false;done(allow)}){
                    var draft by remember{mutableStateOf("")}
                    BasicTextField(draft,{draft=it},Modifier.testTag("private-draft"))
                }
            }
        }
        ui.onNodeWithTag("protection-locked").assertExists()
        ui.onNodeWithTag("private-draft").assertDoesNotExist()
        ui.onNodeWithTag("protection-unlock").performClick()
        ui.onNodeWithTag("protection-locked").assertExists()
        ui.runOnIdle{allow=true}
        ui.onNodeWithTag("protection-unlock").performClick()
        ui.onNodeWithTag("private-draft").performTextInput("Unsaved observation")
        ui.runOnIdle{locked=true}
        ui.onNodeWithTag("protection-locked").assertExists()
        ui.onNodeWithTag("protection-unlock").performClick()
        ui.onNodeWithTag("private-draft").assertTextContains("Unsaved observation")
    }
}
