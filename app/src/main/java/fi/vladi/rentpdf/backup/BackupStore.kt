package fi.vladi.rentpdf.backup

import android.content.ContentValues
import android.graphics.BitmapFactory
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import fi.vladi.rentpdf.data.RentDatabase
import fi.vladi.rentpdf.data.newId
import fi.vladi.rentpdf.documents.DocumentNames
import fi.vladi.rentpdf.exchange.Canonical
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import fi.vladi.rentpdf.data.*
import org.json.JSONArray
import org.json.JSONObject

class BackupConflict:IllegalStateException("Backup conflicts with existing data")
data class RestoreResult(val inserted:Int,val reused:Int,val files:Int,val presentation:BackupPresentation?=null)
private data class BackupPayload(val tables:JSONObject,val entries:Map<String,Pair<Long,String>>,val presentation:BackupPresentation?)

/** Portable logical records, not a copy of an Android database or preferences file.
 * All SQL identifiers come solely from these versioned allowlists. */
object BackupSchema {
    val tables=linkedMapOf(
        "properties" to "id name address type area owner tenant contact leaseStart leaseEnd deposit currency",
        "rooms" to "id propertyId kind name",
        "inspections" to "id propertyId kind baselineId propertyName address owner tenant createdAt completedAt revisionOf revision observedDate layoutTemplateId",
        "inspection_rooms" to "id inspectionId sourceId kind name",
        "items" to "id roomId logicalId kind name condition comment damageSize needsRepair repairCost repairDue repairStatus",
        "photos" to "id itemId original preview createdAt sha256 capturedAt annotation annotationSha256 marks",
        "handover" to "id inspectionId logicalId category label identifier issued returned reading unit quantity condition note recordDate "+inventoryFields.joinToString(" "),
        "record_photos" to "id inspectionId recordId original preview createdAt sha256 capturedAt",
        "signatures" to "id inspectionId name role strokes signedAt",
        "calendar_events" to "id propertyId kind title date note done",
        "imported_documents" to "id propertyId name mime size sha256 addedAt",
        "inspection_templates" to "id name layout"
    ).mapValues{it.value.split(" ")}
    val numbers=setOf("createdAt","completedAt","revision","needsRepair","signedAt","done","size","addedAt")
    private val nullable=setOf("baselineId","completedAt","revisionOf","capturedAt","annotation","layoutTemplateId")
    fun canBeNull(table:String,column:String)=column in nullable||(column=="propertyId"&&table in setOf("calendar_events","imported_documents"))
    fun safePath(path:String):Boolean{
        if(path.length>512||path.contains('\\')||path.any{it.code<32})return false
        val p=path.split('/')
        if(p.any{it.isBlank()||it=="."||it==".."})return false
        val uuid="[0-9a-f-]{36}"
        return when(p.firstOrNull()){
            "pdf-profile"->p.size==2&&p[1].matches(Regex("$uuid\\.png"))
            "photos"->p.size==2&&p[1].matches(Regex("$uuid-(original|preview|annotation)\\.(img|jpg|png)"))
            "exchange"->p.size==2&&p[1].matches(Regex("$uuid\\.rentpdf"))
            "documents"->p.size==3&&p[1].matches(Regex(uuid))&&p[2]==DocumentNames.safe(p[2])
            "reports"->(p.size==2&&p.last().endsWith(".pdf",true))||
                (p.size==3&&p[1].matches(Regex("($uuid|received-[0-9a-f]{64})"))&&(p.last().endsWith(".pdf",true)||p.last()=="property.id"))
            else->false
        }
    }
}

