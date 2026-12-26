package fi.vladi.rentpdf.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.AtomicFile
import androidx.exifinterface.media.ExifInterface
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.googlecode.tesseract.android.TessBaseAPI
import fi.vladi.rentpdf.exchange.Canonical
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** MyNest's local ZXing approach: try both orientations and inverted codes. */
internal fun decodeInventoryBarcode(pixels:IntArray,width:Int,height:Int):String {
    require(width>0&&height>0&&pixels.size==width*height)
    val hints=mapOf(DecodeHintType.TRY_HARDER to true,DecodeHintType.ALSO_INVERTED to true)
    fun read(rgb:IntArray,w:Int,h:Int):String=MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w,h,rgb))),hints).text.also{require(it.isNotBlank()&&it.length<=4096)}
    try{return read(pixels,width,height)}catch(_:ReaderException){}
    val rotated=IntArray(pixels.size)
    for(y in 0 until height)for(x in 0 until width)rotated[x*height+(height-1-y)]=pixels[y*width+x]
    return read(rotated,height,width)
}
data class PlateHints(val model:String="",val serial:String="")
fun plateHints(text:String,modelLabel:String,serialLabel:String):PlateHints{
    fun find(labels:List<String>):String{
        val pattern=Regex("^\\s*(?:"+labels.filter{it.isNotBlank()}.distinct().joinToString("|"){Regex.escape(it)}+")\\s*[:=]\\s*([\\p{L}\\p{N}][\\p{L}\\p{N} ./_+\\-]{0,79})\\s*$",RegexOption.IGNORE_CASE)
        return text.lineSequence().mapNotNull{pattern.matchEntire(it)?.groupValues?.get(1)?.trim()}.distinct().toList().singleOrNull().orEmpty()
    }
    return PlateHints(find(listOf(modelLabel,"Model","Model No.","Type")),find(listOf(serialLabel,"Serial number","Serial No.","S/N","SN")))
}
val inventoryOcrLanguages=linkedMapOf("en" to "eng","fi" to "fin","ru" to "rus","de" to "deu","fr" to "fra")
class InventoryScanner(private val context:Context){
    companion object{private val ocrLock=Mutex()}
    /** Read a bounded local image; never send a photograph or scanned code to a service. */
    suspend fun scan(uri:Uri,ocrLanguage:String?):String=withContext(Dispatchers.IO){
        val tmp=File.createTempFile("inventory-scan-",".img",context.cacheDir)
        try{
            requireNotNull(context.contentResolver.openInputStream(uri)).use{input->
                tmp.outputStream().use{output->
                    val buf=ByteArray(65536);var total=0L
                    while(true){val n=input.read(buf);if(n<0)break;if(n==0)continue;total+=n;require(total<=100L*1024*1024);output.write(buf,0,n)}
                }
            }
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(tmp.path,bounds);require(bounds.outWidth>0&&bounds.outHeight>0)
            var sample=1
            while(maxOf(bounds.outWidth,bounds.outHeight)/sample>2400)sample*=2
            val bmp=requireNotNull(BitmapFactory.decodeFile(tmp.path,BitmapFactory.Options().apply{inSampleSize=sample}))
            try{
                val exif=runCatching{ExifInterface(tmp.path)}.getOrNull()
                val matrix=Matrix().apply{if(exif?.isFlipped==true)postScale(-1f,1f);postRotate((exif?.rotationDegrees?:0).toFloat())}
                val image=Bitmap.createBitmap(bmp,0,0,bmp.width,bmp.height,matrix,true)
                try{if(ocrLanguage==null){
                    val pixels=IntArray(image.width*image.height)
                    image.getPixels(pixels,0,image.width,0,0,image.width,image.height)
                    decodeInventoryBarcode(pixels,image.width,image.height)
                }else recognize(image,ocrLanguage)}finally{if(image!==bmp)image.recycle()}
            }finally{bmp.recycle()}
        }finally{tmp.delete()}
    }
    private suspend fun recognize(image:Bitmap,language:String):String=ocrLock.withLock{
        val model=requireNotNull(inventoryOcrLanguages[language])
        val base=File(context.noBackupFilesDir,"inventory-ocr-65727574")
        val dir=File(base,"tessdata").apply{check(isDirectory||mkdirs())}
        val file=File(dir,"$model.traineddata")
        val hash=JSONObject(context.assets.open("ocr-models.json").bufferedReader().use{it.readText()}).getJSONObject("sha256").getString(model)
        if(!file.isFile||Canonical.hash(file)!=hash){
            val bytes=context.assets.open("tessdata/$model.traineddata").use{it.readBytes()}
            require(bytes.size in 10001..20*1024*1024&&Canonical.hash(bytes)==hash)
            val atomic=AtomicFile(file);val out=atomic.startWrite()
            try{out.write(bytes);atomic.finishWrite(out)}
            catch(t:Throwable){atomic.failWrite(out);throw t}
        }
        val api=TessBaseAPI()
        try{
            check(api.init(base.absolutePath,model,TessBaseAPI.OEM_LSTM_ONLY))
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            api.setImage(image);api.getUTF8Text().orEmpty().trim().take(10000).also{require(it.isNotBlank())}
        }finally{api.recycle()}
    }
}
