package fi.vladi.rentpdf.exchange

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import fi.vladi.rentpdf.data.Point
import fi.vladi.rentpdf.data.validInventory
import fi.vladi.rentpdf.data.inventoryValues
import fi.vladi.rentpdf.data.DateOnly
import fi.vladi.rentpdf.data.newId
import fi.vladi.rentpdf.media.MarkCodec
import fi.vladi.rentpdf.media.MarkRenderer
import fi.vladi.rentpdf.media.PhotoMark
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipOutputStream

enum class PartyRole { OWNER,TENANT,REPRESENTATIVE,INSPECTOR,WITNESS,CUSTOM }
enum class DocumentStatus { DRAFT,READY,WAITING,PARTIAL,SIGNED,REJECTED,ANNULLED,ARCHIVED }
class ExchangeConflict(message:String):IllegalStateException(message)

class PortableSession(val stage:File,var manifest:JSONObject,var document:JSONObject,var participants:JSONObject,var decisions:JSONObject){
    val id get()=manifest.id("documentId")
    val revision get()=manifest.getInt("revision")
    val hash get()=manifest.text("contentSha256")
    val parties get()=participants.getJSONArray("participants").objects()
    val signed get()=decisions.getJSONArray("decisions").objects()
    val allSigned get()=parties.isNotEmpty()&&signed.size==parties.size&&signed.all{it.text("decision")=="SIGN"}
    val ready get()=manifest.getBoolean("ready")
    val closed get()=manifest.text("lifecycle")!="ACTIVE"
    val editable get()=!ready&&signed.isEmpty()&&!closed
    val annotations get()=document.getJSONArray("annotations").objects()
    val current get()=Snapshot.withAnnotations(Snapshot.decode(document.getJSONObject("inspection"),document.optJSONObject("baseline")?.id("id"),revision),annotations)
    val baseline get()=document.optJSONObject("baseline")?.let{Snapshot.withAnnotations(Snapshot.decode(it),annotations)}
    val title get()=document.getJSONObject("inspection").text("propertyName")
    val status get()=when{
        manifest.text("lifecycle")=="ARCHIVED"->DocumentStatus.ARCHIVED
        manifest.text("lifecycle")=="ANNULLED"->DocumentStatus.ANNULLED
        signed.any{it.text("decision")=="REJECT"}->DocumentStatus.REJECTED
        allSigned->DocumentStatus.SIGNED
        signed.isNotEmpty()->DocumentStatus.PARTIAL
        manifest.getBoolean("sent")->DocumentStatus.WAITING
        ready->DocumentStatus.READY
        else->DocumentStatus.DRAFT
    }
    fun party(id:String)=parties.single{it.id("id")==id}
    fun decision(id:String)=signed.firstOrNull{it.text("participantId")==id}
    fun file(path:String):File{require(Container.allowed(path));return File(stage,path)}
    fun contentHash()=Canonical.hash(Canonical.encode(obj("documentId" to id,"revision" to revision,"document" to document,"participants" to participants)))
    fun rehash(){manifest.put("contentSha256",contentHash());manifest.put("title",title)}
    private fun history(action:String,parent:String?,target:String?=null){
        document.getJSONArray("history").put(obj("id" to newId(),"at" to nowIso(),"action" to action,"parentSha256" to parent,"targetId" to target))
    }
    private fun advance(action:String,target:String?=null){
        val previous=hash
        manifest.put("revision",revision+1).put("ready",false).put("sent",false).put("lifecycle","ACTIVE")
        history(action,previous,target);rehash()
    }
    fun addParty(name:String,role:PartyRole,custom:String){
        check(editable);require(name.isNotBlank()&&name.length<=300&&custom.length<=300&& (role!=PartyRole.CUSTOM||custom.isNotBlank()))
        participants.getJSONArray("participants").put(obj("id" to newId(),"name" to name.trim(),"role" to role.name,"customRole" to if(role==PartyRole.CUSTOM)custom.trim()else ""))
        advance("ADD_PARTICIPANT")
    }
    fun removeParty(id:String){
        check(editable);party(id)
        participants.put("participants",arr(parties.filterNot{it.id("id")==id}));advance("REMOVE_PARTICIPANT",id)
    }
    fun editItem(itemId:String,condition:String,comment:String,repairDue:String?=null){
        check(editable);fi.vladi.rentpdf.data.Condition.valueOf(condition);require(comment.length<=100000)
        val item=Snapshot.item(document.getJSONObject("inspection"),itemId)
        if(repairDue!=null){
            require(repairDue==item.optString("repairDue")||repairDue.isEmpty()||DateOnly.valid(repairDue))
            item.put("repairDue",repairDue)
        }
        item.put("condition",condition).put("comment",comment);advance("EDIT_ITEM",itemId)
    }
    fun setInspectionDate(date:String){
        check(editable);require(DateOnly.valid(date))
        val inspection=document.getJSONObject("inspection")
        if(inspection.optString("observedDate")!=date){inspection.put("observedDate",date);advance("SET_INSPECTION_DATE")}
    }
    fun setRecordDate(id:String,date:String){
        check(editable);require(date.isEmpty()||DateOnly.valid(date))
        val record=document.getJSONObject("inspection").getJSONArray("records").objects().single{it.id("id")==id}
        if(record.optString("recordDate")!=date){if(date.isEmpty())record.remove("recordDate")else record.put("recordDate",date);advance("SET_RECORD_DATE",id)}
    }
    fun addPhoto(itemId:String,input:InputStream){
        check(editable)
        val item=Snapshot.item(document.getJSONObject("inspection"),itemId)
        addEvidencePhoto(itemId,item,input,false)
    }
    fun editRecord(value:fi.vladi.rentpdf.data.HandoverRecord){
        check(editable);require(value.label.isNotBlank()&&value.validInventory()&&(value.recordDate.isEmpty()||DateOnly.valid(value.recordDate)))
        val prior=current.records.single{it.id==value.id}
        require(prior.inspectionId==value.inspectionId&&prior.logicalId==value.logicalId&&prior.category==value.category)
        val record=document.getJSONObject("inspection").getJSONArray("records").objects().single{it.id("id")==value.id}
        listOf("label" to value.label,"identifier" to value.identifier,"issued" to value.issued,"returned" to value.returned,
            "reading" to value.reading,"unit" to value.unit,"quantity" to value.quantity,"condition" to value.condition,"note" to value.note).forEach{(k,v)->require(v.length<=100000);record.put(k,v)}
        fi.vladi.rentpdf.data.Condition.valueOf(value.condition)
        if(value.recordDate.isBlank())record.remove("recordDate")else record.put("recordDate",value.recordDate)
        if(value.inventoryValues().any(String::isNotBlank)){
            record.put("inventory",obj(*fi.vladi.rentpdf.data.inventoryFields.zip(value.inventoryValues()).map{(k,v)->k to v}.toTypedArray()))
            manifest.put("formatVersion",2)
        }else record.remove("inventory")
        advance("EDIT_RECORD",value.id)
    }
    fun addRecordPhoto(recordId:String,input:InputStream){
        check(editable)
        val record=document.getJSONObject("inspection").getJSONArray("records").objects().single{it.id("id")==recordId}
        addEvidencePhoto(recordId,record,input,true)
    }
    private fun addEvidencePhoto(targetId:String,item:JSONObject,input:InputStream,record:Boolean){
        val temp=File.createTempFile("photo", ".tmp",stage.parentFile!!)
        try{
            temp.outputStream().use{out->Container.copyBounded(input,out,Container.MAX_FILE)}
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(temp.path,bounds)
            require(bounds.outWidth in 1..30000&&bounds.outHeight in 1..30000)
            val hash=Canonical.hash(temp);val path="photos/$hash.img";val dest=file(path);dest.parentFile!!.mkdirs()
            if(!dest.exists())temp.copyTo(dest)
            val capture=runCatching{androidx.exifinterface.media.ExifInterface(dest.path).let{exif->
                exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_ORIGINAL)?.let{value->listOfNotNull(value,exif.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_OFFSET_TIME_ORIGINAL)).joinToString(" ")}
            }}.getOrNull()
            if(!item.has("photos"))item.put("photos",arr(emptyList<Any>()))
            item.getJSONArray("photos").put(obj("id" to newId(),"path" to path,"sha256" to hash,"addedAt" to nowIso(),"captureMetadata" to capture))
            if(record)manifest.put("formatVersion",2)
            advance(if(record)"ADD_RECORD_PHOTO"else "ADD_PHOTO",targetId)
        }finally{temp.delete()}
    }
    fun annotatePhoto(photoId:String,marks:List<PhotoMark>){
        check(editable);MarkCodec.validate(marks)
        // Never allow editing the baseline evidence, only the present inspection.
        val photo=current.rooms.flatMap{it.items}.flatMap{it.photos}.single{it.id==photoId}
        val original=file(photo.original);require(Canonical.hash(original)==photo.sha256)
        val old=annotations.filter{it.optString("photoId")==photoId}
        val remaining=annotations.filterNot{it.optString("photoId")==photoId}.toMutableList()
        if(marks.isNotEmpty()){
            val temp=File.createTempFile("annotation",".png",stage.parentFile!!)
            try{
                MarkRenderer.render(original,marks,temp)
                val digest=Canonical.hash(temp);val path="annotations/$digest.img";val target=file(path);target.parentFile!!.mkdirs()
                if(!target.exists())temp.copyTo(target)
                remaining.add(obj("photoId" to photoId,"sourceSha256" to photo.sha256,"path" to path,"sha256" to digest,"marks" to MarkCodec.encode(marks)))
            }finally{temp.delete()}
        }
        document.put("annotations",arr(remaining))
        val stillReferenced=remaining.map{it.text("path")}.toSet()
        old.map{it.text("path")}.distinct().filterNot{it in stillReferenced}.forEach{file(it).delete()}
        advance("ANNOTATE_PHOTO",photoId)
    }
    fun addAttachment(name:String,mime:String,input:InputStream){
        check(editable)
        require(name.isNotBlank()&&name.length<=255&&mime.length<=200)
        val temp=File.createTempFile("attachment",".tmp",stage.parentFile!!)
        try{
            temp.outputStream().use{Container.copyBounded(input,it,Container.MAX_FILE)}
            val hash=Canonical.hash(temp);val path="attachments/$hash.bin";val dest=file(path);dest.parentFile!!.mkdirs()
            if(!dest.exists())temp.copyTo(dest)
            val attachmentId=newId()
            document.getJSONArray("attachments").put(obj("id" to attachmentId,"name" to name,"mimeType" to mime,"path" to path,"sha256" to hash))
            advance("ADD_ATTACHMENT",attachmentId)
        }finally{temp.delete()}
    }
    fun prepare(){check(editable&&parties.isNotEmpty());manifest.put("ready",true)}
    fun shared(){check(!closed);if(ready)manifest.put("sent",true)}
    fun revise(){
        // Retain original session separately via Store.forkRevision before calling.
        decisions=obj("decisions" to arr(emptyList<Any>()))
        File(stage,"signatures").deleteRecursively();File(stage,"reports").deleteRecursively()
        advance("NEW_REVISION")
    }
    fun setLifecycle(value:String){
        require(value in listOf("ANNULLED","ARCHIVED"));check(!closed)
        manifest.put("lifecycle",value)
    }
    fun sign(participant:String,strokes:List<List<Point>>,ack:Boolean){
        check(ready&&!closed&&status!=DocumentStatus.REJECTED);party(participant);check(decision(participant)==null)
        require(ack&&strokes.any{it.size>=2})
        val bitmap=Bitmap.createBitmap(900,300,Bitmap.Config.ARGB_8888)
        try{
            val canvas=Canvas(bitmap);val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(38,52,61);strokeWidth=4f;strokeCap=Paint.Cap.ROUND}
            strokes.forEach{stroke->stroke.zipWithNext().forEach{(a,b)->canvas.drawLine(4+a.x.coerceIn(0f,1f)*892,4+a.y.coerceIn(0f,1f)*292,4+b.x.coerceIn(0f,1f)*892,4+b.y.coerceIn(0f,1f)*292,paint)}}
            val id=newId();val path="signatures/$id.png";val f=file(path);f.parentFile!!.mkdirs()
            f.outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
            appendDecision(participant,id,"SIGN",true,"",path,Canonical.hash(f))
        }finally{bitmap.recycle()}
    }
    fun reject(participant:String,reason:String){
        check(ready&&!closed&&status!=DocumentStatus.REJECTED);party(participant);check(decision(participant)==null)
        require(reason.isNotBlank()&&reason.length<=10000)
        appendDecision(participant,newId(),"REJECT",false,reason.trim(),null,null)
    }
    private fun appendDecision(participant:String,decisionId:String,type:String,ack:Boolean,reason:String,path:String?,digest:String?){
        decisions.getJSONArray("decisions").put(obj("id" to decisionId,"participantId" to participant,"documentId" to id,
            "revision" to revision,"contentSha256" to hash,"decision" to type,"acknowledged" to ack,"at" to nowIso(),
            "reason" to reason,"path" to path,"sha256" to digest))
    }
    /** Reject ambiguity, never overwrite a local decision or discard an already received signature. */
    fun merge(other:PortableSession){
        if(id!=other.id||revision!=other.revision||hash!=other.hash)throw ExchangeConflict("Different revision or content")
        if(manifest.text("lifecycle")!=other.manifest.text("lifecycle")&&(closed||other.closed))throw ExchangeConflict("Lifecycle conflict")
        val existing=signed.associateBy{it.id("participantId")}
        other.signed.forEach{incoming->existing[incoming.id("participantId")]?.let{
            if(!Canonical.encode(it).contentEquals(Canonical.encode(incoming)))throw ExchangeConflict("Conflicting participant decisions")
        }}
        val additions=other.signed.filter{it.id("participantId") !in existing}
        if(additions.any{incoming->signed.any{it.id("id")==incoming.id("id")}})throw ExchangeConflict("Duplicate decision ID")
        additions.forEach{d->d.nullString("path")?.let{path->val target=file(path);target.parentFile!!.mkdirs()
            if(target.exists())require(Canonical.hash(target)==d.text("sha256")) else other.file(path).copyTo(target)
        }}
        additions.forEach{decisions.getJSONArray("decisions").put(it)}
        manifest.put("ready",ready||other.ready).put("sent",manifest.getBoolean("sent")||other.manifest.getBoolean("sent"))
        // Reports are derived artifacts, not signed content. Retain all distinct copies.
        other.stage.resolve("reports").listFiles()?.filter{it.isFile}?.forEach{f->val path="reports/"+f.name;val dest=file(path);dest.parentFile!!.mkdirs();if(!dest.exists())f.copyTo(dest)}
    }
    fun close(){stage.deleteRecursively()}
}