class BackupStore(private val context:Context,private val db:RentDatabase,private val root:File=context.filesDir){
    private val maxJson=32L*1024*1024
    private val maxEntry=512L*1024*1024
    private val maxEntries=20000
    private fun workDir()=File(context.cacheDir,"rentbackup-"+newId()).apply{check(mkdirs())}
    private fun path(base:File,name:String):File{
        require(BackupSchema.safePath(name))
        val f=File(base,name);require(f.canonicalPath.startsWith(base.canonicalPath+File.separator));return f
    }
    private fun cursorValue(c:Cursor,index:Int):Any=when(c.getType(index)){
        Cursor.FIELD_TYPE_NULL->JSONObject.NULL
        Cursor.FIELD_TYPE_INTEGER->c.getLong(index)
        Cursor.FIELD_TYPE_STRING->c.getString(index)
        else->error("Unsupported record type")
    }
    private fun snapshot(sql:SupportSQLiteDatabase):JSONObject{
        val tables=JSONObject()
        BackupSchema.tables.forEach{(table,columns)->
            val rows=JSONArray()
            sql.query("SELECT "+columns.joinToString(",")+" FROM "+table+" ORDER BY id").use{c->
                while(c.moveToNext()){
                    val row=JSONObject()
                    columns.forEachIndexed{i,name->row.put(name,cursorValue(c,i))}
                    rows.put(row)
                }
            }
            tables.put(table,rows)
        }
        return JSONObject().put("version",2).put("tables",tables)
    }
    private fun relatives():List<String> = listOf("photos","exchange","documents","reports").flatMap{folder->
        File(root,folder).walkTopDown().maxDepth(3).filter{it.isFile}.map{it.relativeTo(root).invariantSeparatorsPath}.filter(BackupSchema::safePath).toList()
    }.distinct().sorted()
    private fun hash(bytes:ByteArray)=Canonical.hash(bytes)
    private fun copy(input:InputStream,output:OutputStream,limit:Long):Pair<Long,String>{
        val digest=MessageDigest.getInstance("SHA-256");val buffer=ByteArray(65536);var total=0L
        while(true){val n=input.read(buffer);if(n<0)break;if(n==0)continue;total+=n;require(total<=limit);digest.update(buffer,0,n);output.write(buffer,0,n)}
        return total to digest.digest().joinToString(""){ "%02x".format(it.toInt() and 255) }
    }
    private fun record(name:String,size:Long,hash:String)=JSONObject().put("path",name).put("size",size).put("sha256",hash)
    private fun validateReferences(tables:JSONObject,entries:Map<String,Pair<Long,String>>){
        val photos=tables.getJSONArray("photos")
        for(i in 0 until photos.length()){
            val p=photos.getJSONObject(i)
            val original=entries["photos/"+p.getString("original")]?:error("Missing original")
            require(entries.containsKey("photos/"+p.getString("preview")))
            val sha=p.getString("sha256");if(sha.isNotBlank())require(original.second==sha)
            if(!p.isNull("annotation")){
                val a=entries["photos/"+p.getString("annotation")]?:error("Missing annotation")
                val aHash=p.getString("annotationSha256");if(aHash.isNotBlank())require(a.second==aHash)
            }
        }
        val recordPhotos=tables.getJSONArray("record_photos")
        val records=tables.getJSONArray("handover")
        val owners=(0 until records.length()).associate{records.getJSONObject(it).let{r->r.getString("id") to r.getString("inspectionId")}}
        for(i in 0 until recordPhotos.length()){
            val p=recordPhotos.getJSONObject(i)
            require(owners[p.getString("recordId")]==p.getString("inspectionId"))
            val original=entries["photos/"+p.getString("original")]?:error("Missing record photo")
            require(entries.containsKey("photos/"+p.getString("preview"))&&p.getString("sha256")==original.second)
        }
        val docs=tables.getJSONArray("imported_documents")
        for(i in 0 until docs.length()){
            val d=docs.getJSONObject(i);val entry=entries["documents/"+d.getString("id")+"/"+d.getString("name")]?:error("Missing document")
            require(entry.first==d.getLong("size")&&entry.second==d.getString("sha256"))
        }
    }
    private fun validatePresentation(presentation:BackupPresentation?,entries:Map<String,Pair<Long,String>>,base:File){
        val logos=entries.keys.filter{it.startsWith("pdf-profile/")}
        val expected=presentation?.profile?.logo?.takeIf{it.isNotEmpty()}?.let{"pdf-profile/$it"}
        require(logos==listOfNotNull(expected))
        if(expected!=null){
            require(entries.getValue(expected).first in 1..16L*1024*1024)
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(path(base,expected).path,bounds)
            require(bounds.outMimeType=="image/png"&&bounds.outWidth in 1..1200&&bounds.outHeight in 1..1200)
        }
    }
    suspend fun export(output:OutputStream,password:String,presentation:BackupPresentation?=null)=withContext(Dispatchers.IO){
        val stage=workDir()
        try{
            val data=db.withTransaction{snapshot(db.openHelper.writableDatabase)}
            val profile=presentation?.sanitized()
            val tables=data.getJSONObject("tables")
            val inspections=tables.getJSONArray("inspections")
            val hasTemplates=tables.getJSONArray("inspection_templates").length()>0||(0 until inspections.length()).any{!inspections.getJSONObject(it).isNull("layoutTemplateId")}
            val version=if(hasTemplates)4 else if(profile==null)2 else 3
            if(!hasTemplates){
                tables.remove("inspection_templates")
                for(i in 0 until inspections.length())inspections.getJSONObject(i).remove("layoutTemplateId")
            }
            data.put("version",version)
            if(profile!=null)data.put("presentation",profile.json())
            val bytes=data.toString().toByteArray(Charsets.UTF_8);require(bytes.size<=maxJson)
            val zip=File(stage,"payload.zip")
            val entries=linkedMapOf<String,Pair<Long,String>>()
            var total=bytes.size.toLong()
            val files=relatives()+listOfNotNull(profile?.profile?.logo?.takeIf{it.isNotEmpty()}?.let{"pdf-profile/$it"});require(files.size<=maxEntries)
            ZipOutputStream(BufferedOutputStream(zip.outputStream())).use{out->
                out.putNextEntry(ZipEntry("data.json"));out.write(bytes);out.closeEntry()
                files.forEach{name->
                    out.putNextEntry(ZipEntry("files/"+name))
                    val result=path(root,name).inputStream().use{copy(it,out,maxEntry)}
                    total+=result.first;require(total<=BackupCipher.MAX_BYTES)
                    entries[name]=result;out.closeEntry()
                }
                validateReferences(data.getJSONObject("tables"),entries)
                validatePresentation(profile,entries,root)
                val manifest=JSONObject().put("version",version).put("dataSha256",hash(bytes)).put("dataSize",bytes.size)
                    .put("files",JSONArray(entries.map{(name,v)->record(name,v.first,v.second)})).toString().toByteArray(Charsets.UTF_8)
                require(manifest.size<=maxJson)
                out.putNextEntry(ZipEntry("manifest.json"));out.write(manifest);out.closeEntry()
            }
            zip.inputStream().buffered().use{BackupCipher.encrypt(it,output,password)}
        }finally{stage.deleteRecursively()}
    }
    private fun extract(zip:File,stage:File):BackupPayload{
        val entries=linkedMapOf<String,Pair<Long,String>>();val seen=mutableSetOf<String>();var total=0L
        var data:File?=null;var manifest:File?=null
        ZipInputStream(BufferedInputStream(zip.inputStream())).use{input->
            while(true){
                val e=input.nextEntry?:break
                require(!e.isDirectory&&seen.add(e.name)&&seen.size<=maxEntries+2)
                val target=when(e.name){
                    "data.json"->File(stage,"data.json").also{data=it}
                    "manifest.json"->File(stage,"manifest.json").also{manifest=it}
                    else->{require(e.name.startsWith("files/"));path(File(stage,"files"),e.name.removePrefix("files/"))}
                }
                check(target.parentFile!!.isDirectory||target.parentFile!!.mkdirs())
                val result=target.outputStream().use{copy(input,it,if(e.name.startsWith("files/pdf-profile/"))16L*1024*1024 else if(e.name.startsWith("files/"))maxEntry else maxJson)}
                total+=result.first;require(total<=BackupCipher.MAX_BYTES)
                if(e.name.startsWith("files/"))entries[e.name.removePrefix("files/")]=result
                input.closeEntry()
            }
        }
        val dataFile=requireNotNull(data);val m=JSONObject(requireNotNull(manifest).readText(Charsets.UTF_8));val version=m.getInt("version");require(version in 1..4)
        require(m.getLong("dataSize")==dataFile.length()&&m.getString("dataSha256")==Canonical.hash(dataFile))
        val files=m.getJSONArray("files");require(files.length()==entries.size)
        val listed=mutableSetOf<String>()
        for(i in 0 until files.length()){
            val row=files.getJSONObject(i);val name=row.getString("path")
            require(listed.add(name)&&entries[name]==(row.getLong("size") to row.getString("sha256")))
        }
        val d=JSONObject(dataFile.readText(Charsets.UTF_8));require(d.getInt("version")==version)
        val tables=d.getJSONObject("tables")
        if(version==1){
            require(tables.keys().asSequence().toSet()==BackupSchema.tables.keys-setOf("record_photos","inspection_templates"))
            val old=tables.getJSONArray("handover")
            for(i in 0 until old.length()){
                val row=old.getJSONObject(i)
                require(row.keys().asSequence().toSet()==BackupSchema.tables.getValue("handover").toSet()-inventoryFields.toSet())
                inventoryFields.forEach{row.put(it,"")}
            }
            tables.put("record_photos",JSONArray())
        }
        if(version<4){
            require(tables.keys().asSequence().toSet()==BackupSchema.tables.keys-"inspection_templates")
            val inspections=tables.getJSONArray("inspections")
            for(i in 0 until inspections.length()){
                val row=inspections.getJSONObject(i)
                require(!row.has("layoutTemplateId"))
                row.put("layoutTemplateId",JSONObject.NULL)
            }
            tables.put("inspection_templates",JSONArray())
        }
        require(tables.keys().asSequence().toSet()==BackupSchema.tables.keys)
        validateReferences(tables,entries)
        val presentation=if(version==3||(version==4&&d.has("presentation")))BackupPresentation.parse(d.getJSONObject("presentation"))else null
        validatePresentation(presentation,entries,File(stage,"files"))
        return BackupPayload(tables,entries,presentation)
    }
    private fun values(table:String,columns:List<String>,row:JSONObject):ContentValues{
        require(row.keys().asSequence().toSet()==columns.toSet())
        when(table){
            "rooms","inspection_rooms"->require(row.getString("kind") in RoomKind.entries.map{it.name})
            "inspections"->{
                require(row.getString("kind") in CheckKind.entries.map{it.name})
                if(!row.isNull("layoutTemplateId")){
                    val id=row.getString("layoutTemplateId");require(java.util.UUID.fromString(id).toString()==id)
                }
            }
            "inspection_templates"->TemplateCodec.validate(InspectionTemplate(row.getString("id"),row.getString("name"),row.getString("layout")))
            "items"->{require(row.getString("kind") in ElementKind.entries.map{it.name});require(row.getString("condition") in Condition.entries.map{it.name})}
            "handover"->{
                require(row.getString("category") in RecordKind.entries.map{it.name});require(row.getString("condition") in Condition.entries.map{it.name})
                require(HandoverRecord(inspectionId=row.getString("inspectionId"),category=row.getString("category"),label=row.getString("label"),
                    inventoryKind=row.getString("inventoryKind"),manufacturer=row.getString("manufacturer"),model=row.getString("model"),serialNumber=row.getString("serialNumber"),barcode=row.getString("barcode"),estimatedValue=row.getString("estimatedValue"),valueCurrency=row.getString("valueCurrency")).validInventory())
            }
            "calendar_events"->{require(row.getString("kind") in EventKind.entries.map{it.name});require(DateOnly.valid(row.getString("date")))}
        }
        return ContentValues().apply{
            columns.forEach{col->
                val v=row.get(col)
                if(v==JSONObject.NULL){require(BackupSchema.canBeNull(table,col));putNull(col)}
                else if(col in BackupSchema.numbers){
                    require(v is Number&&v.toDouble()==v.toLong().toDouble())
                    val n=v.toLong();if(col=="done"||col=="needsRepair")require(n in 0..1)
                    put(col,n)
                }else{require(v is String);if(col=="id")require(v.isNotBlank()&&v.length<=128);put(col,v)}
            }
        }
    }
    private fun same(c:Cursor,columns:List<String>,v:ContentValues)=columns.withIndex().all{(i,col)->
        when{c.isNull(i)->v.get(col)==null
            col in BackupSchema.numbers->v.getAsLong(col)==c.getLong(i)
            else->v.getAsString(col)==c.getString(i)}
    }
    suspend fun restore(input:InputStream,password:String):RestoreResult=withContext(Dispatchers.IO){
        val stage=workDir()
        val created=mutableListOf<File>()
        var committed=false
        try{
            val zip=File(stage,"payload.zip")
            zip.outputStream().buffered().use{BackupCipher.decrypt(input,it,password)}
            val (tables,entries,presentation)=extract(zip,stage)
            // Authenticate and validate the entire archive and existing file conflicts before any DB writes.
            entries.forEach{(name,v)->val dest=path(root,name);if(dest.exists()&&(!dest.isFile||dest.length()!=v.first||Canonical.hash(dest)!=v.second))throw BackupConflict()}
            val result=withContext(NonCancellable){val restored=db.withTransaction{
                val sql=db.openHelper.writableDatabase
                var inserted=0;var reused=0
                BackupSchema.tables.forEach{(table,columns)->
                    val rows=tables.getJSONArray(table);val ids=mutableSetOf<String>()
                    for(i in 0 until rows.length()){
                        val v=values(table,columns,rows.getJSONObject(i));val id=v.getAsString("id");require(ids.add(id))
                        val found=sql.query("SELECT "+columns.joinToString(",")+" FROM "+table+" WHERE id=?",arrayOf(id)).use{c->
                            if(c.moveToFirst()){if(!same(c,columns,v))throw BackupConflict();true}else false
                        }
                        if(found)reused++ else {check(sql.insert(table,SQLiteDatabase.CONFLICT_ABORT,v)!=-1L);inserted++}
                    }
                }
                entries.forEach{(name,v)->
                    val dest=path(root,name)
                    if(!dest.exists()){
                        check(dest.parentFile!!.isDirectory||dest.parentFile!!.mkdirs())
                        val tmp=File.createTempFile("restore-",".tmp",dest.parentFile)
                        try{
                            path(File(stage,"files"),name).inputStream().use{source->tmp.outputStream().use{out->
                                require(copy(source,out,maxEntry)==v);out.fd.sync()
                            }}
                            check(!dest.exists())
                            Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE)
                            created+=dest
                        }finally{tmp.delete()}
                    }else if(!dest.isFile||dest.length()!=v.first||Canonical.hash(dest)!=v.second)throw BackupConflict()
                }
                RestoreResult(inserted,reused,created.size,presentation)
            }; committed=true;restored}
            result
        }finally{
            if(!committed)created.asReversed().forEach{it.delete()}
            stage.deleteRecursively()
        }
    }
}
