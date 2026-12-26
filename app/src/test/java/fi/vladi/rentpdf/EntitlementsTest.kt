package fi.vladi.rentpdf

import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.pdf.PdfOptions
import fi.vladi.rentpdf.pdf.forEntitlement
import org.junit.Assert.*
import org.junit.Test

class EntitlementsTest {
    private val free=Entitlement(Plan.FREE)
    private val personal=Entitlement(Plan.PERSONAL,"a")
    private val premium=Entitlement(Plan.PREMIUM)
    private val ids=listOf("a","b")

    @Test fun freeHasOneActiveSlotWithExplicitArchive(){
        assertTrue(free.canCreateProperty(emptyList(),null))
        assertEquals(setOf("a"),free.activeIds(ids,null))
        assertEquals(setOf("b"),free.activeIds(ids,"b"))
        assertFalse(free.canCreateProperty(ids,"a"))
        assertFalse(free.canStart("b",ids,"a"))
        assertTrue(free.canStart("a",ids,"a"))
        assertEquals(emptySet<String>(),free.activeIds(ids,""))
        assertTrue(free.canCreateProperty(ids,""))
        assertFalse(free.canStart("a",ids,""))
    }
    @Test fun personalIsBoundToOnePropertyAndPremiumIsUnlimited(){
        assertEquals(setOf("a"),personal.activeIds(ids,"b"))
        assertFalse(personal.canCreateProperty(ids,""))
        assertTrue(personal.canStart("a",ids,""))
        assertFalse(personal.canStart("b",ids,"b"))
        assertTrue(personal.permits(Feature.BILINGUAL_PDF,"a"))
        assertFalse(personal.permits(Feature.BILINGUAL_PDF,"b"))
        assertTrue(personal.permits(Feature.EXTENDED_COMPARISON,"a"))
        assertFalse(personal.permits(Feature.TEMPLATES,"a"))
        assertFalse(personal.permits(Feature.DRIVE,"a"))
        assertFalse(personal.permits(Feature.BACKUPS,"a"))
        assertEquals(ids.toSet(),premium.activeIds(ids,""))
        assertTrue(premium.canCreateProperty(ids,""))
        assertTrue(Feature.entries.all{premium.permits(it,"b")})
    }
    @Test fun coreAndSigningAreAlwaysFreeAndNoAdvertisingOrPayments(){
        listOf(free,personal,premium).forEach { grant->
            listOf(Feature.CORE,Feature.BASIC_PDF,Feature.BASIC_COMPARISON,Feature.SIGNING).forEach{assertTrue(grant.permits(it,"outside"))}
            assertFalse(grant.adsEnabled)
        }
        assertFalse(free.permits(Feature.LEASE_BUILDER));assertFalse(personal.permits(Feature.LEASE_BUILDER));assertTrue(premium.permits(Feature.LEASE_BUILDER))
        assertFalse(BillingPlan.PAYMENTS_ENABLED)
        assertEquals(499,BillingPlan.PROPERTY_UNLOCK_EUR_CENTS)
        assertEquals(299,BillingPlan.MONTHLY_EUR_CENTS)
        assertEquals(2499,BillingPlan.YEARLY_EUR_CENTS)
        assertEquals(7,BillingPlan.TRIAL_DAYS)
        assertTrue(PrototypeEntitlements.current().premium) // testDebugUnitTest
    }
    @Test fun storedPdfPreferencesCannotBypassPlanButSigningKeepsComparison(){
        val options=PdfOptions(language="fi",second="ru",comparison=true)
        assertEquals(options.copy(second="",comparison=false),options.forEntitlement(free,"a"))
        assertEquals(options.copy(second=""),options.forEntitlement(free,"a",signed=true))
        assertEquals(options,options.forEntitlement(personal,"a"))
        assertEquals(options.copy(second="",comparison=false),options.forEntitlement(personal,"b"))
        assertEquals(options,options.forEntitlement(premium,"b"))
    }
}
