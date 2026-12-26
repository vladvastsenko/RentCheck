package fi.vladi.rentpdf.data

import androidx.room.*
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

enum class CheckKind { MOVE_IN, MOVE_OUT, PERIODIC, AFTER_RENOVATION, KEYS, CUSTOM }
enum class Condition { NEW, EXCELLENT, GOOD, FAIR, WORN, DAMAGED, BROKEN, UNCHECKED, NA }
enum class RoomKind { ENTRY, KITCHEN, LIVING, BEDROOM, BATH, WC, BALCONY, TERRACE, STORAGE, GARAGE, BASEMENT, OTHER }
enum class ElementKind { FLOOR, WALLS, CEILING, DOORS, WINDOWS, LIGHTING, ELECTRICAL, HEATING, VENTILATION, PLUMBING, FURNITURE, APPLIANCES, CLEANLINESS, OTHER }

@Entity(tableName = "properties")
data class Property(
    @PrimaryKey val id: String = newId(),
    val name: String, val address: String = "", val type: String = "", val area: String = "",
    val owner: String = "", val tenant: String = "", val contact: String = "",
    val leaseStart: String = "", val leaseEnd: String = "", val deposit: String = "", val currency: String = "EUR"
)
@Entity(tableName = "rooms", foreignKeys = [ForeignKey(entity=Property::class, parentColumns=["id"], childColumns=["propertyId"], onDelete=ForeignKey.CASCADE)], indices=[Index("propertyId")])
data class RoomSpec(@PrimaryKey val id: String = newId(), val propertyId: String, val kind: String, val name: String = "")

@Entity(tableName = "inspections", foreignKeys=[ForeignKey(entity=Property::class,parentColumns=["id"],childColumns=["propertyId"],onDelete=ForeignKey.RESTRICT)], indices=[Index("propertyId"),Index("baselineId")])
data class Inspection(
    @PrimaryKey val id: String = newId(),
    val propertyId: String, val kind: String, val baselineId: String? = null,
    val propertyName: String, val address: String, val owner: String, val tenant: String,
    val createdAt: Long = System.currentTimeMillis(), val completedAt: Long? = null,
    val revisionOf: String? = null, @ColumnInfo(defaultValue="1") val revision: Int = 1,
    @ColumnInfo(defaultValue="''") val observedDate:String = "",
    val layoutTemplateId:String? = null
)
@Entity(tableName="inspection_rooms", foreignKeys=[ForeignKey(entity=Inspection::class,parentColumns=["id"],childColumns=["inspectionId"],onDelete=ForeignKey.CASCADE)], indices=[Index("inspectionId"),Index(value=["inspectionId","sourceId"],unique=true)])
data class InspectionRoom(@PrimaryKey val id: String = newId(), val inspectionId: String, val sourceId: String, val kind: String, val name: String = "")
@Entity(tableName="items", foreignKeys=[ForeignKey(entity=InspectionRoom::class,parentColumns=["id"],childColumns=["roomId"],onDelete=ForeignKey.CASCADE)],indices=[Index("roomId"),Index(value=["roomId","logicalId"],unique=true)])
data class Item(
    @PrimaryKey val id: String = newId(), val roomId: String, val logicalId: String,
    val kind: String, val name: String = "", val condition: String = Condition.UNCHECKED.name,
    val comment: String = "", val damageSize: String = "", val needsRepair: Boolean = false,
    val repairCost: String = "", val repairDue: String = "", val repairStatus: String = ""
)
@Entity(tableName="photos",foreignKeys=[ForeignKey(entity=Item::class,parentColumns=["id"],childColumns=["itemId"],onDelete=ForeignKey.CASCADE)],indices=[Index("itemId")])
data class Photo(@PrimaryKey val id: String = newId(), val itemId: String, val original: String, val preview: String, val createdAt: Long = System.currentTimeMillis(), @ColumnInfo(defaultValue="''") val sha256: String = "", val capturedAt: String? = null, val annotation: String? = null, @ColumnInfo(defaultValue="''") val annotationSha256: String = "", @ColumnInfo(defaultValue="''") val marks: String = "")
val Photo.displayFile:String get()=annotation?:preview

