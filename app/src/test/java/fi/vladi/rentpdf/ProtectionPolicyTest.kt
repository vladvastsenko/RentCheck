package fi.vladi.rentpdf

import fi.vladi.rentpdf.security.shouldAutoLock
import org.junit.Assert.*
import org.junit.Test

class ProtectionPolicyTest{
    @Test fun onlyEnabledProtectionLocksOnScreenOffOrBackgroundTimeout(){
        assertFalse(shouldAutoLock(false,true,120000))
        assertFalse(shouldAutoLock(true,false,0))
        assertFalse(shouldAutoLock(true,false,59999))
        assertTrue(shouldAutoLock(true,false,60000))
        assertTrue(shouldAutoLock(true,true,0))
    }
}
