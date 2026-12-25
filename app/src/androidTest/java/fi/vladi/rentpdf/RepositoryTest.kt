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
