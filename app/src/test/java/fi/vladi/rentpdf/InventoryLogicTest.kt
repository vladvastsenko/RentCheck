package fi.vladi.rentpdf

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.media.decodeInventoryBarcode
import fi.vladi.rentpdf.media.plateHints
import org.junit.Assert.*
import org.junit.Test

class InventoryLogicTest{
    @Test fun localBarcodeAndQr(){
        for((format,content) in listOf(BarcodeFormat.QR_CODE to "asset:RX-100",BarcodeFormat.CODE_128 to "SERIAL-123")){
            val m=MultiFormatWriter().encode(content,format,480,if(format==BarcodeFormat.QR_CODE)480 else 200)
            val pixels=IntArray(m.width*m.height){i->if(m[i%m.width,i/m.width])0xff000000.toInt() else 0xffffffff.toInt()}
            assertEquals(content,decodeInventoryBarcode(pixels,m.width,m.height))
            val rotated=IntArray(pixels.size)
            for(y in 0 until m.height)for(x in 0 until m.width)rotated[x*m.height+m.height-1-y]=pixels[y*m.width+x]
            assertEquals(content,decodeInventoryBarcode(rotated,m.height,m.width))
        }
    }
    @Test fun safeInventoryDataAndMatching(){
        val record=HandoverRecord(inspectionId="a",category="INVENTORY",label="Fridge",manufacturer="Example",model="RX",serialNumber="AB-123",estimatedValue="49,50",valueCurrency="EUR",condition="GOOD",quantity="1")
        assertTrue(record.validInventory());assertFalse(record.copy(estimatedValue="-1").validInventory())
        assertFalse(record.copy(valueCurrency="").validInventory());assertFalse(record.copy(category="KEY").validInventory())
        val after=record.copy(id=newId(),logicalId=newId(),inspectionId="b",label="Refrigerator",condition="DAMAGED")
        assertEquals(1,compareRecords(listOf(record),listOf(after)).size)
        assertEquals(Change.NEW_DAMAGE,recordChange(record,after))
        assertEquals(Change.CHANGED,recordChange(record,record.copy(quantity="2")))
        val hints=plateHints("MODEL: RX-100\nS/N: A123","Model","Serial number")
        assertEquals("RX-100",hints.model);assertEquals("A123",hints.serial)
        assertEquals("",plateHints("Model: A\nModel: B","Model","Serial").model)
    }
}
