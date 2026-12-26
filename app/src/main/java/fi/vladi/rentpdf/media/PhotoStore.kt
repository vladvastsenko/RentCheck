package fi.vladi.rentpdf.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import fi.vladi.rentpdf.data.Photo
import fi.vladi.rentpdf.data.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

class PhotoStore(private val context:Context) {
    private val directory get()=File(context.filesDir,"photos").apply{check(isDirectory || mkdirs())}
    fun cameraFile():File=File(context.cacheDir,"camera-captures").apply{check(isDirectory || mkdirs())}.let{File(it,"capture-${newId()}.jpg").apply{check(createNewFile())}}
    fun cameraUri(file:File):Uri=FileProvider.getUriForFile(context,context.packageName+".files",file)
    fun file(name:String):File { require(name.matches(Regex("[0-9a-f-]{36}-(original|preview|annotation)\\.(img|jpg|png)")));return File(directory,name) }
    suspend fun importPhoto(itemId:String,uri:Uri):Photo=withContext(Dispatchers.IO){
        val id=newId();val original=file("$id-original.img");val preview=file("$id-preview.jpg")
        try {
            val stream=requireNotNull(context.contentResolver.openInputStream(uri))
            stream.use { input -> java.io.FileOutputStream(original).use { out ->
                val buf=ByteArray(65536);var total=0L
                while(true){val n=input.read(buf);if(n<0)break;total+=n;require(total<=100L*1024*1024);out.write(buf,0,n)}
                out.fd.sync()
            } }
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(original.path,bounds)
            require(bounds.outWidth in 1..30000 && bounds.outHeight in 1..30000)
            var sample=1
            while(maxOf(bounds.outWidth,bounds.outHeight)/sample>2400)sample*=2
            val bitmap=requireNotNull(BitmapFactory.decodeFile(original.path,BitmapFactory.Options().apply{inSampleSize=sample}))
            try {
                val exif=runCatching{ExifInterface(original.path)}.getOrNull()
                val matrix=Matrix().apply{
                    if(exif?.isFlipped==true)postScale(-1f,1f)
                    postRotate((exif?.rotationDegrees?:0).toFloat())
                }
                val result=Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true)
                try { java.io.FileOutputStream(preview).use{check(result.compress(Bitmap.CompressFormat.JPEG,85,it));it.fd.sync()} }
                finally { if(result!==bitmap)result.recycle() }
            } finally {bitmap.recycle()}
            Photo(id,itemId,original.name,preview.name,sha256=hash(original),capturedAt=captureDate(original))
        } catch(e:Throwable){original.delete();preview.delete();throw e}
        finally {
            if(uri.scheme=="file") uri.path?.let { path ->
                val source=File(path)
                if(source.parentFile==File(context.cacheDir,"camera-captures") && source.name.startsWith("capture-"))source.delete()
            }
        }
    }
    fun hash(file:File):String {
        val digest=MessageDigest.getInstance("SHA-256")
        file.inputStream().use{input->val buffer=ByteArray(65536);while(true){val n=input.read(buffer);if(n<0)break;digest.update(buffer,0,n)}}
        return digest.digest().joinToString(""){"%02x".format(it)}
    }
    fun captureDate(file:File):String?=runCatching{
        val exif=ExifInterface(file.path)
        exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let{value->listOfNotNull(value,exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)).joinToString(" ")}
            ?:exif.getAttribute(ExifInterface.TAG_DATETIME)
    }.getOrNull()
    suspend fun verify(photo:Photo):Boolean=withContext(Dispatchers.IO){photo.sha256.isNotBlank()&&runCatching{hash(file(photo.original))==photo.sha256}.getOrDefault(false)}
    /** PDF evidence is the original or the verified annotation, never the UI thumbnail. */
    fun reportFile(photo:Photo):File{
        val original=file(photo.original)
        require(original.isFile&&(photo.sha256.isBlank()||hash(original)==photo.sha256)){"Original photo missing or changed"}
        val annotated=photo.annotation?.let(::file)?:return original
        require(annotated.isFile&&photo.annotationSha256.isNotBlank()&&hash(annotated)==photo.annotationSha256){"Annotation missing or changed"}
        return annotated
    }
    suspend fun withMarks(photo:Photo,marks:List<PhotoMark>):Photo=withContext(Dispatchers.IO){
        MarkCodec.validate(marks)
        val original=file(photo.original)
        require(original.isFile&&(photo.sha256.isBlank()||hash(original)==photo.sha256))
        if(marks.isEmpty())return@withContext photo.copy(annotation=null,annotationSha256="",marks="")
        val target=file(newId()+"-annotation.png")
        try{
            MarkRenderer.render(original,marks,target)
            photo.copy(annotation=target.name,annotationSha256=hash(target),marks=MarkCodec.encode(marks).toString())
        }catch(t:Throwable){target.delete();throw t}
    }
    fun discardAnnotation(name:String){require(name.endsWith("-annotation.png"));file(name).delete()}
    fun discard(photo:Photo){file(photo.original).delete();file(photo.preview).delete()}

}
