package fi.vladi.rentpdf

import fi.vladi.rentpdf.data.*
import org.junit.Assert.*
import org.junit.Test

class ComparisonSelectionTest {
    private fun inspection(id:String,property:String="property",kind:CheckKind=CheckKind.PERIODIC,date:String="2026-01-01",baseline:String?=null)=
        Inspection(id=id,propertyId=property,kind=kind.name,baselineId=baseline,propertyName="Apartment",address="",owner="",tenant="",observedDate=date)

    @Test fun distinctIndependentDraftsCanBeSelected(){
        val moveIn=inspection("in",kind=CheckKind.MOVE_IN,date="2025-01-01")
        val moveOut=inspection("out",kind=CheckKind.MOVE_OUT,date="2026-01-01")
        val unrelated=inspection("unrelated",property="other",date="2026-02-01")
        val choices=comparisonChoices(listOf(moveIn,moveOut,unrelated),"property")
        assertEquals(listOf(moveOut,moveIn),choices)
        assertEquals(moveOut,defaultComparisonAfter(choices))
        assertEquals(moveIn,defaultComparisonBefore(choices,moveOut))
        assertNull(defaultComparisonBefore(listOf(moveOut),moveOut))
        assertNull(moveIn.completedAt)
    }

    @Test fun preferredLinkedBaselineIsPreserved(){
        val old=inspection("old",kind=CheckKind.MOVE_IN,date="2025-01-01")
        val later=inspection("later",kind=CheckKind.MOVE_IN,date="2025-12-01")
        val after=inspection("after",kind=CheckKind.MOVE_OUT,date="2026-01-01",baseline=old.id)
        val choices=comparisonChoices(listOf(old,later,after),"property")
        assertEquals(old,defaultComparisonBefore(choices,after))
    }

    private fun room(check:Inspection,source:String,name:String,status:String,kind:String="KITCHEN"):RoomItems{
        val r=InspectionRoom(inspectionId=check.id,sourceId=source,kind=kind,name=name)
        return RoomItems(r,listOf(ItemPhotos(Item(roomId=r.id,logicalId=newId(),kind="FLOOR",condition=status),emptyList())))
    }
    private fun details(i:Inspection,rooms:List<RoomItems>)=InspectionDetails(i,rooms,emptyList(),emptyList())

    @Test fun independentlyCreatedUniqueRoomAndElementCanMatch(){
        val a=inspection("a");val b=inspection("b")
        val before=details(a,listOf(room(a,"old","Kitchen","GOOD")))
        val after=details(b,listOf(room(b,"new"," kitchen ","DAMAGED")))
        assertEquals(Change.NEW_DAMAGE,compare(before,after).single().change)
        assertEquals(Change.RESOLVED,compare(after,before).single().change)
        assertEquals("GOOD",before.rooms.single().items.single().item.condition)
    }

    @Test fun ambiguousRoomsAreNotGuessed(){
        val a=inspection("a");val b=inspection("b")
        val before=details(a,listOf(room(a,"1","","GOOD","BEDROOM"),room(a,"2","","GOOD","BEDROOM")))
        val after=details(b,listOf(room(b,"3","","DAMAGED","BEDROOM")))
        val rows=compare(before,after)
        assertEquals(2,rows.count{it.change==Change.REMOVED})
        assertEquals(1,rows.count{it.change==Change.ADDED})
        assertFalse(rows.any{it.change==Change.NEW_DAMAGE})
    }

    @Test fun independentMeterNumbersMatchOnlyWhenUnambiguous(){
        val a=HandoverRecord(inspectionId="a",category="METER",label="Electricity",identifier="123",reading="100",unit="kWh")
        val b=HandoverRecord(inspectionId="b",category="METER",label="Electricity",identifier="123",reading="125",unit="kWh")
        val paired=compareRecords(listOf(a),listOf(b)).single()
        assertEquals("25",meterDifference(paired.before,paired.after))
        assertEquals(3,compareRecords(listOf(a,a.copy(id=newId(),logicalId=newId())),listOf(b)).size)
        assertEquals(2,compareRecords(listOf(a.copy(identifier="")),listOf(b.copy(identifier=""))).size)
    }
}
