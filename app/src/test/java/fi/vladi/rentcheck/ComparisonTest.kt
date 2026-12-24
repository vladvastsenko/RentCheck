package fi.vladi.rentcheck
import fi.vladi.rentcheck.data.*
import org.junit.Assert.*
import org.junit.Test

class ComparisonTest {
    @Test fun unknownNeverImpliesDamageOrRepair(){
        assertEquals(Change.NOT_COMPARABLE,classify("UNCHECKED","DAMAGED"))
        assertEquals(Change.NOT_COMPARABLE,classify("DAMAGED","NA"))
        assertEquals(Change.NOT_COMPARABLE,classify("BROKEN","UNCHECKED"))
    }
    @Test fun recordsDamageTransitions(){
        assertEquals(Change.NEW_DAMAGE,classify("GOOD","DAMAGED"))
        assertEquals(Change.EXISTING_DAMAGE,classify("DAMAGED","BROKEN"))
        assertEquals(Change.RESOLVED,classify("DAMAGED","GOOD"))
        assertEquals(Change.CHANGED,classify("GOOD","WORN"))
        assertEquals(Change.ADDED,classify(null,"GOOD"))
        assertEquals(Change.REMOVED,classify("GOOD",null))
    }
    @Test fun roomTemplatesAreSpecific(){
        assertTrue(ElementKind.PLUMBING in template(RoomKind.BATH))
        assertTrue(ElementKind.APPLIANCES in template(RoomKind.KITCHEN))
        assertFalse(ElementKind.PLUMBING in template(RoomKind.BEDROOM))
        RoomKind.entries.forEach { assertEquals(template(it).distinct(),template(it)) }
    }
}
