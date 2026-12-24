package fi.vladi.rentpdf

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentpdf.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Activity/Compose click-through on the fresh CI installation.
 * The persistent application DB is checked after the UI has saved the result. */
@RunWith(AndroidJUnit4::class)
class InspectionNavigationTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    private fun waitFor(tag:String){
        ui.waitUntil(timeoutMillis=20000){
            runCatching{ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}.getOrDefault(false)
        }
    }
    private fun tap(tag:String){
        waitFor(tag)
        ui.waitUntil(timeoutMillis=10000){runCatching{ui.onAllNodes(hasTestTag(tag) and isEnabled()).fetchSemanticsNodes().isNotEmpty()}.getOrDefault(false)}
        ui.onNodeWithTag(tag).assertIsEnabled().performClick()
    }
    @Test fun startEachInspectionFromHomeWithoutPreconfiguredRoomsAndSaveAnElement(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val dao=RentDatabase.get(ctx).dao()
        // The workflow runs on a clean emulator, no seeded properties or rooms.
        assertTrue(runBlocking{dao.properties().first().isEmpty()})
        tap("new-check")
        tap("add-property-inline")
        waitFor("property-name")
        val name="UI home "+newId().take(6)
        ui.onNodeWithTag("property-name").performTextInput(name)
        tap("save-property")
        waitFor("start-inspection")
        val property=runBlocking{dao.properties().first().single{it.name==name}}
        CheckKind.entries.forEachIndexed{index,kind->
            if(index!=0)tap("new-check")
            tap("select-kind")
            tap("select-kind-${kind.name}")
            tap("start-inspection")
            waitFor("inspection-screen")
            assertEquals(0,runBlocking{dao.roomList(property.id).size})
            val created=runBlocking{dao.inspections().first().filter{it.propertyId==property.id&&it.kind==kind.name}}
            assertEquals(kind.name,created.single().kind)
            if(kind!=CheckKind.CUSTOM){
                tap("navigate-back") // history
                tap("navigate-back") // home
            }
        }
        // Add the first room inside the new draft, without leaving the inspection.
        tap("add-inspection-room")
        tap("room-kind")
        tap("room-kind-KITCHEN")
        tap("save-inspection-room")
        waitFor("room-screen")
        tap("element-FLOOR")
        tap("select-condition")
        tap("select-condition-GOOD")
        ui.onNodeWithTag("item-screen").performScrollToNode(hasTestTag("item-comment"))
        ui.onNodeWithTag("item-comment").performTextInput("Checked in UI")
        ui.onNodeWithTag("item-screen").performScrollToNode(hasTestTag("save-item"))
        tap("save-item")
        ui.waitUntil(timeoutMillis=10000){
            runBlocking{
                val current=dao.inspections().first().single{it.propertyId==property.id&&it.kind==CheckKind.CUSTOM.name}
                dao.load(current.id)?.rooms?.flatMap{it.items}?.any{it.item.kind==ElementKind.FLOOR.name&&it.item.condition==Condition.GOOD.name&&it.item.comment=="Checked in UI"}==true
            }
        }
        assertEquals(RoomKind.KITCHEN.name,runBlocking{dao.roomList(property.id).single().kind})
    }
}
