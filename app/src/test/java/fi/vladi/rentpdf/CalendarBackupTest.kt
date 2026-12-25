package fi.vladi.rentpdf

import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.backup.*
import fi.vladi.rentpdf.documents.DocumentNames
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CalendarBackupTest{
    @Test fun agendaCombinesDerivedDatesAndUserEvents(){
        val p=Property(id="p",name="Apartment",leaseStart="25.12.2026",leaseEnd="2027-01-05")
        val i=Inspection(id="i",propertyId=p.id,kind="MOVE_IN",propertyName=p.name,address="",owner="",tenant="",observedDate="2026-12-25")
        val event=CalendarEvent(propertyId=p.id,kind="MAINTENANCE",title="Service",date="2026-12-25",done=true)
        val r=RepairDate("r",i.id,p.id,p.name,"2026-12-25","", "FLOOR")
        val k=CalendarRecordDate("k",i.id,p.id,p.name,"2026-12-25","Key","KEY")
        val all=agenda(listOf(p),listOf(i),listOf(r),listOf(k),listOf(event))
        assertEquals(6,all.size)
        assertEquals(5,all.count{it.date==LocalDate.of(2026,12,25)})
        assertTrue(all.any{it.manual?.done==true});assertTrue(all.any{it.inspectionId=="i"})
    }
    @Test fun archivePathAllowListAndSafeDocumentName(){
        assertFalse(BackupSchema.safePath("../data.json"));assertFalse(BackupSchema.safePath("photos/../x"))
        assertFalse(BackupSchema.safePath("reports/../../secret.pdf"));assertFalse(BackupSchema.safePath("datastore/settings.preferences_pb"))
        assertTrue(BackupSchema.safePath("documents/"+newId()+"/Lease.pdf"))
        assertTrue(BackupSchema.safePath("reports/"+newId()+"/property.id"))
        assertFalse(DocumentNames.safe("../contract/secret.pdf").contains("/"))
    }
    @Test fun encryptedChunksRejectDamageTruncationAndWrongPassword(){
        val plain=ByteArray(1024*1024+10){(it*31).toByte()}
        val out=ByteArrayOutputStream()
        BackupCipher.encrypt(plain.inputStream(),out,"test-password")
        val encrypted=out.toByteArray()
        val decoded=ByteArrayOutputStream()
        BackupCipher.decrypt(encrypted.inputStream(),decoded,"test-password")
        assertArrayEquals(plain,decoded.toByteArray())
        val damaged=encrypted.copyOf().apply{this[size-21]=(this[size-21].toInt() xor 1).toByte()}
        listOf(damaged,encrypted.copyOf(encrypted.size-1),encrypted+byteArrayOf(1)).forEach{
            assertTrue(runCatching{BackupCipher.decrypt(it.inputStream(),ByteArrayOutputStream(),"test-password")}.isFailure)
        }
        assertTrue(runCatching{BackupCipher.decrypt(encrypted.inputStream(),ByteArrayOutputStream(),"wrong-password")}.isFailure)
    }
}