object Container {
    const val MIME="application/vnd.vladi.rentpdf+zip"
    const val MAX_FILE=100L*1024*1024
    const val MAX_TOTAL=512L*1024*1024
    const val MAX_ENTRIES=3000
    private val roots=setOf("manifest.json","document.json","participants.json","signatures.json","checksums.json")
    private val asset=Regex("(photos/[0-9a-f]{64}\\.img|annotations/[0-9a-f]{64}\\.img|attachments/[0-9a-f]{64}\\.bin|signatures/[0-9a-f-]{36}\\.png|reports/[0-9a-f]{64}\\.pdf)")
    fun allowed(path:String)=path in roots||asset.matches(path)
    fun copyBounded(input:InputStream,out:OutputStream,max:Long):Long{
        var total=0L;val buf=ByteArray(65536)
        while(true){val n=input.read(buf);if(n<0)break;if(n==0)continue;total+=n;require(total<=max){"Size limit"};out.write(buf,0,n)}
        return total
    }
    fun extract(input:InputStream,stage:File):PortableSession{
        require(stage.isDirectory&&stage.list().orEmpty().isEmpty())
        try{
            val names=mutableSetOf<String>();var total=0L
            val archive=File.createTempFile("incoming-", ".zip",stage.parentFile!!)
            try{
                archive.outputStream().use{copyBounded(input,it,MAX_TOTAL+32L*1024*1024)}
                ZipFile(archive).use{zip->
                    val entries=zip.entries()
                    while(entries.hasMoreElements()){
                        val e=entries.nextElement()
                        require(!e.isDirectory&&allowed(e.name)&&names.add(e.name)&&names.size<=MAX_ENTRIES){"Invalid or duplicate ZIP entry"}
                        val f=File(stage,e.name);f.parentFile!!.mkdirs()
                        val max=if(e.name in roots)Canonical.MAX_JSON else MAX_FILE
                        require(e.size in 0..minOf(max,MAX_TOTAL-total))
                        val checked=CheckedInputStream(zip.getInputStream(e),CRC32())
                        val size=checked.use{f.outputStream().use{out->copyBounded(it,out,minOf(max,MAX_TOTAL-total))}}
                        require(size==e.size&&checked.checksum.value==e.crc){"ZIP CRC mismatch"}
                        total+=size
                    }
                }
            }finally{archive.delete()}
            require(names.containsAll(roots))
            val s=PortableSession(stage,Canonical.readObject(File(stage,"manifest.json")),Canonical.readObject(File(stage,"document.json")),Canonical.readObject(File(stage,"participants.json")),Canonical.readObject(File(stage,"signatures.json")))
            val checks=Canonical.readObject(File(stage,"checksums.json"))
            val expected=checks.getJSONObject("files");require(expected.keys().asSequence().toSet()==names-"checksums.json")
            expected.keys().forEach{p->require(sha(expected.text(p))==Canonical.hash(s.file(p))){"Checksum mismatch"}}
            validate(s)
            return s
        }catch(e:Throwable){stage.deleteRecursively();throw e}
    }
    fun write(s:PortableSession,output:OutputStream){
        // Ready content is frozen even before the first participant signs.
        if(s.ready||s.closed||s.signed.isNotEmpty())require(s.hash==s.contentHash()){"Frozen document changed"}
        else s.rehash()
        Canonical.write(s.file("manifest.json"),s.manifest)
        Canonical.write(s.file("document.json"),s.document)
        Canonical.write(s.file("participants.json"),s.participants)
        Canonical.write(s.file("signatures.json"),s.decisions)
        validate(s)
        val files=s.stage.walkTopDown().filter{it.isFile}.map{it.relativeTo(s.stage).invariantSeparatorsPath to it}.filter{it.first!="checksums.json"}.sortedBy{it.first}.toList()
        require(files.size<MAX_ENTRIES&&files.sumOf{it.second.length()}<=MAX_TOTAL)
        val checks=JSONObject();files.forEach{(p,f)->require(allowed(p)&&f.length()<=(if(p in roots)Canonical.MAX_JSON else MAX_FILE));checks.put(p,Canonical.hash(f))}
        Canonical.write(s.file("checksums.json"),obj("files" to checks))
        require(files.sumOf{it.second.length()}+s.file("checksums.json").length()<=MAX_TOTAL)
        ZipOutputStream(output.buffered()).use{zip->
            zip.setLevel(0)
            (files+("checksums.json" to s.file("checksums.json"))).forEach{(p,f)->zip.putNextEntry(ZipEntry(p));f.inputStream().use{it.copyTo(zip)};zip.closeEntry()}
        }
    }
    fun validate(s:PortableSession){
        require(s.manifest.get("formatVersion") in setOf(1,2)&&s.manifest.get("revision") is Int&&s.revision>=1&&s.revision<1000000)
        s.id;iso(s.manifest.text("createdAt"));require(sha(s.hash)==s.contentHash())
        require(s.title==s.manifest.text("title"))
        require(s.manifest.text("lifecycle") in setOf("ACTIVE","ARCHIVED","ANNULLED"))
        require(!s.manifest.getBoolean("sent")||s.ready)
        require(s.parties.size<=500&&s.parties.map{it.id("id")}.distinct().size==s.parties.size)
        s.parties.forEach{p->require(p.text("name").isNotBlank()&&p.text("name").length<=300);val role=PartyRole.valueOf(p.text("role"));require(p.text("customRole").length<=300&&(role!=PartyRole.CUSTOM||p.text("customRole").isNotBlank()))}
        require(!s.ready||s.parties.isNotEmpty())
        require(s.signed.isEmpty()||s.ready)
        require(s.manifest.get("ready") is Boolean && s.manifest.get("sent") is Boolean)
        require(s.signed.map{it.id("participantId")}.distinct().size==s.signed.size&&s.signed.map{it.id("id")}.distinct().size==s.signed.size)
        val refs=mutableSetOf<String>();val assetHashes=mutableMapOf<String,String>()
        fun verified(path:String,hash:String){val f=s.file(path);require(f.isFile&&assetHashes.getOrPut(path){Canonical.hash(f)}==hash)}
        val after=s.current;val before=s.baseline
        val allPhotos=listOfNotNull(after,before).flatMap{it.allPhotos()}
        // Older clients must reject extensions instead of signing a partial rendering.
        val extended=listOfNotNull(s.document.getJSONObject("inspection"),s.document.optJSONObject("baseline")).any{j->j.getJSONArray("records").objects().any{it.has("inventory")||it.has("photos")}}
        require(!extended||s.manifest.getInt("formatVersion")==2)
        val roomPhotos=listOfNotNull(after,before).flatMap{it.rooms}.flatMap{it.items}.flatMap{it.photos}
        val linked=s.annotations.filter{it.has("photoId")}
        require(linked.map{it.id("photoId")}.distinct().size==linked.size)
        linked.forEach{a->
            val photo=roomPhotos.single{it.id==a.id("photoId")}
            require(a.text("sourceSha256")==photo.sha256)
            require(MarkCodec.decode(a.getJSONArray("marks")).isNotEmpty())
            val f=s.file(a.text("path"));val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(f.path,bounds)
            require(bounds.outMimeType=="image/png"&&bounds.outWidth in 1..2400&&bounds.outHeight in 1..2400)
        }
        require(before==null||before.inspection.propertyId==after.inspection.propertyId)
        allPhotos.forEach{p->
            if(refs.add(p.original)){
                verified(p.original,p.sha256)
                // A matching checksum alone does not make an asset a viewable photo.
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeFile(s.file(p.original).path,bounds)
                require(bounds.outWidth in 1..30000&&bounds.outHeight in 1..30000){"Invalid photo"}
            }else verified(p.original,p.sha256)
        }
        // Optional interoperable attachments and annotated images are immutable referenced assets.
        listOf("attachments","annotations").forEach{key->s.document.getJSONArray(key).objects().forEach{a->
            val path=a.text("path");val hash=sha(a.text("sha256"));require(path=="$key/$hash."+(if(key=="attachments")"bin" else "img"))
            refs.add(path);verified(path,hash)
        }}
        s.document.getJSONArray("history").objects().forEach{e->e.id("id");iso(e.text("at"));e.text("action");e.nullString("parentSha256")?.let(::sha)}
        s.signed.forEach{d->
            s.party(d.id("participantId"));require(d.id("documentId")==s.id&&d.getInt("revision")==s.revision&&d.text("contentSha256")==s.hash)
            iso(d.text("at"));require(d.get("acknowledged") is Boolean&&d.get("revision") is Int)
            when(d.text("decision")){
                "SIGN"->{require(d.getBoolean("acknowledged")&&d.text("reason").isEmpty());val path=d.text("path");require(path=="signatures/"+d.id("id")+".png")
                    refs.add(path);val f=s.file(path);require(f.isFile&&f.length()<=4*1024*1024&&Canonical.hash(f)==sha(d.text("sha256")))
                    val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(f.path,bounds);require(bounds.outMimeType=="image/png"&&bounds.outWidth in 1..2000&&bounds.outHeight in 1..1000)
                }
                "REJECT"->require(!d.getBoolean("acknowledged")&&d.text("reason").isNotBlank()&&d.text("reason").length<=10000&&d.isNull("path")&&d.isNull("sha256"))
                else->error("Unsupported decision")
            }
        }
        s.stage.walkTopDown().filter{it.isFile}.forEach{f->val path=f.relativeTo(s.stage).invariantSeparatorsPath
            require(allowed(path))
            if(path.startsWith("reports/"))require(path=="reports/"+Canonical.hash(f)+".pdf")
            else if(path !in roots)require(path in refs){"Unreferenced asset"}
        }
    }
}
