package fi.vladi.rentpdf.pdf

import fi.vladi.rentpdf.data.*

enum class ReportKind { FULL, CONDITION, INVENTORY, KEYS, DAMAGE, CUSTOM }

fun reportRooms(details:InspectionDetails,kind:ReportKind):List<RoomItems> = when(kind){
    ReportKind.INVENTORY,ReportKind.KEYS->emptyList()
    ReportKind.DAMAGE->details.rooms.map{r->r.copy(items=r.items.filter{it.item.condition in setOf(Condition.DAMAGED.name,Condition.BROKEN.name)||it.item.needsRepair||it.item.damageSize.isNotBlank()})}.filter{it.items.isNotEmpty()}
    else->details.rooms
}
fun reportRecords(details:InspectionDetails,kind:ReportKind):List<HandoverRecord> = when(kind){
    ReportKind.INVENTORY->details.records.filter{it.category==RecordKind.INVENTORY.name}
    ReportKind.KEYS->details.records.filter{it.category==RecordKind.KEY.name}
    ReportKind.CONDITION,ReportKind.DAMAGE->emptyList()
    else->details.records
}
/** Tarkastus photo-grid convention; comparison pages always preserve pairs. */
data class PhotoGrid(val columns:Int,val rows:Int){
    val capacity:Int get()=columns*rows
    companion object{
        fun forCount(count:Int,comparison:Boolean=false):PhotoGrid{
            require(count in listOf(2,4,6,9,12))
            if(comparison)return PhotoGrid(2,count/2)
            return when(count){2->PhotoGrid(1,2);4->PhotoGrid(2,2);6->PhotoGrid(2,3);9->PhotoGrid(3,3);else->PhotoGrid(3,4)}
        }
    }
}

/** Presentation-only helpers: capture dates and digests are never printed in photo captions. */
internal fun photoPresentationDetail(photo:Photo,annotatedLabel:String):String =
    if(photo.annotation!=null)annotatedLabel else ""
internal fun numberedPhotoReference(number:Int,photosLabel:String,detail:String):String =
    listOf("$photosLabel $number",detail).filter{it.isNotBlank()}.joinToString(" · ")