enum class RecordKind { KEY, METER, INVENTORY }
enum class InventoryKind { FURNITURE, APPLIANCES, ELECTRONICS, DISHES, DECOR, TOOLS, OTHER }
val inventoryFields=listOf("inventoryKind","manufacturer","model","serialNumber","barcode","estimatedValue","valueCurrency")

@Entity(tableName="handover",foreignKeys=[ForeignKey(entity=Inspection::class,parentColumns=["id"],childColumns=["inspectionId"],onDelete=ForeignKey.CASCADE)],indices=[Index("inspectionId"),Index(value=["inspectionId","logicalId"],unique=true),Index(value=["inspectionId","id"],unique=true)])
data class HandoverRecord(@PrimaryKey val id:String=newId(),val inspectionId:String,val logicalId:String=newId(),val category:String,val label:String,val identifier:String="",val issued:String="",val returned:String="",val reading:String="",val unit:String="",val quantity:String="",val condition:String=Condition.UNCHECKED.name,val note:String="",@ColumnInfo(defaultValue="''") val recordDate:String="",
    @ColumnInfo(defaultValue="''") val inventoryKind:String="", @ColumnInfo(defaultValue="''") val manufacturer:String="",
    @ColumnInfo(defaultValue="''") val model:String="", @ColumnInfo(defaultValue="''") val serialNumber:String="",
    @ColumnInfo(defaultValue="''") val barcode:String="", @ColumnInfo(defaultValue="''") val estimatedValue:String="",
    @ColumnInfo(defaultValue="''") val valueCurrency:String="")
/** Same original/preview and integrity representation as room photos, but owned by a handover record. */
@Entity(tableName="record_photos",foreignKeys=[ForeignKey(entity=HandoverRecord::class,parentColumns=["inspectionId","id"],childColumns=["inspectionId","recordId"],onDelete=ForeignKey.CASCADE)],indices=[Index(value=["inspectionId","recordId"])])
data class RecordPhoto(@PrimaryKey val id:String=newId(),val inspectionId:String,val recordId:String,val original:String,val preview:String,val createdAt:Long,val sha256:String,val capturedAt:String?=null){
    fun asPhoto()=Photo(id,recordId,original,preview,createdAt,sha256,capturedAt)
    companion object{fun from(inspectionId:String,photo:Photo)=RecordPhoto(photo.id,inspectionId,photo.itemId,photo.original,photo.preview,photo.createdAt,photo.sha256,photo.capturedAt)}
}
fun HandoverRecord.inventoryValues()=listOf(inventoryKind,manufacturer,model,serialNumber,barcode,estimatedValue,valueCurrency)
fun HandoverRecord.validInventory():Boolean{
    if(category!=RecordKind.INVENTORY.name)return inventoryValues().all{it.isBlank()}
    return (inventoryKind.isEmpty()||inventoryKind in InventoryKind.entries.map{it.name}) &&
        listOf(manufacturer,model,serialNumber).all{it.length<=300} && barcode.length<=4096 &&
        (estimatedValue.isBlank()||estimatedValue.length<=40&&estimatedValue.matches(Regex("[0-9]+([.,][0-9]{1,8})?"))&&estimatedValue.replace(',','.').toBigDecimalOrNull()?.let{it.signum()>=0&&it.scale()<=8&&it.precision()<=32}==true) &&
        (valueCurrency.isBlank()||valueCurrency.matches(Regex("[A-Z]{3}"))) &&
        (estimatedValue.isBlank()||valueCurrency.isNotBlank())
}
@Entity(tableName="signatures",foreignKeys=[ForeignKey(entity=Inspection::class,parentColumns=["id"],childColumns=["inspectionId"],onDelete=ForeignKey.CASCADE)],indices=[Index("inspectionId")])
data class Signature(@PrimaryKey val id:String=newId(),val inspectionId:String,val name:String,val role:String,val strokes:String,val signedAt:Long=System.currentTimeMillis())

data class RecordPair(val before:HandoverRecord?,val after:HandoverRecord?)
/** First pair stored identities; then pair exact, unique semantic keys only.
 * Repeated names/keys are never guessed. Preserve the order of the first list. */
