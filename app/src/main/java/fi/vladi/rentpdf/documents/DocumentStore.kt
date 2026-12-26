package fi.vladi.rentpdf.documents
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import fi.vladi.rentpdf.data.ImportedDocument
import fi.vladi.rentpdf.data.newId
import fi.vladi.rentpdf.exchange.Canonical
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object DocumentNames {
    fun safe(name:String)=name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"),"_").trim(' ','.','_')
        .take(75).let{if(it.lastOrNull()?.isHighSurrogate()==true)it.dropLast(1)else it}.trimEnd(' ','.','_').ifBlank{"Document"}
}
class DocumentStore(private val context:Context){
    private val root=File(context.filesDir,"documents")
    fun file(value:ImportedDocument):File{
        require(value.id.matches(Regex("[0-9a-f-]{36}"))&&value.name==DocumentNames.safe(value.name))
        return File(File(root,value.id),value.name)
    }
    suspend fun import(uri:Uri,propertyId:String?):ImportedDocument=withContext(Dispatchers.IO){
        val resolver=context.contentResolver
        val name=resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{c->if(c.moveToFirst())c.getString(0)else null}
        val safe=DocumentNames.safe(name?:"Document")
        val mime=resolver.getType(uri)?.takeIf{it.matches(Regex("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+"))}?:if(safe.endsWith(".pdf",true))"application/pdf" else "application/octet-stream"
        requireNotNull(resolver.openInputStream(uri)).use{importStream(it,safe,mime,propertyId)}
    }
    /** Property images share the existing immutable document/backup format. No DB migration. */
    suspend fun importPropertyPhoto(uri:Uri,propertyId:String):ImportedDocument=withContext(Dispatchers.IO){
        val resolver=context.contentResolver
        val name=if(uri.scheme=="file")uri.lastPathSegment?.substringAfterLast('/') else
            resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{c->if(c.moveToFirst())c.getString(0)else null}
        requireNotNull(resolver.openInputStream(uri)).use{importPropertyPhoto(it,name?:"Photo",propertyId)}
    }
    fun importPropertyPhoto(input:InputStream,name:String,propertyId:String):ImportedDocument{
        require(propertyId.matches(Regex("[0-9a-f-]{36}")))
        val doc=importStream(input,name,"application/octet-stream",propertyId)
        try{
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(file(doc).path,bounds)
            val mime=requireNotNull(bounds.outMimeType)
            require(mime.startsWith("image/")&&bounds.outWidth in 1..30000&&bounds.outHeight in 1..30000)
            // Confirm Android can actually decode the image, without allocating an original-sized bitmap.
            var sample=1
            while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1600)sample*=2
            val preview=requireNotNull(BitmapFactory.decodeFile(file(doc).path,BitmapFactory.Options().apply{inSampleSize=sample}))
            preview.recycle()
            return doc.copy(mime=mime)
        }catch(t:Throwable){discard(doc);throw t}
    }
    suspend fun verify(value:ImportedDocument):Boolean=withContext(Dispatchers.IO){
        runCatching{file(value).let{it.isFile&&it.length()==value.size&&Canonical.hash(it)==value.sha256}}.getOrDefault(false)
    }
    fun importStream(input:InputStream,name:String,mime:String,propertyId:String?):ImportedDocument{
        val value=ImportedDocument(id=newId(),propertyId=propertyId,name=DocumentNames.safe(name),mime=mime,size=0,sha256="")
        val target=file(value);check(target.parentFile!!.mkdirs())
        try{
            var total=0L
            target.outputStream().use{out->
                val buffer=ByteArray(64*1024)
                while(true){val n=input.read(buffer);if(n<0)break;if(n==0)continue;total+=n;require(total<=MAX_BYTES);out.write(buffer,0,n)}
                out.fd.sync()
            }
            require(total>0)
            return value.copy(size=total,sha256=Canonical.hash(target))
        }catch(t:Throwable){target.parentFile!!.deleteRecursively();throw t}
    }
    fun discard(value:ImportedDocument){file(value).parentFile!!.deleteRecursively()}
    companion object{const val MAX_BYTES=100L*1024*1024}
}
