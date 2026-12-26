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
    private fun chooseDate(tag:String,day:Int,scroll:Boolean=true){
        if(scroll)ui.onNodeWithTag(tag).performScrollTo()
        tap(tag)
        waitFor("calendar-picker")
        // Material3 exposes the complete spoken date as semantic Text on the day button.
        val expected=DateOnly.today().withDayOfMonth(day)
            .format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d, uuuu",java.util.Locale.US))
        val matcher=hasClickAction() and hasText(expected,substring=true)
        try{
            ui.waitUntil(timeoutMillis=10000){runCatching{ui.onAllNodes(matcher).fetchSemanticsNodes().size==1}.getOrDefault(false)}
            ui.onNode(matcher).assertIsEnabled().performClick()
        }catch(e:Throwable){
            ui.onNodeWithTag("calendar-picker",useUnmergedTree=true).printToLog("CalendarSemantics")
            throw e
        }
        ui.onNodeWithTag("calendar-confirm").performScrollTo()
        tap("calendar-confirm")
    }
    @Test fun startEachInspectionFromHomeWithoutPreconfiguredRoomsAndSaveAnElement(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val dao=RentDatabase.get(ctx).dao()
        runBlocking{SettingsRepository(ctx).save(Settings(language="en"))}
        val month=DateOnly.today()
        // The workflow runs on a clean emulator, no seeded properties or rooms.
        assertTrue(runBlocking{dao.properties().first().isEmpty()})
        waitFor("home-screen")
        ui.onNodeWithTag("home-screen").performScrollToNode(hasTestTag("home-compare"))
        tap("home-compare")
        waitFor("compare-picker")
        ui.onNodeWithTag("compare-picker").assertIsDisplayed()
        tap("navigate-back")
        tap("open-plans")
        waitFor("plans-screen")
        ui.onNodeWithTag("plans-screen").assertIsDisplayed()
        tap("navigate-back")
        ui.onNodeWithTag("home-screen").performScrollToNode(hasTestTag("home-calendar"))
        tap("home-calendar")
        waitFor("calendar-screen")
        ui.onNodeWithTag("calendar-screen").performScrollToNode(hasTestTag("add-event"))
        tap("add-event")
        ui.onNodeWithTag("event-title").performTextInput("Calendar test")
        tap("save-event")
        ui.waitUntil(timeoutMillis=10000){runBlocking{dao.events().first().any{it.title=="Calendar test"}}}
        tap("navigate-back")
        ui.onNodeWithTag("home-screen").performScrollToNode(hasTestTag("home-documents"))
        tap("home-documents");waitFor("documents-screen");tap("navigate-back")
        ui.onNodeWithTag("home-screen").performScrollToNode(hasTestTag("home-settings"))
        tap("home-settings")
        waitFor("open-pdf-profile")
        ui.onNodeWithTag("open-pdf-profile").performScrollTo()
        tap("open-pdf-profile");waitFor("pdf-profile-screen")
        ui.onNodeWithTag("pdf-prepared-by").performScrollTo()
        ui.onNodeWithTag("pdf-prepared-by").performTextInput("Sample preparer")
        ui.onNodeWithTag("save-pdf-profile").performScrollTo()
        tap("save-pdf-profile")
        waitFor("open-backup")
        ui.onNodeWithTag("open-backup").performScrollTo()
        tap("open-backup");waitFor("backup-screen");tap("navigate-back");tap("navigate-back")
        tap("new-check")
        tap("add-property-inline")
        waitFor("property-name")
        val name="UI home "+newId().take(6)
        ui.onNodeWithTag("property-name").performTextInput(name)
        chooseDate("lease-start",5)
        chooseDate("lease-end",25)
        tap("save-property")
        waitFor("start-inspection")
        val property=runBlocking{dao.properties().first().single{it.name==name}}
        assertEquals(month.withDayOfMonth(5).toString(),property.leaseStart)
        assertEquals(month.withDayOfMonth(25).toString(),property.leaseEnd)
        CheckKind.entries.forEachIndexed{index,kind->
            if(index!=0)tap("new-check")
            tap("select-kind")
            tap("select-kind-${kind.name}")
            if(index==0)chooseDate("new-inspection-date",10)
            ui.onNodeWithTag("start-inspection").performScrollTo()
            tap("start-inspection")
            waitFor("inspection-screen")
            assertEquals(0,runBlocking{dao.roomList(property.id).size})
            val created=runBlocking{dao.inspections().first().filter{it.propertyId==property.id&&it.kind==kind.name}}
            assertEquals(kind.name,created.single().kind)
            if(index==0)assertEquals(month.withDayOfMonth(10).toString(),created.single().observedDate)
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
        // Tapping the status itself must open the full editor, not just a menu.
        ui.onNodeWithTag("element-status-FLOOR",useUnmergedTree=true).performTouchInput{click(center)}
        waitFor("item-screen")
        waitFor("item-comment")
        tap("select-condition")
        tap("select-condition-GOOD")
        ui.onNodeWithTag("item-screen").performScrollToNode(hasTestTag("item-comment"))
        ui.onNodeWithTag("item-comment").performTextInput("Checked in UI")
        ui.onNodeWithTag("item-screen").performScrollToNode(hasTestTag("repair-due"))
        chooseDate("repair-due",20,false)
        ui.onNodeWithTag("item-screen").performScrollToNode(hasTestTag("save-item"))
        tap("save-item")
        ui.waitUntil(timeoutMillis=10000){
            runBlocking{
                val current=dao.inspections().first().single{it.propertyId==property.id&&it.kind==CheckKind.CUSTOM.name}
                dao.load(current.id)?.rooms?.flatMap{it.items}?.any{it.item.kind==ElementKind.FLOOR.name&&it.item.condition==Condition.GOOD.name&&it.item.comment=="Checked in UI"&&it.item.repairDue==month.withDayOfMonth(20).toString()}==true
            }
        }
        assertEquals(RoomKind.KITCHEN.name,runBlocking{dao.roomList(property.id).single().kind})
        tap("navigate-back")
        waitFor("room-screen")
        ui.onNodeWithTag("element-status-FLOOR",useUnmergedTree=true).assertTextEquals("Good")
        tap("element-FLOOR")
        waitFor("item-screen")
        ui.onNodeWithTag("select-condition").assertTextContains("Good")
        tap("navigate-back");waitFor("room-screen")
        tap("navigate-back");waitFor("inspection-screen")
        ui.onNodeWithTag("inspection-screen").performScrollToNode(hasTestTag("inspection-handover"))
        tap("inspection-handover");waitFor("handover-screen")
        ui.onNodeWithTag("handover-screen").performScrollToNode(hasTestTag("add-record-INVENTORY"))
        tap("add-record-INVENTORY");waitFor("record-editor")
        ui.onNodeWithTag("record-name").performTextInput("Sample chair")
        ui.onNodeWithTag("inventory-manufacturer").performScrollTo()
        ui.onNodeWithTag("inventory-manufacturer").performTextInput("Sample manufacturer")
        tap("save-record")
        ui.waitUntil(timeoutMillis=10000){runBlocking{dao.inspections().first().single{it.propertyId==property.id&&it.kind==CheckKind.CUSTOM.name}.let{dao.load(it.id)?.records?.any{r->r.label=="Sample chair"&&r.manufacturer=="Sample manufacturer"}==true}}}
        tap("navigate-back");waitFor("inspection-screen")
        val before=runBlocking{dao.inspections().first().single{it.propertyId==property.id&&it.kind==CheckKind.CUSTOM.name}}
        val after=runBlocking{
            val repo=Repository(RentDatabase.get(ctx))
            val id=repo.start(property.id,CheckKind.PERIODIC,null,month.withDayOfMonth(25).toString())
            val item=dao.load(id)!!.rooms.single().items.first{it.item.kind==ElementKind.FLOOR.name}.item
            repo.update(item.copy(condition=Condition.DAMAGED.name,comment="Independent observation"))
            dao.inspection(id)!!
        }
        assertNull(after.baselineId)
        tap("navigate-back") // history
        tap("navigate-back") // home
        waitFor("home-screen")
        ui.onNodeWithTag("home-screen").performScrollToNode(hasTestTag("home-compare"))
        tap("home-compare")
        waitFor("compare-picker")
        ui.onNodeWithTag("compare-before").performScrollTo()
        tap("compare-before")
        waitFor("compare-before-"+before.id)
        ui.onNodeWithTag("compare-before-"+before.id).performScrollTo()
        tap("compare-before-"+before.id)
        ui.onNodeWithTag("compare-after").performScrollTo()
        tap("compare-after")
        waitFor("compare-after-"+after.id)
        ui.onNodeWithTag("compare-after-"+after.id).performScrollTo()
        tap("compare-after-"+after.id)
        ui.onNodeWithTag("compare-show").performScrollTo()
        tap("compare-show")
        waitFor("compare-results")
        ui.onNodeWithTag("compare-results").performScrollToNode(hasTestTag("compare-row-FLOOR"))
        ui.onNodeWithTag("compare-row-FLOOR").assertIsDisplayed()
        ui.onNode(hasText("Newly recorded damage") and hasAnyAncestor(hasTestTag("compare-row-FLOOR"))).assertExists()
        ui.onNode(hasText("Independent observation") and hasAnyAncestor(hasTestTag("compare-row-FLOOR"))).assertExists()
        assertNull(runBlocking{dao.inspection(after.id)!!.baselineId})
        tap("navigate-back")
        ui.onNodeWithTag("compare-swap").performScrollTo()
        tap("compare-swap")
        ui.onNodeWithTag("compare-show").performScrollTo()
        tap("compare-show")
        waitFor("compare-results")
        ui.onNodeWithTag("compare-results").performScrollToNode(hasTestTag("compare-row-FLOOR"))
        ui.onNode(hasText("No damage recorded after") and hasAnyAncestor(hasTestTag("compare-row-FLOOR"))).assertExists()
        ui.onNodeWithTag("compare-results").performScrollToNode(hasTestTag("compare-pdf"))
        tap("compare-pdf")
        waitFor("pdf-screen")
        ui.onNodeWithTag("generate-pdf").performScrollTo()
        tap("generate-pdf")
        waitFor("pdf-preview-full")
        ui.onNodeWithTag("pdf-preview-full").performScrollTo()
        tap("pdf-preview-full")
        waitFor("pdf-full-preview")
        tap("pdf-zoom-in")
        ui.onNodeWithTag("pdf-zoom-reset").assertTextContains("150 %")
        tap("pdf-preview-close")
        tap("navigate-back");tap("navigate-back");tap("navigate-back")
        waitFor("home-screen")
        ui.onNodeWithTag("home-screen").performScrollToNode(hasTestTag("home-templates"))
        tap("home-templates");tap("template-new")
        waitFor("template-editor")
        ui.onNodeWithTag("template-name").performTextInput("UI template")
        ui.onNodeWithTag("template-editor").performScrollToNode(hasTestTag("template-room-add"))
        tap("template-room-add");tap("template-room-confirm")
        waitFor("template-room-editor")
        ui.onNodeWithTag("template-room-editor").performScrollToNode(hasTestTag("template-element-add"))
        tap("template-element-add")
        ui.onNodeWithTag("template-element-name").performTextInput("Window seal")
        tap("template-element-confirm")
        ui.onNodeWithTag("template-room-editor").performScrollToNode(hasTestTag("template-room-done"))
        tap("template-room-done")
        ui.onNodeWithTag("template-editor").performScrollToNode(hasTestTag("template-save"))
        tap("template-save")
        waitFor("templates-screen")
        val tpl=runBlocking{dao.inspectionTemplates().first().single{it.name=="UI template"}}
        assertTrue(TemplateCodec.decode(tpl.layout).single().elements.any{it.name=="Window seal"})
        tap("navigate-back");tap("new-check")
        ui.onNodeWithTag("select-template").performScrollTo()
        tap("select-template");tap("select-template-"+tpl.id)
        ui.onNodeWithTag("start-inspection").performScrollTo();tap("start-inspection")
        waitFor("inspection-screen")
        val templated=runBlocking{dao.inspections().first().single{it.layoutTemplateId==tpl.id}}
        assertTrue(runBlocking{dao.load(templated.id)!!.rooms.single().items.any{it.item.name=="Window seal"}})
        tap("navigate-back");tap("navigate-back")
        ui.onNodeWithTag("home-screen").performScrollToNode(hasTestTag("home-properties"))
        tap("home-properties")
        ui.waitUntil(timeoutMillis=10000){runCatching{ui.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()}.getOrDefault(false)}
        ui.onNodeWithText(name).performClick()
        tap("property-photos")
        waitFor("property-photo-gallery")
        ui.onNodeWithTag("property-photo-camera").assertIsEnabled()
        ui.onNodeWithTag("property-photo-import").assertIsEnabled()
        val documentStore=fi.vladi.rentpdf.documents.DocumentStore(ctx)
        val photoBytes=java.io.ByteArrayOutputStream()
        val bmp=android.graphics.Bitmap.createBitmap(32,32,android.graphics.Bitmap.Config.ARGB_8888)
        try{assertTrue(bmp.compress(android.graphics.Bitmap.CompressFormat.PNG,100,photoBytes))}finally{bmp.recycle()}
        val evidence=documentStore.importPropertyPhoto(photoBytes.toByteArray().inputStream(),"private-photo-fixture.png",property.id)
        try{
            runBlocking{dao.insertDocument(evidence)}
            ui.waitUntil(timeoutMillis=10000){runCatching{ui.onAllNodesWithContentDescription(ctx.getString(R.string.mark_zoom)).fetchSemanticsNodes().isNotEmpty()}.getOrDefault(false)}
            ui.onNodeWithText("SHA-256",substring=true).assertDoesNotExist()
            ui.onNodeWithText(evidence.sha256,substring=true).assertDoesNotExist()
            ui.onNodeWithText(evidence.name).assertDoesNotExist()
            ui.onNodeWithText(ctx.getString(R.string.capture_date),substring=true).assertDoesNotExist()
            ui.onNodeWithText(ctx.getString(R.string.added_date)+":",substring=true).assertDoesNotExist()
        }finally{runBlocking{dao.deleteDocument(evidence)};documentStore.discard(evidence)}
        tap("navigate-back")
        waitFor("property-photos")

    }
}
