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
        val requests=java.util.concurrent.atomic.AtomicInteger()
        ui.setContent{
            MaterialTheme{
                ProtectionGate(locked,l,false,true,{done->requests.incrementAndGet();if(allow)locked=false;done(allow)},welcomeName="Vlad"){
                    var draft by remember{mutableStateOf("")}
                    BasicTextField(draft,{draft=it},Modifier.testTag("private-draft"))
                }
            }
        }
        ui.waitUntil(timeoutMillis=10000){requests.get()==1}
        ui.onNodeWithTag("protection-locked").assertExists()
        ui.onNodeWithTag("brand-welcome").assertExists()
        ui.onNodeWithText("RentPDF is locked.").assertDoesNotExist()
        ui.onNodeWithTag("private-draft").assertDoesNotExist()
        // After cancellation/failure, the same welcome displays a manual retry, not a second prompt loop.
        ui.onNodeWithTag("protection-unlock").assertExists()
        ui.runOnIdle{org.junit.Assert.assertEquals(1,requests.get());allow=true}
        ui.onNodeWithTag("protection-unlock").performClick()
        ui.onNodeWithTag("private-draft").performTextInput("Unsaved observation")
        ui.runOnIdle{allow=false;locked=true}
        ui.waitUntil(timeoutMillis=10000){requests.get()==3}
        ui.onNodeWithTag("protection-locked").assertExists()
        ui.onNodeWithTag("brand-welcome").assertExists()
        ui.onNodeWithTag("private-draft").assertDoesNotExist()
        ui.runOnIdle{allow=true}
        ui.onNodeWithTag("protection-unlock").performClick()
        ui.onNodeWithTag("private-draft").assertTextContains("Unsaved observation")
    }
}