private fun <T> matchPairs(before:List<T>,after:List<T>,identity:(T)->String,key:(T)->List<String>?):List<Pair<T?,T?>> {
    val leftKeys=before.map(key).filterNotNull().groupingBy{it}.eachCount()
    val rightKeys=after.map(key).filterNotNull().groupingBy{it}.eachCount()
    val available=after.indices.toMutableSet()
    val matches=mutableMapOf<Int,Int>()
    before.forEachIndexed{i,v->
        val candidates=available.filter{identity(after[it])==identity(v)}
        if(candidates.size==1){matches[i]=candidates.single();available.remove(candidates.single())}
    }
    before.forEachIndexed{i,v->
        if(i !in matches){
            val k=key(v)
            if(k!=null&&leftKeys[k]==1&&rightKeys[k]==1){
                val j=available.singleOrNull{key(after[it])==k}
                if(j!=null){matches[i]=j;available.remove(j)}
            }
        }
    }
    return before.mapIndexed{i,v->v to matches[i]?.let{after[it]}}+available.map{null to after[it]}
}
private fun normalized(value:String)=value.trim().replace(Regex("\\s+")," ").lowercase(java.util.Locale.ROOT)
fun compareRecords(before:List<HandoverRecord>,after:List<HandoverRecord>):List<RecordPair>{
    return matchPairs(before,after,{it.category+"|"+it.logicalId}){r->
        // Meter numbers are evidence; never infer consumption from an unnamed meter.
        val id=normalized(r.identifier)
        if(r.category==RecordKind.METER.name){
            r.identifier.trim().takeIf{it.isNotBlank()}?.let{listOf(r.category,it)}
        }else if(r.category==RecordKind.INVENTORY.name&&r.serialNumber.isNotBlank()){
            listOf(r.category,normalized(r.manufacturer),normalized(r.model),normalized(r.serialNumber))
        }else normalized(r.label).takeIf{it.isNotBlank()}?.let{listOf(r.category,it,id)}
    }.map{RecordPair(it.first,it.second)}
}
fun recordChange(before:HandoverRecord?,after:HandoverRecord?):Change{
    val status=classify(before?.condition,after?.condition)
    return if(status==Change.SAME&&before!=null&&after!=null&&(before.quantity!=after.quantity||before.note!=after.note||before.inventoryValues()!=after.inventoryValues()||before.label!=after.label||before.identifier!=after.identifier))Change.CHANGED else status
}
fun meterDifference(before:HandoverRecord?,after:HandoverRecord?):String? {
    if(before==null || after==null || before.category!=RecordKind.METER.name || after.category!=RecordKind.METER.name || before.unit.trim().lowercase()!=after.unit.trim().lowercase() || before.identifier.trim()!=after.identifier.trim())return null
    val a=before.reading.trim().replace(',','.').toBigDecimalOrNull()?:return null
    val b=after.reading.trim().replace(',','.').toBigDecimalOrNull()?:return null
    return b.subtract(a).stripTrailingZeros().toPlainString()
}

data class ItemPhotos(@Embedded val item: Item, @Relation(parentColumn="id",entityColumn="itemId") val photos: List<Photo>)
data class RoomItems(@Embedded val room: InspectionRoom,@Relation(entity=Item::class,parentColumn="id",entityColumn="roomId") val items: List<ItemPhotos>)
data class InspectionDetails(@Embedded val inspection: Inspection,@Relation(entity=InspectionRoom::class,parentColumn="id",entityColumn="inspectionId") val rooms: List<RoomItems>, @Relation(parentColumn="id",entityColumn="inspectionId") val records:List<HandoverRecord>, @Relation(parentColumn="id",entityColumn="inspectionId") val signatures:List<Signature>,
    @Relation(parentColumn="id",entityColumn="inspectionId") val recordPhotos:List<RecordPhoto> = emptyList()){
    fun photosFor(recordId:String)=recordPhotos.filter{it.recordId==recordId}.map{it.asPhoto()}
    fun allPhotos()=rooms.flatMap{it.items}.flatMap{it.photos}+recordPhotos.map{it.asPhoto()}
    fun hasExtendedRecords()=recordPhotos.isNotEmpty()||records.any{it.inventoryValues().any(String::isNotBlank)}
}

