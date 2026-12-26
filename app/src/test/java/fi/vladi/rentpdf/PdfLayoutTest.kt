package fi.vladi.rentpdf

import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.pdf.*
import fi.vladi.rentpdf.ui.previewSize
import org.junit.Assert.*
import org.junit.Test

class PdfLayoutTest {
    @Test fun photoCaptionsDoNotExposeTechnicalMetadata(){
        val photo=Photo(itemId="floor",original="original.jpg",preview="preview.jpg",createdAt=123456789,sha256="a".repeat(64),capturedAt="2026-01-01 09:00")
        assertEquals("",photoPresentationDetail(photo,"Annotated photo"))
        assertEquals("Photos 1",numberedPhotoReference(1,"Photos",photoPresentationDetail(photo,"Annotated photo")))
        val marked=photo.copy(annotation="annotation.png",annotationSha256="b".repeat(64))
        assertEquals("Photos 2 · Annotated photo",numberedPhotoReference(2,"Photos",photoPresentationDetail(marked,"Annotated photo")))
        assertEquals(photoPresentationDetail(marked,"Annotated photo"),photoPresentationDetail(marked.copy(createdAt=0,capturedAt=null,sha256="c".repeat(64)),"Annotated photo"))
    }
    @Test fun gridCapacitiesAndComparisonPairs(){
        for(n in listOf(2,4,6,9,12)){
            assertEquals(n,PhotoGrid.forCount(n).capacity)
            val pair=PhotoGrid.forCount(n,true)
            assertEquals(2,pair.columns);assertEquals(n/2*2,pair.capacity)
        }
    }
    @Test fun extractsNeverReuseUnrelatedRecords(){
        val i=Inspection(propertyId="p",kind="MOVE_IN",propertyName="Apartment",address="",owner="",tenant="")
        val r=InspectionRoom(inspectionId=i.id,sourceId="kitchen",kind="KITCHEN")
        val items=listOf("GOOD","DAMAGED","UNCHECKED").map{state->ItemPhotos(Item(roomId=r.id,logicalId=newId(),kind="FLOOR",condition=state,needsRepair=state=="UNCHECKED"),emptyList())}
        val records=RecordKind.entries.map{HandoverRecord(inspectionId=i.id,category=it.name,label=it.name)}
        val details=InspectionDetails(i,listOf(RoomItems(r,items)),records,emptyList())
        assertEquals(2,reportRooms(details,ReportKind.DAMAGE).single().items.size)
        assertTrue(reportRooms(details,ReportKind.KEYS).isEmpty())
        assertEquals(RecordKind.KEY.name,reportRecords(details,ReportKind.KEYS).single().category)
        assertEquals(RecordKind.INVENTORY.name,reportRecords(details,ReportKind.INVENTORY).single().category)
        assertEquals(3,reportRecords(details,ReportKind.FULL).size)
    }
    @Test fun profileLimitsAndPreviewBounds(){
        val profile=PdfProfile(header="   test\nheader ",footer="x".repeat(900),logo="../bad.png",paper="bad",photosPerPage=99).sanitized()
        assertEquals("test header",profile.header);assertEquals(180,profile.footer.length)
        assertEquals("",profile.logo);assertEquals("A4",profile.paper);assertEquals(4,profile.photosPerPage)
        val large=previewSize(50000,50000)
        assertTrue(large.width.toLong()*large.height<=5_000_000L)
        assertTrue(maxOf(large.width,large.height)<=2400)
        val a4=previewSize(595,842)
        assertTrue(a4.width>595);assertTrue(a4.height>842)
    }
}
