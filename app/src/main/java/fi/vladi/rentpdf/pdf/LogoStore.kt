package fi.vladi.rentpdf.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import fi.vladi.rentpdf.data.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/** Private normalized PNG assets; these are presentation preferences, not evidence. */
class LogoStore(private val context:Context) {
    private val dir get()=File(context.filesDir,"pdf-profile").apply{check(isDirectory||mkdirs())}
    fun file(name:String):File{
        require(name.matches(Regex("[0-9a-f-]{36}\\.png")))
        return File(dir,name)
    }
    suspend fun import(uri:Uri):String=withContext(Dispatchers.IO){
        requireNotNull(context.contentResolver.openInputStream(uri)).use{importStream(it)}
    }
    fun importStream(input:InputStream):String{
        val tmp=File.createTempFile("logo-",".src",context.cacheDir)
        val name=newId()+".png";val target=file(name)
        try{
            tmp.outputStream().use{out->
                var total=0L;val buffer=ByteArray(65536)
                while(true){val n=input.read(buffer);if(n<0)break;if(n==0)continue;total+=n;require(total<=16L*1024*1024);out.write(buffer,0,n)}
            }
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(tmp.path,bounds)
            require(bounds.outWidth>0&&bounds.outHeight>0)
            var sample=1
            while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1200)sample*=2
            val bitmap=requireNotNull(BitmapFactory.decodeFile(tmp.path,BitmapFactory.Options().apply{inSampleSize=sample}))
            try{
                val exif=runCatching{ExifInterface(tmp.path)}.getOrNull()
                val matrix=Matrix().apply{if(exif?.isFlipped==true)postScale(-1f,1f);postRotate((exif?.rotationDegrees?:0).toFloat())}
                val adjusted=Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true)
                try{target.outputStream().use{out->check(adjusted.compress(Bitmap.CompressFormat.PNG,100,out));out.fd.sync()}}
                finally{if(adjusted!==bitmap)adjusted.recycle()}
            }finally{bitmap.recycle()}
            return name
        }catch(t:Throwable){target.delete();throw t}
        finally{tmp.delete()}
    }
    fun pruneExcept(name:String){
        dir.listFiles()?.filter{it.name!=name&&it.name.matches(Regex("[0-9a-f-]{36}\\.png"))}?.forEach{it.delete()}
    }
}
