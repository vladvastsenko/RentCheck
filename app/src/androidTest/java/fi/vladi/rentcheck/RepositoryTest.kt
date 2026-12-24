package fi.vladi.rentcheck
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentcheck.data.*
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
}
