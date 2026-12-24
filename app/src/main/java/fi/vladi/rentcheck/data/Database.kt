package fi.vladi.rentcheck.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface RentDao {
    @Query("SELECT * FROM properties ORDER BY name") fun properties(): Flow<List<Property>>
    @Query("SELECT * FROM properties WHERE id=:id") suspend fun property(id:String):Property?
    @Upsert suspend fun saveProperty(value:Property)
    @Query("SELECT * FROM rooms WHERE propertyId=:id ORDER BY rowid") fun rooms(id:String):Flow<List<RoomSpec>>
    @Query("SELECT * FROM rooms WHERE propertyId=:id ORDER BY rowid") suspend fun roomList(id:String):List<RoomSpec>
    @Upsert suspend fun saveRoom(room:RoomSpec)
    @Delete suspend fun deleteRoom(room:RoomSpec)
    @Query("SELECT * FROM inspections ORDER BY createdAt DESC") fun inspections():Flow<List<Inspection>>
    @Query("SELECT * FROM inspections WHERE id=:id") suspend fun inspection(id:String):Inspection?
    @Transaction @Query("SELECT * FROM inspections WHERE id=:id") fun details(id:String):Flow<InspectionDetails?>
    @Transaction @Query("SELECT * FROM inspections WHERE id=:id") suspend fun load(id:String):InspectionDetails?
    @Insert suspend fun insertInspection(value:Inspection)
    @Insert suspend fun insertRoom(value:InspectionRoom)
    @Insert suspend fun insertItems(values:List<Item>)
    @Query("SELECT * FROM items WHERE id=:id") suspend fun item(id:String):Item?
    @Query("SELECT * FROM inspection_rooms WHERE id=:id") suspend fun inspectionRoom(id:String):InspectionRoom?
    @Update suspend fun updateItem(value:Item)
    @Delete suspend fun deleteItem(value:Item)
    @Insert suspend fun insertPhoto(value:Photo)
    @Query("SELECT * FROM photos WHERE itemId=:itemId") suspend fun itemPhotos(itemId:String):List<Photo>
    @Query("SELECT * FROM photos WHERE id=:id") suspend fun photo(id:String):Photo?
    @Delete suspend fun deletePhoto(value:Photo)
    @Query("UPDATE inspections SET completedAt=:time WHERE id=:id AND completedAt IS NULL") suspend fun complete(id:String,time:Long):Int
}
@Database(entities=[Property::class,RoomSpec::class,Inspection::class,InspectionRoom::class,Item::class,Photo::class],version=1,exportSchema=true)
abstract class RentDatabase: RoomDatabase() {
    abstract fun dao():RentDao
    companion object {
        @Volatile private var instance:RentDatabase?=null
        fun get(context:Context):RentDatabase = instance ?: synchronized(this){
            instance ?: Room.databaseBuilder(context.applicationContext,RentDatabase::class.java,"rentcheck.db").build().also{instance=it}
        }
    }
}
class Repository(private val db:RentDatabase) {
    val dao=db.dao()
    suspend fun start(propertyId:String,kind:CheckKind,baselineId:String?):String = db.withTransaction {
        val p=requireNotNull(dao.property(propertyId))
        val baseline=baselineId?.let { requireNotNull(dao.load(it)) }
        require(baseline==null || (kind==CheckKind.MOVE_OUT && baseline.inspection.kind==CheckKind.MOVE_IN.name && baseline.inspection.completedAt!=null && baseline.inspection.propertyId==p.id))
        val inspection=Inspection(propertyId=p.id,kind=kind.name,baselineId=baselineId,propertyName=p.name,address=p.address,owner=p.owner,tenant=p.tenant)
        val current=dao.roomList(p.id)
        require(current.isNotEmpty() || baseline?.rooms?.isNotEmpty()==true)
        dao.insertInspection(inspection)
        // Keep stable room and item identities; assessments and photos must be captured again.
        baseline?.rooms.orEmpty().forEach { old ->
            val room=old.room.copy(id=newId(),inspectionId=inspection.id)
            dao.insertRoom(room)
            dao.insertItems(old.items.map { it.item.copy(id=newId(),roomId=room.id,condition=Condition.UNCHECKED.name,comment="",damageSize="",needsRepair=false,repairCost="",repairDue="",repairStatus="") })
        }
        val existing=baseline?.rooms.orEmpty().map { it.room.sourceId }.toSet()
        current.filterNot { it.id in existing }.forEach { spec ->
            val room=InspectionRoom(inspectionId=inspection.id,sourceId=spec.id,kind=spec.kind,name=spec.name)
            dao.insertRoom(room)
            dao.insertItems(template(RoomKind.valueOf(spec.kind)).map { Item(roomId=room.id,logicalId=it.name,kind=it.name) })
        }
        inspection.id
    }
    private suspend fun requireDraft(roomId:String) {
        val room=requireNotNull(dao.inspectionRoom(roomId))
        check(requireNotNull(dao.inspection(room.inspectionId)).completedAt==null) { "Inspection is completed" }
    }
    suspend fun update(item:Item) = db.withTransaction {
        val current=requireNotNull(dao.item(item.id))
        requireDraft(current.roomId)
        require(item.roomId==current.roomId && item.logicalId==current.logicalId)
        dao.updateItem(item)
    }
    suspend fun addItem(roomId:String,name:String) = db.withTransaction {
        requireDraft(roomId); require(name.isNotBlank())
        dao.insertItems(listOf(Item(roomId=roomId,logicalId=newId(),kind=ElementKind.OTHER.name,name=name.trim())))
    }
    suspend fun removeItem(item:Item) = db.withTransaction {
        val current=requireNotNull(dao.item(item.id));requireDraft(current.roomId)
        val photos=dao.itemPhotos(current.id)
        dao.deleteItem(current)
        photos
    }
    suspend fun addPhoto(photo:Photo) = db.withTransaction {
        requireDraft(requireNotNull(dao.item(photo.itemId)).roomId)
        dao.insertPhoto(photo)
    }
    suspend fun removePhoto(photo:Photo) = db.withTransaction {
        val current=requireNotNull(dao.photo(photo.id));requireDraft(requireNotNull(dao.item(current.itemId)).roomId);dao.deletePhoto(current)
    }
    suspend fun finish(id:String) = db.withTransaction {
        val details=requireNotNull(dao.load(id))
        require(details.rooms.any { it.items.isNotEmpty() })
        check(dao.complete(id,System.currentTimeMillis())==1)
    }
}
