package fi.vladi.rentpdf.backup

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Explicit, user-authorized Android document-provider access. No account credentials or sync. */
class BackupFolder(private val resolver:ContentResolver){
    private val flags=Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private fun document(tree:Uri):Uri{
        require(tree.scheme=="content"&&DocumentsContract.isTreeUri(tree))
        return DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
    }
    fun hasWriteAccess(tree:Uri):Boolean=runCatching{
        document(tree);resolver.persistedUriPermissions.any{it.uri==tree&&it.isWritePermission}
    }.getOrDefault(false)
    fun retain(tree:Uri){
        document(tree)
        resolver.takePersistableUriPermission(tree,flags)
        check(hasWriteAccess(tree))
    }
    fun release(tree:Uri){runCatching{
        if(resolver.persistedUriPermissions.any{it.uri==tree})resolver.releasePersistableUriPermission(tree,flags)
    }}
    fun displayName(tree:Uri):String?=runCatching{
        resolver.query(document(tree),arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use{c->if(c.moveToFirst())c.getString(0)else null}
    }.getOrNull()
    /** The encrypted file must already be complete before writing it to a cloud/provider document. */
    fun save(tree:Uri,source:File):Uri{
        check(hasWriteAccess(tree)&&source.isFile&&source.length()>0)
        val stamp=ZonedDateTime.now().format(DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss",Locale.ROOT))
        val target=requireNotNull(DocumentsContract.createDocument(resolver,document(tree),"application/octet-stream","RentPDF_${stamp}.rentbackup"))
        try{
            requireNotNull(resolver.openOutputStream(target,"w")).use{out->source.inputStream().use{it.copyTo(out)}}
            return target
        }catch(t:Throwable){runCatching{DocumentsContract.deleteDocument(resolver,target)};throw t}
    }
}
