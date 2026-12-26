package fi.vladi.rentpdf

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.exchange.*
import fi.vladi.rentpdf.media.PhotoStore
import fi.vladi.rentpdf.pdf.PdfOptions
import fi.vladi.rentpdf.ui.Labels
import fi.vladi.rentpdf.ui.exchangeName
import fi.vladi.rentpdf.ui.localizedContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/** A separate binding represents a separate platform installation, not merely a different role. */
internal fun testDevice(id:String):SigningDevice{
    var participant:String?=null
    return SigningDevice(Canonical.hash(id.toByteArray()),{participant},{participant=it})
}

@RunWith(AndroidJUnit4::class)
class DeviceSigningTest{
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val ctx=instrumentation.targetContext
    private val ink=listOf(listOf(Point(.1f,.2f),Point(.8f,.8f)))
    private fun stage()=File(ctx.cacheDir,"device-test-"+newId()).apply{mkdirs()}
    private fun fixture(name:String)=instrumentation.context.assets.open(name).use{Container.extract(it,stage())}
    private fun clone(s:PortableSession):PortableSession{
        val out=ByteArrayOutputStream()
        Container.write(s,out)
        return Container.extract(out.toByteArray().inputStream(),stage())
    }
    @Test fun crossPlatformFixturesInvitationAndParallelMerge(){
        val first=fixture("v3-owner-signed.rentpdf")
        val second=fixture("v3-tenant-signed.rentpdf")
        val invitation=fixture("v3-tenant-invitation.rentpdf")
        val conflict=fixture("v3-same-device-conflict.rentpdf")
        try{
            val ids=first.parties.map{it.id("id")}
            val device=testDevice("new-device")
            invitation.useDevice(device)
            assertFalse(invitation.canDecide(ids[0]));assertTrue(invitation.canDecide(ids[1]))
            assertFalse(invitation.canDecide(ids[2]))
            val expected=instrumentation.context.assets.open("v3-canonical-payload.sha256").bufferedReader().use{it.readText().trim()}
            assertEquals(expected,first.hash)
            assertEquals(first.hash,second.hash)
            assertThrows(ExchangeConflict::class.java){first.merge(conflict)}
            assertEquals(1,first.signed.size)
            first.merge(second);first.merge(second)
            assertEquals(2,first.signed.size)
            first.useDevice(device);first.sign(ids[2],ink,true)
            assertTrue(first.allSigned)
            clone(first).useClose{assertTrue(it.allSigned)}
            fixture("v3-lease-signed.rentpdf").useClose{lease->
                assertTrue(lease.allSigned)
                assertEquals("750.00",lease.lease!!.rent)
                assertEquals("Synthetic terms\nNo legal interpretation.",lease.lease!!.terms)
                val leaseHash=instrumentation.context.assets.open("v3-lease-canonical-payload.sha256").bufferedReader().use{it.readText().trim()}
                assertEquals(leaseHash,lease.hash)
            }
        }finally{listOf(first,second,invitation,conflict).forEach{it.close()}}
    }
    @Test fun actualAndroidBindingSurvivesReopeningImportsAndRevision(){
        val store=ExchangeStore(ctx)
        val property=Property(name="Device test",address="Example street 5",owner="Owner",tenant="Tenant")
        val inspection=Inspection(propertyId=property.id,kind="MOVE_IN",propertyName=property.name,address=property.address,owner=property.owner,tenant=property.tenant)
        val slot=store.create(InspectionDetails(inspection,emptyList(),emptyList(),emptyList()),null,PhotoStore(ctx))
        var revisionSlot:String?=null
        var outgoing:File?=null
        try{
            store.open(slot).useClose{s->
                s.prepare();val owner=s.parties.first().id("id");val tenant=s.parties.last().id("id")
                val l=Labels(localizedContext(ctx,"ru"))
                assertTrue(l.exchangeName(s,tenant).contains("Арендатор",ignoreCase=true))
                store.save(slot,s)
                val invite=store.shareCopy(slot,l.exchangeName(s,tenant),tenant)
                outgoing=invite.parentFile
                val imported=invite.inputStream().use{Container.extract(it,stage())}
                try{assertEquals(tenant,imported.recipient)}finally{imported.close()}
                s.sign(owner,ink,true);store.save(slot,s)
                assertTrue(l.exchangeName(s).contains("Арендодатель",ignoreCase=true))
                assertFalse(s.canDecide(tenant))
            }
            ExchangeStore(ctx).open(slot).useClose{s->
                val owner=s.parties.first().id("id");val tenant=s.parties.last().id("id")
                assertEquals(owner,s.localParticipantId)
                assertFalse(s.canDecide(tenant))
                val outcome=outgoing!!.listFiles()!!.single().inputStream().use{store.import(it)}
                assertEquals(ImportResult.Accepted(slot),outcome)
            }
            val fresh=store.newRevision(slot);revisionSlot=fresh
            store.open(fresh).useClose{s->
                assertTrue(s.signed.isEmpty());s.prepare()
                assertTrue(s.canDecide(s.parties.first().id("id")))
                assertFalse(s.canDecide(s.parties.last().id("id")))
            }
        }finally{store.saved(slot).delete();revisionSlot?.let{store.saved(it).delete()};outgoing?.deleteRecursively()}
    }
    @Test fun leasePremiumCreationFreeSigningAndFinalPdf()=runBlocking{
        val store=ExchangeStore(ctx)
        val p=Property(name="Lease test",address="Example 12",owner="Ada",tenant="Bo")
        val premium=Entitlement(Plan.PREMIUM);val free=Entitlement(Plan.FREE)
        val terms=LeaseTerms(start="2027-01-01",end="2027-12-31",rent="750",currency="EUR",deposit="1500",payment="Monthly transfer",utilities="Water included",termination="As agreed",terms="Agreed user-authored text")
        assertThrows(IllegalStateException::class.java){store.createLease(p,terms,free,PhotoStore(ctx))}
        assertFalse(terms.copy(end="2026-01-01").valid())
        val slot=store.createLease(p,terms,premium,PhotoStore(ctx))
        try{
            store.open(slot).useClose{s->
                assertEquals(terms,s.lease);assertTrue(s.canPrepare)
                assertTrue(store.list().single{it.slot==slot}.isLease)
                assertThrows(IllegalStateException::class.java){s.putLease(terms.copy(rent="800"),free)}
                s.putLease(terms.copy(rent="800"),premium);s.prepare()
                assertThrows(IllegalStateException::class.java){s.putLease(terms,premium)}
                s.sign(s.parties.first().id("id"),ink,true);store.save(slot,s)
                val remote=clone(s).useDevice(testDevice("ios-simulation"))
                try{
                    assertTrue(free.permits(Feature.SIGNING))
                    remote.sign(remote.parties.last().id("id"),ink,true)
                    s.merge(remote);store.save(slot,s);assertTrue(s.allSigned)
                }finally{remote.close()}
            }
            val reopened=store.open(slot)
            try{
                assertEquals("800",reopened.lease!!.rent)
                val pdf=finalPdf(ctx,reopened,PdfOptions("ru","en"))
                try{PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use{assertTrue(it.pageCount>=2)}}
                finally{pdf.parentFile?.deleteRecursively()}
            }finally{reopened.close()}
        }finally{store.saved(slot).delete()}
    }
    @Test fun legacyPartialRequiresNewRevisionAndKeepsSignatures(){
        val legacy=fixture("v1-signed-a.rentpdf")
        try{
            legacy.useDevice(testDevice("legacy"))
            assertFalse(legacy.canDecide(legacy.parties[1].id("id")))
            assertEquals(1,legacy.signed.size)
            clone(legacy).useClose{s->
                s.revise();assertTrue(s.signed.isEmpty());assertTrue(s.devicePolicy);s.prepare()
                assertEquals(1,legacy.signed.size)
            }
        }finally{legacy.close()}
    }
    private inline fun <T> PortableSession.useClose(block:(PortableSession)->T):T=try{block(this)}finally{close()}
}