fun template(kind: RoomKind): List<ElementKind> {
    val common = listOf(ElementKind.FLOOR,ElementKind.WALLS,ElementKind.CEILING,ElementKind.DOORS,ElementKind.LIGHTING,ElementKind.CLEANLINESS)
    val interior = listOf(ElementKind.WINDOWS, ElementKind.ELECTRICAL,ElementKind.HEATING,ElementKind.VENTILATION)
    return (common + when(kind) {
        RoomKind.KITCHEN -> interior + listOf(ElementKind.PLUMBING,ElementKind.FURNITURE,ElementKind.APPLIANCES)
        RoomKind.BATH,RoomKind.WC -> interior + listOf(ElementKind.PLUMBING,ElementKind.FURNITURE)
        RoomKind.LIVING,RoomKind.BEDROOM,RoomKind.ENTRY -> interior + ElementKind.FURNITURE
        RoomKind.BALCONY,RoomKind.TERRACE -> listOf(ElementKind.ELECTRICAL,ElementKind.FURNITURE)
        else -> interior
    }).distinct()
}

enum class Change { NEW_DAMAGE, EXISTING_DAMAGE, RESOLVED, CHANGED, SAME, NOT_COMPARABLE, ADDED, REMOVED }
fun classify(before: String?, after: String?): Change {
    if(before == null) return Change.ADDED
    if(after == null) return Change.REMOVED
    val known = Condition.entries.map { it.name }.toSet()
    if(before !in known || after !in known) return Change.NOT_COMPARABLE
    val unknown = setOf(Condition.UNCHECKED.name,Condition.NA.name)
    if(before in unknown || after in unknown) return Change.NOT_COMPARABLE
    val damage = setOf(Condition.DAMAGED.name,Condition.BROKEN.name)
    return when {
        before !in damage && after in damage -> Change.NEW_DAMAGE
        before in damage && after in damage -> Change.EXISTING_DAMAGE
        before in damage && after !in damage -> Change.RESOLVED
        before == after -> Change.SAME
        else -> Change.CHANGED
    }
}
data class Comparison(val room: InspectionRoom, val before: ItemPhotos?, val after: ItemPhotos?, val change: Change)
fun compare(before: InspectionDetails,after: InspectionDetails): List<Comparison> {
    require(before.inspection.propertyId == after.inspection.propertyId)
    return matchPairs(before.rooms,after.rooms,{it.room.sourceId}){listOf(it.room.kind,normalized(it.room.name))}.flatMap { (old,now) ->
        matchPairs(old?.items.orEmpty(),now?.items.orEmpty(),{it.item.logicalId}){listOf(it.item.kind,normalized(it.item.name))}.map { (left,right) ->
            val status=classify(left?.item?.condition,right?.item?.condition)
            val observedChange=if(status==Change.SAME&&left!=null&&right!=null&&(left.item.comment!=right.item.comment||left.item.damageSize!=right.item.damageSize||left.item.needsRepair!=right.item.needsRepair||left.item.repairCost!=right.item.repairCost||left.item.repairDue!=right.item.repairDue||left.item.repairStatus!=right.item.repairStatus))Change.CHANGED else status
            Comparison(requireNotNull(now?.room ?: old?.room),left,right,observedChange)
        }
    }
}

enum class EventKind { INSPECTION, KEYS, REPAIR, MAINTENANCE, CUSTOM }
@Entity(tableName="calendar_events",foreignKeys=[ForeignKey(entity=Property::class,parentColumns=["id"],childColumns=["propertyId"],onDelete=ForeignKey.SET_NULL)],indices=[Index("propertyId"),Index("date")])
data class CalendarEvent(@PrimaryKey val id:String=newId(),val propertyId:String?,val kind:String,
    val title:String,val date:String,val note:String="",val done:Boolean=false)
@Entity(tableName="imported_documents",foreignKeys=[ForeignKey(entity=Property::class,parentColumns=["id"],childColumns=["propertyId"],onDelete=ForeignKey.SET_NULL)],indices=[Index("propertyId")])
data class ImportedDocument(@PrimaryKey val id:String=newId(),val propertyId:String?,val name:String,
    val mime:String,val size:Long,val sha256:String,val addedAt:Long=System.currentTimeMillis())

data class RepairDate(val id:String,val inspectionId:String,val propertyId:String,val propertyName:String,val date:String,val itemName:String,val itemKind:String)
data class CalendarRecordDate(val id:String,val inspectionId:String,val propertyId:String,val propertyName:String,val date:String,val label:String,val category:String)
