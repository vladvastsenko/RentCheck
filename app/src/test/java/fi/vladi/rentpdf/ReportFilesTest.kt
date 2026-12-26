package fi.vladi.rentpdf

import fi.vladi.rentpdf.data.DateOnly
import fi.vladi.rentpdf.data.Inspection
import fi.vladi.rentpdf.pdf.ReportFiles
import fi.vladi.rentpdf.exchange.Canonical
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReportFilesTest {
    @get:Rule val temp = TemporaryFolder()
    private val inspection = Inspection(propertyId="property",kind="MOVE_IN",
        propertyName="Apartment",address="Mannerheimintie 10 A 2",owner="",tenant="",
        observedDate="2026-12-25",createdAt=0L)

    @Test fun namesUseAddressAndInspectionDate(){
        assertEquals("RentPDF_Mannerheimintie 10 A 2_2026-12-25.pdf",ReportFiles.name(inspection))
        assertEquals("RentPDF_Квартира_2026-12-25.pdf",ReportFiles.name(inspection.copy(address="",propertyName="Квартира")))
        assertEquals("RentPDF_Mannerheimintie 10 A 2_2026-12-25.pdf",ReportFiles.name(inspection.copy(observedDate="25.12.2026")))
        assertTrue(ReportFiles.name(inspection.copy(observedDate="")).endsWith("_"+DateOnly.fromTimestamp(0)+".pdf"))
        val unsafe=ReportFiles.name(inspection.copy(address="../Helsinki/10:A?"))
        assertFalse(unsafe.contains("/"));assertFalse(unsafe.contains(":"));assertFalse(unsafe.contains("?"))
        assertTrue(ReportFiles.name(inspection.copy(address="界".repeat(200))).toByteArray(Charsets.UTF_8).size<=255)
    }

    @Test fun duplicateNamesNeverOverwriteAndOldReportsRemainVisible(){
        val root=temp.newFolder("reports")
        val old=File(root,"old-name.pdf").apply{writeText("old")}
        val first=ReportFiles.allocate(root,inspection).apply{writeText("first")}
        val second=ReportFiles.allocate(root,inspection).apply{writeText("second")}
        assertEquals(first.name,second.name);assertNotEquals(first,second)
        assertEquals("first",first.readText());assertEquals("second",second.readText())
        assertEquals(setOf(old,first,second),ReportFiles.list(root).toSet())
    }

    @Test fun importedReportKeepsReadableNameWithoutDuplicating(){
        val root=temp.newFolder("received")
        val asset=File(temp.newFolder("container"),Canonical.hash("signed pdf".toByteArray())+".pdf").apply{writeText("signed pdf")}
        val first=ReportFiles.copyReceived(root,inspection,asset)
        val second=ReportFiles.copyReceived(root,inspection,asset)
        assertEquals(ReportFiles.name(inspection),first.name);assertEquals(first,second)
        assertEquals("signed pdf",first.readText())
        assertEquals(listOf(first),ReportFiles.list(root))
        first.writeText("forged pdf") // Same size, different bytes.
        assertEquals(first,ReportFiles.copyReceived(root,inspection,asset))
        assertEquals("signed pdf",first.readText())
        asset.writeText("forged pdf")
        assertThrows(IllegalArgumentException::class.java){ReportFiles.copyReceived(root,inspection,asset)}
        assertEquals("signed pdf",first.readText())
    }
}
