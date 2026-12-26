package fi.vladi.rentpdf.exchange

import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.media.PhotoStore
import fi.vladi.rentpdf.media.MarkCodec
import org.json.JSONObject
import java.io.File
import java.time.Instant

/** Portable field names and identifiers, not a Room export. */
object Snapshot {
    fun encode(d:InspectionDetails,store:PhotoStore,stage:File,annotations:MutableList<JSONObject>):JSONObject {
        val i=d.inspection
        return obj("id" to i.id,"propertyId" to i.propertyId,"kind" to i.kind,"propertyName" to i.propertyName,
            "address" to i.address,"owner" to i.owner,"tenant" to i.tenant,
            "createdAt" to Instant.ofEpochMilli(i.createdAt).toString(),
            "rooms" to arr(d.rooms.map{r->obj("id" to r.room.id,"sourceId" to r.room.sourceId,"kind" to r.room.kind,"name" to r.room.name,
                "items" to arr(r.items.map{entry->val t=entry.item
                    obj("id" to t.id,"logicalId" to t.logicalId,"kind" to t.kind,"name" to t.name,"condition" to t.condition,
                        "comment" to t.comment,"damageSize" to t.damageSize,"needsRepair" to t.needsRepair,"repairCost" to t.repairCost,
                        "repairDue" to t.repairDue,"repairStatus" to t.repairStatus,"photos" to arr(entry.photos.map{p->
                            encodePhoto(p,store,stage,annotations)
                        }))
                }))
            }),"records" to arr(d.records.map{r->obj("id" to r.id,"logicalId" to r.logicalId,"category" to r.category,
                "label" to r.label,"identifier" to r.identifier,"issued" to r.issued,"returned" to r.returned,
                "reading" to r.reading,"unit" to r.unit,"quantity" to r.quantity,"condition" to r.condition,"note" to r.note).apply{
                    if(r.recordDate.isNotEmpty()){require(DateOnly.valid(r.recordDate));put("recordDate",r.recordDate)}
                    require(r.validInventory())
                    if(r.inventoryValues().any(String::isNotBlank))put("inventory",obj(*inventoryFields.zip(r.inventoryValues()).map{(k,v)->k to v}.toTypedArray()))
                    val photos=d.photosFor(r.id)
                    if(photos.isNotEmpty())put("photos",arr(photos.map{encodePhoto(it,store,stage,annotations)}))
                }})).apply{if(i.observedDate.isNotEmpty()){require(DateOnly.valid(i.observedDate));put("observedDate",i.observedDate)}}
    }
    private fun encodePhoto(p:Photo,store:PhotoStore,stage:File,annotations:MutableList<JSONObject>):JSONObject{
val f=store.file(p.original);val hash=Canonical.hash(f)
                            require(p.sha256.isBlank()||p.sha256==hash){"Original changed"}
                            val path="photos/$hash.img";val dest=File(stage,path);dest.parentFile!!.mkdirs()
                            if(!dest.exists())f.copyTo(dest)
                            p.annotation?.let{name->
                                val edited=store.file(name);val digest=Canonical.hash(edited);require(digest==p.annotationSha256)
                                val marks=MarkCodec.decode(p.marks);require(marks.isNotEmpty())
                                val aPath="annotations/$digest.img";val asset=File(stage,aPath);asset.parentFile!!.mkdirs()
                                if(!asset.exists())edited.copyTo(asset)
                                annotations.add(obj("photoId" to p.id,"sourceSha256" to hash,"path" to aPath,"sha256" to digest,"marks" to MarkCodec.encode(marks)))
                            }
                            return obj("id" to p.id,"path" to path,"sha256" to hash,"addedAt" to Instant.ofEpochMilli(p.createdAt).toString(),"captureMetadata" to p.capturedAt)
    }
    fun decode(j:JSONObject,baselineId:String?=null,revision:Int=1):InspectionDetails {
        val i=Inspection(id=j.id("id"),propertyId=j.id("propertyId"),kind=CheckKind.valueOf(j.text("kind")).name,
            baselineId=baselineId,propertyName=j.text("propertyName"),address=j.text("address"),owner=j.text("owner"),
            tenant=j.text("tenant"),createdAt=Instant.parse(iso(j.text("createdAt"))).toEpochMilli(),revision=revision,observedDate=optionalDate(j,"observedDate"))
        require(i.propertyName.isNotBlank())
        val rooms=j.getJSONArray("rooms").objects().map{r->
            val room=InspectionRoom(id=r.id("id"),inspectionId=i.id,sourceId=r.id("sourceId"),kind=RoomKind.valueOf(r.text("kind")).name,name=r.text("name"))
            val items=r.getJSONArray("items").objects().map{t->
                val item=Item(id=t.id("id"),roomId=room.id,logicalId=t.text("logicalId"),kind=ElementKind.valueOf(t.text("kind")).name,
                    name=t.text("name"),condition=Condition.valueOf(t.text("condition")).name,comment=t.text("comment"),damageSize=t.text("damageSize"),
                    needsRepair=t.getBoolean("needsRepair"),repairCost=t.text("repairCost"),repairDue=t.text("repairDue"),repairStatus=t.text("repairStatus"))
                ItemPhotos(item,t.getJSONArray("photos").objects().map{p->
                    val hash=sha(p.text("sha256"));require(p.text("path")=="photos/$hash.img")
                    Photo(id=p.id("id"),itemId=item.id,original=p.text("path"),preview=p.text("path"),createdAt=Instant.parse(iso(p.text("addedAt"))).toEpochMilli(),sha256=hash,capturedAt=p.nullString("captureMetadata"))
                }.also{require(it.map{p->p.id}.distinct().size==it.size)})
            }
            require(items.map{it.item.logicalId}.distinct().size==items.size)
            RoomItems(room,items)
        }
        require(rooms.map{it.room.sourceId}.distinct().size==rooms.size&&rooms.map{it.room.id}.distinct().size==rooms.size)
        val allItems=rooms.flatMap{it.items}
        require(allItems.map{it.item.id}.distinct().size==allItems.size)
        val allPhotos=allItems.flatMap{it.photos}
        require(allPhotos.map{it.id}.distinct().size==allPhotos.size)
        val recordPhotos=mutableListOf<RecordPhoto>()
        val records=j.getJSONArray("records").objects().map{r->
            val extra=if(r.has("inventory"))r.getJSONObject("inventory").also{require(it.keys().asSequence().toSet()==inventoryFields.toSet())}else null
            fun field(k:String)=extra?.text(k).orEmpty()
            val record=HandoverRecord(id=r.id("id"),inspectionId=i.id,logicalId=r.id("logicalId"),
                category=RecordKind.valueOf(r.text("category")).name,label=r.text("label"),identifier=r.text("identifier"),issued=r.text("issued"),
                returned=r.text("returned"),reading=r.text("reading"),unit=r.text("unit"),quantity=r.text("quantity"),
                condition=Condition.valueOf(r.text("condition")).name,note=r.text("note"),recordDate=optionalDate(r,"recordDate"),
                inventoryKind=field("inventoryKind"),manufacturer=field("manufacturer"),model=field("model"),serialNumber=field("serialNumber"),barcode=field("barcode"),estimatedValue=field("estimatedValue"),valueCurrency=field("valueCurrency"))
            require(record.validInventory()&&(extra==null||record.category==RecordKind.INVENTORY.name))
            if(r.has("photos"))r.getJSONArray("photos").objects().forEach{p->
                val hash=sha(p.text("sha256"));require(p.text("path")=="photos/$hash.img")
                recordPhotos+=RecordPhoto(p.id("id"),i.id,record.id,p.text("path"),p.text("path"),Instant.parse(iso(p.text("addedAt"))).toEpochMilli(),hash,p.nullString("captureMetadata"))
            }
            record
        }
        require(records.map{it.logicalId}.distinct().size==records.size&&records.map{it.id}.distinct().size==records.size)
        val photoIds=allPhotos.map{it.id}+recordPhotos.map{it.id}
        require(photoIds.distinct().size==photoIds.size)
        return InspectionDetails(i,rooms,records,emptyList(),recordPhotos)
    }
    fun withAnnotations(d:InspectionDetails,annotations:List<JSONObject>):InspectionDetails {
        val byPhoto=annotations.filter{it.has("photoId")}.associateBy{it.id("photoId")}
        return d.copy(rooms=d.rooms.map{r->r.copy(items=r.items.map{entry->entry.copy(photos=entry.photos.map{p->
            byPhoto[p.id]?.let{a->p.copy(annotation=a.text("path"),annotationSha256=a.text("sha256"),marks=a.getJSONArray("marks").toString())}?:p
        })})})
    }
    private fun optionalDate(j:JSONObject,key:String):String=if(!j.has(key))"" else j.text(key).also{require(it.isEmpty()||DateOnly.valid(it))}
    fun item(j:JSONObject,id:String):JSONObject=j.getJSONArray("rooms").objects().flatMap{it.getJSONArray("items").objects()}.single{it.id("id")==id}
}
