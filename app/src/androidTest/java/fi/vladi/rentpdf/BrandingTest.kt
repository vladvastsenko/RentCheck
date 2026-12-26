package fi.vladi.rentpdf

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import fi.vladi.rentpdf.ui.rentPdfColors
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrandingTest {
    @Test fun uploadedAssetsAreAvailableOfflineAndPromoIsNotBundled() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        fun dimensions(id:Int)=BitmapFactory.Options().apply{
            inJustDecodeBounds=true
            BitmapFactory.decodeResource(ctx.resources,id,this)
        }
        val icon=dimensions(R.drawable.rentpdf_icon)
        assertTrue(icon.outWidth>0)
        assertEquals(icon.outWidth,icon.outHeight)
        val welcome=dimensions(R.drawable.rentpdf_welcome)
        assertTrue(welcome.outHeight>welcome.outWidth)
        assertNotNull(ctx.packageManager.getApplicationIcon(ctx.packageName))
        assertEquals(0,ctx.resources.getIdentifier("rentpdf_promo","drawable",ctx.packageName))
    }
    @Test fun rubyThemesKeepTextReadable() {
        fun ratio(a:Color,b:Color):Float{
            val x=a.luminance();val y=b.luminance()
            return (maxOf(x,y)+.05f)/(minOf(x,y)+.05f)
        }
        assertEquals(Color(0xFFB51F40),rentPdfColors(false).primary)
        assertEquals(Color(0xFF721D35),rentPdfColors(false).secondary)
        assertEquals(Color(0xFFEF5261),rentPdfColors(false).tertiary)
        assertEquals(Color(0xFFFFF1E9),rentPdfColors(false).background)
        listOf(false,true).forEach{dark->
            val c=rentPdfColors(dark)
            listOf(c.primary to c.onPrimary,c.background to c.onBackground,
                c.surface to c.onSurface,c.surfaceVariant to c.onSurfaceVariant,
                c.primaryContainer to c.onPrimaryContainer,c.tertiary to c.onTertiary).forEach{(bg,fg)->
                assertTrue("Insufficient contrast: $bg / $fg",ratio(bg,fg)>=4.5f)
            }
        }
    }
}
