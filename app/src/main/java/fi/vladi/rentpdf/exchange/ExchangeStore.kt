package fi.vladi.rentpdf.exchange

import android.content.Context
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.media.PhotoStore
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipFile

data class StoredDocument(val slot:String,val title:String,val documentId:String,val revision:Int,val hash:String,val isLease:Boolean=false,val partyNames:List<String> = emptyList())
sealed interface ImportResult{
    data class Accepted(val slot:String):ImportResult
    data class Conflict(val incoming:PortableSession,val existing:List<StoredDocument>):ImportResult
}
class ExchangeStore(context:Context){
    private val dir=File(context.filesDir,"exchange").apply{check(isDirectory||mkdirs())}
    private val cache=File(context.cacheDir,"exchange-stage").apply{check(isDirectory||mkdirs())}
    private val outgoing=File(context.cacheDir,"exchange-out").apply{check(isDirectory||mkdirs())}
    private val devices=DeviceBindings(context)
    // System choosers may read asynchronously. Share a frozen copy, not a mutable saved slot.
    fun markShared(slot:String){
        val s=open(slot)
        try{if(!s.closed&&s.ready&&!s.manifest.getBoolean("sent")){s.shared();save(slot,s)}}finally{s.close()}
    }
    /** Each export is an immutable new cache file, with a friendly basename. */
    fun shareCopy(slot:String,name:String,recipient:String?=null,password:String?=null):File{
        require(name.endsWith(".rentpdf")&&name==File(name).name&&name.length<=200)
        val folder=File(outgoing,newId()).apply{check(mkdir())}
        val out=File(folder,name)
        val s=open(slot)
        try{
            s.directTo(recipient)
            if(!s.closed&&s.ready)s.shared()
            if(password==null)out.outputStream().use{Container.write(s,it)}
            else{
                val plain=File(folder,"temporary.zip")
                try{plain.outputStream().use{Container.write(s,it)}
                    require(plain.length()<=Envelope.ENCRYPTED_LIMIT)
                    plain.inputStream().use{input->out.outputStream().use{Envelope.encrypt(input,it,password)}}
                }finally{plain.delete()}
            }
            return out
        }catch(t:Throwable){folder.deleteRecursively();throw t}
        finally{s.close()}
    }
    fun attachmentCopy(session:PortableSession,a:JSONObject):File{
        val suffix=if(a.optString("mimeType")=="application/pdf")".pdf" else ".bin"
        return session.file(a.text("path")).copyTo(File(outgoing,"Attachment-"+newId()+suffix))
    }
    private fun stage()=File(cache,newId()).apply{check(mkdir())}
    fun saved(slot:String):File{require(isUuid(slot));return File(dir,"$slot.rentpdf")}
    fun list():List<StoredDocument> = dir.listFiles().orEmpty().filter{it.extension=="rentpdf"&&isUuid(it.nameWithoutExtension)}.mapNotNull{f->
        runCatching{ZipFile(f).use{zip->
            val entry=zip.getEntry("manifest.json");require(entry.size in 2..Canonical.MAX_JSON)
            val m=JSONObject(zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use{it.readText()})
            fun read(name:String):JSONObject{
                val e=zip.getEntry(name);require(e.size in 2..Canonical.MAX_JSON)
                return JSONObject(zip.getInputStream(e).bufferedReader(Charsets.UTF_8).use{it.readText()})
            }
            val people=read("participants.json").getJSONArray("participants").objects()
            val decisions=read("signatures.json").getJSONArray("decisions").objects()
            val recipient=m.nullString("recipientId")
            val relevant=people.filter{p->p.id("id")==recipient||decisions.any{it.id("participantId")==p.id("id")}}.ifEmpty{people}
            StoredDocument(f.nameWithoutExtension,m.text("title"),m.id("documentId"),m.getInt("revision"),sha(m.text("contentSha256")),m.optString("documentType")=="LEASE",relevant.map{it.text("name")})
        }}.getOrNull()
    }.sortedWith(compareByDescending<StoredDocument>{saved(it.slot).lastModified()}.thenBy{it.slot})
    fun open(slot:String):PortableSession=saved(slot).inputStream().use{Container.extract(it,stage())}.let{attach(it)}
    private fun attach(s:PortableSession):PortableSession{
        try{
            val binding=devices.forDocument(s.id)
            s.useDevice(binding)
            s.localDecision?.let{if(binding.participant()==null)binding.claim(it.id("participantId"))}
            return s
        }catch(t:Throwable){s.close();throw t}
    }
    fun save(slot:String,s:PortableSession){
        val dest=saved(slot);val tmp=File.createTempFile("write-",".tmp",dir)
        try{
            tmp.outputStream().use{Container.write(s,it)}
            // Sync the completed ZIP before atomic replacement; never truncate the existing copy.
            java.io.RandomAccessFile(tmp,"rw").use{it.fd.sync()}
            Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
        }finally{tmp.delete()}
    }
    fun create(after:InspectionDetails,before:InspectionDetails?,photos:PhotoStore):String=createDocument(after,before,photos,null)
    fun createLease(property:Property,terms:LeaseTerms,entitlement:Entitlement,photos:PhotoStore):String{
        check(entitlement.permits(Feature.LEASE_BUILDER));require(terms.valid()&&property.address.isNotBlank())
        val i=Inspection(propertyId=property.id,kind=CheckKind.CUSTOM.name,propertyName=property.name,address=property.address,owner=property.owner,tenant=property.tenant,observedDate=DateOnly.today().toString())
        return createDocument(InspectionDetails(i,emptyList(),emptyList(),emptyList()),null,photos,terms)
    }
    private fun createDocument(after:InspectionDetails,before:InspectionDetails?,photos:PhotoStore,lease:LeaseTerms?):String {
        val root=stage()
        try{
            val m=obj("formatVersion" to 3,"documentId" to newId(),"revision" to 1,"contentSha256" to "",
                "createdAt" to nowIso(),"title" to after.inspection.propertyName,"ready" to false,"sent" to false,"lifecycle" to "ACTIVE")
            val annotations=mutableListOf<JSONObject>()
            val current=Snapshot.encode(after,photos,root,annotations)
            val baseline=before?.let{Snapshot.encode(it,photos,root,annotations)}
            val document=obj("inspection" to current,"baseline" to baseline,
                "attachments" to arr(emptyList<Any>()),"annotations" to arr(annotations),
                "history" to arr(listOf(obj("id" to newId(),"at" to nowIso(),"action" to "CREATE","parentSha256" to null))),
                "signingPolicy" to "ONE_DEVICE_PER_PARTICIPANT")
            lease?.let{document.put("leaseAgreement",it.json())}
            val people=mutableListOf<JSONObject>()
            val i=after.inspection
            if(i.owner.isNotBlank())people.add(obj("id" to newId(),"name" to i.owner,"role" to "OWNER","customRole" to ""))
            if(i.tenant.isNotBlank())people.add(obj("id" to newId(),"name" to i.tenant,"role" to "TENANT","customRole" to ""))
            val s=PortableSession(root,m,document,obj("participants" to arr(people)),obj("decisions" to arr(emptyList<Any>())))
            val slot=newId();save(slot,s);return slot
        }finally{root.deleteRecursively()}
    }
    fun import(input:InputStream,password:String?=null):ImportResult{
        val temp=File.createTempFile("decoded-",".zip", cache)
        val incoming=try{Envelope.decode(input,password,temp).use{attach(Container.extract(it,stage()))}}finally{temp.delete()}
        try{
            val same=list().filter{it.documentId==incoming.id}
            if(same.isEmpty())return ImportResult.Accepted(keep(incoming))
            // A reimport must add to the exact matching copy, never silently replace a sibling.
            val matching=same.filter{it.revision==incoming.revision&&it.hash==incoming.hash}
            if(matching.size==1){
                val local=open(matching.single().slot)
                try{
                    try{local.merge(incoming)}catch(_:ExchangeConflict){return ImportResult.Conflict(incoming,same)}
                    save(matching.single().slot,local);incoming.close();return ImportResult.Accepted(matching.single().slot)
                }finally{local.close()}
            }
            return ImportResult.Conflict(incoming,same)
        }catch(e:Throwable){incoming.close();throw e}
    }
    fun keep(s:PortableSession):String{
        val slot=newId()
        try{save(slot,s);return slot}finally{s.close()}
    }
    fun newRevision(slot:String):String{
        val s=open(slot)
        try{
            s.revise();return keep(s)
        }finally{s.close()}
    }
}
