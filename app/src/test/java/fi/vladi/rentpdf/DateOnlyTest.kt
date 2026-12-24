package fi.vladi.rentpdf

import fi.vladi.rentpdf.data.DateOnly
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone

class DateOnlyTest{
    @Test fun calendarDatesDoNotShiftAcrossTimeZones(){
        val date=LocalDate.of(2028,2,29)
        val old=TimeZone.getDefault()
        try{
            for(zone in listOf("Pacific/Kiritimati","America/Los_Angeles","Europe/Helsinki")){
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                assertEquals("2028-02-29",DateOnly.fromPickerMillis(DateOnly.toPickerMillis(date)))
            }
        }finally{TimeZone.setDefault(old)}
    }
    @Test fun localizedDatesAndLegacyValuesArePreserved(){
        assertTrue(DateOnly.valid("2028-02-29"))
        assertFalse(DateOnly.valid("2027-02-29"))
        assertFalse(DateOnly.valid("29.2.2028"))
        assertEquals(LocalDate.of(2028,2,29),DateOnly.legacy("29.2.2028"))
        assertEquals("unknown",DateOnly.display("unknown",Locale.US))
        assertEquals("01/02/2028",DateOnly.display("01/02/2028",Locale.US))
        assertNotEquals(DateOnly.display("2028-02-29",Locale.US),DateOnly.display("2028-02-29",Locale.GERMANY))
    }
}
