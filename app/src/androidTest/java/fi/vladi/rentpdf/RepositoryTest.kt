package fi.vladi.rentpdf
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentpdf.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    @Test fun roomEditsStayInDraftAndCopyOnlyLayout()=runBlocking{
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,RentDatabase::class.java).build()
        try{
            val repo=Repository(db);val property=Property(name="Apartment")
            repo.dao.saveProperty(property)
            val check=repo.start(property.id,CheckKind.MOVE_IN,null)
            val room=repo.addInspectionRoom(check,RoomKind.ENTRY,"Hall")
            repo.update(repo.dao.load(check)!!.rooms.single().items.first().item.copy(condition="DAMAGED",comment="Evidence"))
            repo.renameInspectionRoom(room,"Entrance")
            val copy=repo.copyInspectionRoom(room,"Second hall")
            val duplicated=repo.dao.load(check)!!.rooms.single{it.room.id==copy}
            assertEquals("Second hall",duplicated.room.name)
            assertTrue(duplicated.items.all{it.item.condition=="UNCHECKED"&&it.item.comment.isEmpty()&&it.photos.isEmpty()})
            repo.removeInspectionRoom(copy);assertEquals(1,repo.dao.load(check)!!.rooms.size)
            repo.finish(check)
            assertTrue(runCatching{repo.removeInspectionRoom(room)}.isFailure)
            assertTrue(runCatching{repo.renameInspectionRoom(room,"Wrong")}.isFailure)
            assertEquals("Hall",repo.dao.roomList(property.id).single().name)
            assertEquals("Entrance",repo.dao.load(check)!!.rooms.single().room.name)
        }finally{db.close()}
    }
    @Test fun baselineIsLockedAndMoveOutStartsUnchecked()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,RentDatabase::class.java).build()
        try {
            val repo=Repository(db)
            val p=Property(name="Apartment")
            repo.dao.saveProperty(p)
            repo.dao.saveRoom(RoomSpec(propertyId=p.id,kind=RoomKind.KITCHEN.name))
            val moveIn=repo.start(p.id,CheckKind.MOVE_IN,null)
            val original=repo.dao.load(moveIn)!!.rooms.first().items.first().item
            repo.update(original.copy(condition=Condition.GOOD.name,comment="Original"))
            repo.finish(moveIn)
            try { repo.update(original.copy(condition=Condition.BROKEN.name));fail("Completed inspection edited") } catch(_:IllegalStateException){}
            val out=repo.start(p.id,CheckKind.MOVE_OUT,moveIn)
            val after=repo.dao.load(out)!!.rooms.first().items.first().item
            assertEquals(original.logicalId,after.logicalId)
            assertNotEquals(original.id,after.id)
            assertEquals(Condition.UNCHECKED.name,after.condition)
            assertEquals("",after.comment)
            assertEquals("Original",repo.dao.load(moveIn)!!.rooms.first().items.first().item.comment)
        } finally { db.close() }
    }
    @Test fun everyInspectionKindStartsWithoutRoomsAndSupportsRoomOrRecordCompletion()=runBlocking{
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,RentDatabase::class.java).build()
        try{
            val repo=Repository(db)
            val p=Property(name="No preconfigured rooms")
            repo.dao.saveProperty(p)
            val ids=CheckKind.entries.associateWith{kind->
                repo.start(p.id,kind,null).also{id->
                    val draft=requireNotNull(repo.dao.load(id))
                    assertEquals(kind.name,draft.inspection.kind);assertTrue(draft.rooms.isEmpty())
                }
            }
            val keyId=ids.getValue(CheckKind.KEYS)
            repo.saveRecord(HandoverRecord(inspectionId=keyId,category=RecordKind.KEY.name,label="Door key",issued="2"))
            repo.finish(keyId)
            assertNotNull(repo.dao.inspection(keyId)!!.completedAt)
            val moveIn=ids.getValue(CheckKind.MOVE_IN)
            val roomId=repo.addInspectionRoom(moveIn,RoomKind.KITCHEN,"Kitchen")
            val room=repo.dao.load(moveIn)!!.rooms.single()
            assertEquals(roomId,room.room.id);assertTrue(room.items.isNotEmpty())
            assertEquals(room.room.sourceId,repo.dao.roomList(p.id).single().id)
            repo.finish(moveIn)
            assertTrue(runCatching{repo.addInspectionRoom(moveIn,RoomKind.OTHER,"New room")}.isFailure)
            val moveOut=repo.start(p.id,CheckKind.MOVE_OUT,moveIn)
            assertEquals(room.room.sourceId,repo.dao.load(moveOut)!!.rooms.single().room.sourceId)
        }finally{db.close()}
    }
    @Test fun databaseRetainsInspectionAfterReopen() = runBlocking {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val name="rentcheck-test-"+newId()+".db"
        var db=Room.databaseBuilder(ctx,RentDatabase::class.java,name).build()
        try {
            val p=Property(name="Persistent property")
            val repo=Repository(db)
            repo.dao.saveProperty(p)
            repo.dao.saveRoom(RoomSpec(propertyId=p.id,kind=RoomKind.BATH.name))
            val id=repo.start(p.id,CheckKind.MOVE_IN,null)
            val item=repo.dao.load(id)!!.rooms.first().items.first().item
            repo.update(item.copy(condition=Condition.DAMAGED.name,comment="Saved"))
            repo.finish(id)
            db.close()
            db=Room.databaseBuilder(ctx,RentDatabase::class.java,name).build()
            val detail=db.dao().load(id)!!
            assertNotNull(detail.inspection.completedAt)
            assertEquals("Persistent property",detail.inspection.propertyName)
            assertEquals("Saved",detail.rooms.first().items.first().item.comment)
            assertEquals(Condition.DAMAGED.name,detail.rooms.first().items.first().item.condition)
        } finally { db.close();ctx.deleteDatabase(name) }
    }
    @Test fun templateSnapshotsAreIndependentAndBaselineSurvivesDowngradeAndDeletion()=runBlocking{
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,RentDatabase::class.java).build()
        try{
            val repo=Repository(db);val premium=Entitlement(Plan.PREMIUM);val free=Entitlement(Plan.FREE)
            val p=Property(name="Apartment");repo.dao.saveProperty(p)
            repo.dao.saveRoom(RoomSpec(propertyId=p.id,kind=RoomKind.GARAGE.name))
            val element=TemplateElement(kind=ElementKind.OTHER.name,name="Door seal")
            val room=TemplateRoom(kind=RoomKind.KITCHEN.name,elements=listOf(element))
            val tpl=InspectionTemplate(name="Custom kitchen",layout=TemplateCodec.encode(listOf(room)))
            assertTrue(runCatching{repo.saveTemplate(tpl,free)}.isFailure)
            repo.saveTemplate(tpl,premium)
            assertTrue(runCatching{repo.start(p.id,CheckKind.MOVE_IN,null,entitlement=free,templateId=tpl.id)}.isFailure)
            val id=repo.start(p.id,CheckKind.MOVE_IN,null,entitlement=premium,templateId=tpl.id)
            val original=repo.dao.load(id)!!.rooms.single()
            assertEquals(room.id,original.room.sourceId);assertEquals(element.id,original.items.single().item.logicalId)
            assertEquals("Door seal",original.items.single().item.name)
            repo.update(original.items.single().item.copy(comment="Private observation",condition=Condition.GOOD.name))
            repo.finish(id)
            val from=TemplateCodec.fromInspection(repo.dao.load(id)!!)
            assertFalse(TemplateCodec.encode(from).contains("Private observation"))
            assertNotEquals(room.id,from.single().id)
            val changed=room.copy(name="Different room",elements=listOf(element.copy(name="New name"),TemplateElement(kind="FLOOR")))
            repo.saveTemplate(tpl.copy(layout=TemplateCodec.encode(listOf(changed))),premium)
            val next=repo.start(p.id,CheckKind.PERIODIC,null,entitlement=premium,templateId=tpl.id)
            assertEquals("New name",repo.dao.load(next)!!.rooms.single().items.first{it.item.logicalId==element.id}.item.name)
            assertEquals("Door seal",repo.dao.load(id)!!.rooms.single().items.single().item.name)
            repo.deleteTemplate(tpl.id)
            assertNull(repo.dao.inspectionTemplate(tpl.id))
            val out=repo.start(p.id,CheckKind.MOVE_OUT,id,entitlement=free)
            val result=repo.dao.load(out)!!
            assertEquals(tpl.id,result.inspection.layoutTemplateId)
            assertEquals(original.room.sourceId,result.rooms.single().room.sourceId)
            assertEquals(element.id,result.rooms.single().items.single().item.logicalId)
            assertEquals("UNCHECKED",result.rooms.single().items.single().item.condition)
            assertEquals("",result.rooms.single().items.single().item.comment)
            assertTrue(result.allPhotos().isEmpty())
            repo.addInspectionRoom(out,RoomKind.OTHER,"Added")
            assertEquals("GARAGE",repo.dao.roomList(p.id).single().kind)
            assertEquals("Private observation",repo.dao.load(id)!!.rooms.single().items.single().item.comment)
            assertTrue(runCatching{repo.saveTemplate(tpl.copy(layout=TemplateCodec.encode(listOf(room,room))),premium)}.isFailure)
        }finally{db.close()}
    }
    @Test fun freePropertyLimitPreservesExistingDraftsAndPersonalAccess()=runBlocking{
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,RentDatabase::class.java).build()
        try{
            val repo=Repository(db)
            val free=Entitlement(Plan.FREE)
            val first=Property(name="First")
            val second=Property(name="Second")
            repo.createProperty(first,free,null)
            assertTrue(runCatching{repo.createProperty(second,free,first.id)}.exceptionOrNull() is PropertyLimitException)
            val draft=repo.start(first.id,CheckKind.MOVE_IN,null,entitlement=free,selection=first.id)
            repo.addInspectionRoom(draft,RoomKind.KITCHEN,"Kitchen")
            // Archiving frees the active slot, not the existing data.
            repo.createProperty(second,free,"")
            assertEquals(2,repo.dao.propertyIds().size)
            assertTrue(runCatching{repo.start(first.id,CheckKind.PERIODIC,null,entitlement=free,selection=second.id)}.exceptionOrNull() is PropertyLimitException)
            val other=repo.start(second.id,CheckKind.MOVE_IN,null,entitlement=free,selection=second.id)
            assertNotNull(repo.dao.load(other))
            val old=repo.dao.load(draft)!!.rooms.first().items.first().item
            repo.update(old.copy(condition=Condition.GOOD.name,comment="Old draft remains editable"))
            repo.finish(draft)
            assertEquals("Old draft remains editable",repo.dao.load(draft)!!.rooms.first().items.first().item.comment)
            assertNotNull(repo.dao.load(draft)!!.inspection.completedAt)
            val personal=Entitlement(Plan.PERSONAL,first.id)
            assertTrue(runCatching{repo.start(second.id,CheckKind.PERIODIC,null,entitlement=personal)}.exceptionOrNull() is PropertyLimitException)
            assertNotNull(repo.dao.load(repo.start(first.id,CheckKind.PERIODIC,null,entitlement=personal)))
        }finally{db.close()}
    }
}
