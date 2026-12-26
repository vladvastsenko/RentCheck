package fi.vladi.rentpdf.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface RentDao {
    @Query("SELECT * FROM inspection_templates ORDER BY name,id") fun inspectionTemplates():Flow<List<InspectionTemplate>>
    @Query("SELECT * FROM inspection_templates WHERE id=:id") suspend fun inspectionTemplate(id:String):InspectionTemplate?
    @Upsert suspend fun upsertTemplate(value:InspectionTemplate)
    @Query("DELETE FROM inspection_templates WHERE id=:id") suspend fun deleteTemplate(id:String):Int
    @Query("SELECT * FROM calendar_events ORDER BY date,title,id") fun events():Flow<List<CalendarEvent>>
    @Upsert suspend fun saveEvent(value:CalendarEvent)
    @Delete suspend fun deleteEvent(value:CalendarEvent)
    @Query("SELECT * FROM imported_documents ORDER BY addedAt DESC") fun documents():Flow<List<ImportedDocument>>
    @Query("SELECT * FROM imported_documents WHERE propertyId=:id AND mime LIKE 'image/%' ORDER BY addedAt DESC") fun propertyPhotos(id:String):Flow<List<ImportedDocument>>
    @Insert suspend fun insertDocument(value:ImportedDocument)
    @Delete suspend fun deleteDocument(value:ImportedDocument)
    @Query("SELECT items.id, inspections.id AS inspectionId, inspections.propertyId, inspections.propertyName, items.repairDue AS date, items.name AS itemName, items.kind AS itemKind FROM items JOIN inspection_rooms ON items.roomId=inspection_rooms.id JOIN inspections ON inspection_rooms.inspectionId=inspections.id WHERE items.repairDue != ''") fun repairDates():Flow<List<RepairDate>>
    @Query("SELECT handover.id, inspections.id AS inspectionId, inspections.propertyId, inspections.propertyName, handover.recordDate AS date, handover.label, handover.category FROM handover JOIN inspections ON handover.inspectionId=inspections.id WHERE handover.recordDate != '' AND handover.category='KEY'") fun keyDates():Flow<List<CalendarRecordDate>>

    @Query("SELECT * FROM properties ORDER BY name,id") fun properties(): Flow<List<Property>>
    @Query("SELECT id FROM properties ORDER BY name,id") suspend fun propertyIds():List<String>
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
    @Update suspend fun updateInspectionRoom(value:InspectionRoom)
    @Delete suspend fun deleteInspectionRoom(value:InspectionRoom)
    @Insert suspend fun insertItems(values:List<Item>)
    @Query("SELECT * FROM items WHERE id=:id") suspend fun item(id:String):Item?
    @Query("SELECT * FROM inspection_rooms WHERE id=:id") suspend fun inspectionRoom(id:String):InspectionRoom?
    @Update suspend fun updateItem(value:Item)
    @Delete suspend fun deleteItem(value:Item)
    @Insert suspend fun insertPhoto(value:Photo)
    @Query("SELECT * FROM photos WHERE itemId=:itemId") suspend fun itemPhotos(itemId:String):List<Photo>
    @Query("SELECT * FROM photos WHERE id=:id") suspend fun photo(id:String):Photo?
    @Delete suspend fun deletePhoto(value:Photo)
    @Query("SELECT (SELECT COUNT(*) FROM photos WHERE original=:name)+(SELECT COUNT(*) FROM record_photos WHERE original=:name)") suspend fun photoReferences(name:String):Int
    @Query("SELECT COUNT(*) FROM photos WHERE annotation=:name") suspend fun annotationReferences(name:String):Int
    @Query("UPDATE photos SET annotation=:name, annotationSha256=:hash, marks=:marks WHERE id=:id") suspend fun setPhotoMarks(id:String,name:String?,hash:String,marks:String):Int
    @Query("SELECT * FROM photos WHERE sha256=''") suspend fun unhashedPhotos():List<Photo>
    @Query("UPDATE photos SET sha256=:hash,capturedAt=:captured WHERE id=:id AND sha256=''") suspend fun fillPhotoMetadata(id:String,hash:String,captured:String?)
    @Upsert suspend fun saveRecord(value:HandoverRecord)
    @Query("SELECT * FROM handover WHERE id=:id") suspend fun record(id:String):HandoverRecord?
    @Delete suspend fun deleteRecord(value:HandoverRecord)
    @Query("SELECT * FROM record_photos WHERE recordId=:id") suspend fun recordPhotos(id:String):List<RecordPhoto>
    @Query("SELECT * FROM record_photos WHERE id=:id") suspend fun recordPhoto(id:String):RecordPhoto?
    @Insert suspend fun insertRecordPhoto(value:RecordPhoto)
    @Delete suspend fun deleteRecordPhoto(value:RecordPhoto)
    @Insert suspend fun insertSignature(value:Signature)
    @Query("SELECT * FROM signatures WHERE id=:id") suspend fun signature(id:String):Signature?
    @Delete suspend fun deleteSignature(value:Signature)
    @Query("UPDATE inspections SET observedDate=:date WHERE id=:id AND completedAt IS NULL") suspend fun setInspectionDate(id:String,date:String):Int
    @Query("UPDATE inspections SET completedAt=:time WHERE id=:id AND completedAt IS NULL") suspend fun complete(id:String,time:Long):Int
}
@Database(entities=[Property::class,RoomSpec::class,Inspection::class,InspectionRoom::class,Item::class,Photo::class,HandoverRecord::class,Signature::class,CalendarEvent::class,ImportedDocument::class,RecordPhoto::class,InspectionTemplate::class],version=7,exportSchema=true)
abstract class RentDatabase: RoomDatabase() {
    abstract fun dao():RentDao
    companion object {
        val MIGRATION_1_2=object:Migration(1,2){
            override fun migrate(db:SupportSQLiteDatabase){
                db.execSQL("ALTER TABLE inspections ADD COLUMN revisionOf TEXT")
                db.execSQL("ALTER TABLE inspections ADD COLUMN revision INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE photos ADD COLUMN sha256 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE photos ADD COLUMN capturedAt TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS handover (id TEXT NOT NULL PRIMARY KEY, inspectionId TEXT NOT NULL, logicalId TEXT NOT NULL, category TEXT NOT NULL, label TEXT NOT NULL, identifier TEXT NOT NULL, issued TEXT NOT NULL, returned TEXT NOT NULL, reading TEXT NOT NULL, unit TEXT NOT NULL, quantity TEXT NOT NULL, condition TEXT NOT NULL, note TEXT NOT NULL, FOREIGN KEY(inspectionId) REFERENCES inspections(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_handover_inspectionId ON handover(inspectionId)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_handover_inspectionId_logicalId ON handover(inspectionId,logicalId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS signatures (id TEXT NOT NULL PRIMARY KEY, inspectionId TEXT NOT NULL, name TEXT NOT NULL, role TEXT NOT NULL, strokes TEXT NOT NULL, signedAt INTEGER NOT NULL, FOREIGN KEY(inspectionId) REFERENCES inspections(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_signatures_inspectionId ON signatures(inspectionId)")
            }
        }
        val MIGRATION_2_3=object:Migration(2,3){
            override fun migrate(db:SupportSQLiteDatabase){
                db.execSQL("ALTER TABLE photos ADD COLUMN annotation TEXT")
                db.execSQL("ALTER TABLE photos ADD COLUMN annotationSha256 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE photos ADD COLUMN marks TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_3_4=object:Migration(3,4){
            override fun migrate(db:SupportSQLiteDatabase){
                db.execSQL("ALTER TABLE inspections ADD COLUMN observedDate TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE handover ADD COLUMN recordDate TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_4_5=object:Migration(4,5){
            override fun migrate(db:SupportSQLiteDatabase){
                db.execSQL("CREATE TABLE IF NOT EXISTS calendar_events (id TEXT NOT NULL PRIMARY KEY, propertyId TEXT, kind TEXT NOT NULL, title TEXT NOT NULL, date TEXT NOT NULL, note TEXT NOT NULL, done INTEGER NOT NULL, FOREIGN KEY(propertyId) REFERENCES properties(id) ON UPDATE NO ACTION ON DELETE SET NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_calendar_events_propertyId ON calendar_events(propertyId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_calendar_events_date ON calendar_events(date)")
                db.execSQL("CREATE TABLE IF NOT EXISTS imported_documents (id TEXT NOT NULL PRIMARY KEY, propertyId TEXT, name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL, sha256 TEXT NOT NULL, addedAt INTEGER NOT NULL, FOREIGN KEY(propertyId) REFERENCES properties(id) ON UPDATE NO ACTION ON DELETE SET NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_imported_documents_propertyId ON imported_documents(propertyId)")
            }
        }
        val MIGRATION_5_6=object:Migration(5,6){
            override fun migrate(db:SupportSQLiteDatabase){
                inventoryFields.forEach{field->db.execSQL("ALTER TABLE handover ADD COLUMN $field TEXT NOT NULL DEFAULT ''")}
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_handover_inspectionId_id ON handover(inspectionId,id)")
                db.execSQL("CREATE TABLE IF NOT EXISTS record_photos (id TEXT NOT NULL PRIMARY KEY, inspectionId TEXT NOT NULL, recordId TEXT NOT NULL, original TEXT NOT NULL, preview TEXT NOT NULL, createdAt INTEGER NOT NULL, sha256 TEXT NOT NULL, capturedAt TEXT, FOREIGN KEY(inspectionId,recordId) REFERENCES handover(inspectionId,id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_record_photos_inspectionId_recordId ON record_photos(inspectionId,recordId)")
            }
        }
        val MIGRATION_6_7=object:Migration(6,7){
            override fun migrate(db:SupportSQLiteDatabase){
                db.execSQL("ALTER TABLE inspections ADD COLUMN layoutTemplateId TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS inspection_templates (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, layout TEXT NOT NULL)")
            }
        }
        @Volatile private var instance:RentDatabase?=null
        fun get(context:Context):RentDatabase = instance ?: synchronized(this){
            instance ?: Room.databaseBuilder(context.applicationContext,RentDatabase::class.java,"rentcheck.db").addMigrations(MIGRATION_1_2,MIGRATION_2_3,MIGRATION_3_4,MIGRATION_4_5,MIGRATION_5_6,MIGRATION_6_7).build().also{instance=it}
        }
    }
}
class Repository(private val db:RentDatabase) {
    val dao=db.dao()
    suspend fun createProperty(value:Property,entitlement:Entitlement,selection:String?)=db.withTransaction{
        check(dao.property(value.id)==null)
        if(!entitlement.canCreateProperty(dao.propertyIds(),selection))throw PropertyLimitException()
        dao.saveProperty(value)
    }
    suspend fun saveTemplate(value:InspectionTemplate,entitlement:Entitlement)=db.withTransaction{
        check(entitlement.permits(Feature.TEMPLATES))
        val rooms=TemplateCodec.validate(value)
        dao.upsertTemplate(value.copy(layout=TemplateCodec.encode(rooms)))
    }
    suspend fun deleteTemplate(id:String)=db.withTransaction{dao.deleteTemplate(id)}
    suspend fun start(propertyId:String,kind:CheckKind,baselineId:String?,observedDate:String=DateOnly.today().toString(),entitlement:Entitlement=PrototypeEntitlements.current(),selection:String?=null,templateId:String?=null):String = db.withTransaction {
        if(!entitlement.canStart(propertyId,dao.propertyIds(),selection))throw PropertyLimitException()
        require(DateOnly.valid(observedDate))
        val p=requireNotNull(dao.property(propertyId))
        val baseline=baselineId?.let { requireNotNull(dao.load(it)) }
        require(baseline==null || (kind==CheckKind.MOVE_OUT && baseline.inspection.kind==CheckKind.MOVE_IN.name && baseline.inspection.completedAt!=null && baseline.inspection.propertyId==p.id))
        require(baseline==null||templateId==null)
        val layout=templateId?.let{
            check(entitlement.permits(Feature.TEMPLATES))
            TemplateCodec.validate(requireNotNull(dao.inspectionTemplate(it)))
        }
        val templateSource=templateId?:baseline?.inspection?.layoutTemplateId
        val inspection=Inspection(propertyId=p.id,kind=kind.name,baselineId=baselineId,propertyName=p.name,address=p.address,owner=p.owner,tenant=p.tenant,observedDate=observedDate,layoutTemplateId=templateSource)
        val current=dao.roomList(p.id)
        dao.insertInspection(inspection)
        // Keep stable room and item identities; assessments and photos must be captured again.
        baseline?.rooms.orEmpty().forEach { old ->
            val room=old.room.copy(id=newId(),inspectionId=inspection.id)
            dao.insertRoom(room)
            dao.insertItems(old.items.map { it.item.copy(id=newId(),roomId=room.id,condition=Condition.UNCHECKED.name,comment="",damageSize="",needsRepair=false,repairCost="",repairDue="",repairStatus="") })
        }
        val existing=baseline?.rooms.orEmpty().map { it.room.sourceId }.toSet()
        // Template snapshots intentionally do not replace or extend the property room roster.
        layout.orEmpty().forEach{spec->
            val room=InspectionRoom(inspectionId=inspection.id,sourceId=spec.id,kind=spec.kind,name=spec.name)
            dao.insertRoom(room)
            dao.insertItems(spec.elements.map{Item(roomId=room.id,logicalId=it.id,kind=it.kind,name=it.name)})
        }
        current.filter{templateSource==null}.filterNot { it.id in existing }.forEach { spec ->
            val room=InspectionRoom(inspectionId=inspection.id,sourceId=spec.id,kind=spec.kind,name=spec.name)
            dao.insertRoom(room)
            dao.insertItems(template(RoomKind.valueOf(spec.kind)).map { Item(roomId=room.id,logicalId=it.name,kind=it.name) })
        }
        baseline?.records.orEmpty().forEach { old ->
            dao.saveRecord(old.copy(id=newId(),inspectionId=inspection.id,issued="",returned="",reading="",quantity="",condition=Condition.UNCHECKED.name,note="",recordDate=""))
        }
        inspection.id
    }
    /** Allow an inspection to start with an empty property layout. New rooms are
     * saved to the property template and snapshotted in this draft atomically. */
    suspend fun addInspectionRoom(inspectionId:String,kind:RoomKind,name:String):String=db.withTransaction{
        draftInspection(inspectionId)
        val inspection=requireNotNull(dao.inspection(inspectionId))
        val spec=RoomSpec(propertyId=inspection.propertyId,kind=kind.name,name=name.trim())
        if(inspection.layoutTemplateId==null)dao.saveRoom(spec)
        val room=InspectionRoom(inspectionId=inspectionId,sourceId=spec.id,kind=spec.kind,name=spec.name)
        dao.insertRoom(room)
        dao.insertItems(template(kind).map{Item(roomId=room.id,logicalId=it.name,kind=it.name)})
        room.id
    }
    suspend fun renameInspectionRoom(roomId:String,name:String)=db.withTransaction{
        requireDraft(roomId);require(name.length<=300)
        val room=requireNotNull(dao.inspectionRoom(roomId))
        dao.updateInspectionRoom(room.copy(name=name.trim()))
    }
    suspend fun copyInspectionRoom(roomId:String,name:String):String=db.withTransaction{
        requireDraft(roomId);require(name.length<=300)
        val source=requireNotNull(dao.inspectionRoom(roomId))
        val inspection=requireNotNull(dao.load(source.inspectionId))
        val layout=inspection.rooms.single{it.room.id==roomId}
        // New identity, same layout: never copy evidence into a different room.
        val room=source.copy(id=newId(),sourceId=newId(),name=name.trim())
        dao.insertRoom(room)
        dao.insertItems(layout.items.map{entry->Item(roomId=room.id,logicalId=entry.item.logicalId,kind=entry.item.kind,name=entry.item.name)})
        room.id
    }
    suspend fun removeInspectionRoom(roomId:String)=db.withTransaction{
        requireDraft(roomId)
        val room=requireNotNull(dao.inspectionRoom(roomId))
        val photos=requireNotNull(dao.load(room.inspectionId)).rooms.single{it.room.id==roomId}.items.flatMap{it.photos}
        dao.deleteInspectionRoom(room)
        photos.filter{dao.photoReferences(it.original)==0} to photos.mapNotNull{it.annotation}.distinct().filter{dao.annotationReferences(it)==0}
    }
    suspend fun revise(id:String):String=db.withTransaction {
        val old=requireNotNull(dao.load(id));check(old.inspection.completedAt!=null)
        val next=old.inspection.copy(id=newId(),createdAt=System.currentTimeMillis(),completedAt=null,revisionOf=id,revision=old.inspection.revision+1)
        dao.insertInspection(next)
        old.rooms.forEach { r->
            val room=r.room.copy(id=newId(),inspectionId=next.id);dao.insertRoom(room)
            r.items.forEach { entry->
                val item=entry.item.copy(id=newId(),roomId=room.id);dao.insertItems(listOf(item))
                entry.photos.forEach{dao.insertPhoto(it.copy(id=newId(),itemId=item.id))}
            }
        }
        old.records.forEach{record->
            val copied=record.copy(id=newId(),inspectionId=next.id);dao.saveRecord(copied)
            old.recordPhotos.filter{it.recordId==record.id}.forEach{dao.insertRecordPhoto(it.copy(id=newId(),inspectionId=next.id,recordId=copied.id))}
        }
        // A corrected report requires new signatures, never reuse previous consent.
        next.id
    }
    private suspend fun draftInspection(id:String){
        check(requireNotNull(dao.inspection(id)).completedAt==null){"Inspection is completed"}
    }
    suspend fun setInspectionDate(id:String,date:String)=db.withTransaction{
        require(DateOnly.valid(date));draftInspection(id);check(dao.setInspectionDate(id,date)==1)
    }
    suspend fun saveRecord(value:HandoverRecord)=db.withTransaction{
        require(value.recordDate.isEmpty()||DateOnly.valid(value.recordDate))
        draftInspection(value.inspectionId); require(value.label.isNotBlank())
        dao.record(value.id)?.let{require(it.inspectionId==value.inspectionId && it.logicalId==value.logicalId && it.category==value.category)}
        require(value.category in RecordKind.entries.map{it.name}&&value.validInventory());dao.saveRecord(value)
    }
    suspend fun removeRecord(value:HandoverRecord)=db.withTransaction{
        val record=requireNotNull(dao.record(value.id));draftInspection(record.inspectionId)
        val photos=dao.recordPhotos(record.id);dao.deleteRecord(record)
        photos.filter{dao.photoReferences(it.original)==0}.map{it.asPhoto()}
    }
    suspend fun addRecordPhoto(photo:Photo)=db.withTransaction{
        val record=requireNotNull(dao.record(photo.itemId));draftInspection(record.inspectionId)
        require(photo.annotation==null&&photo.sha256.matches(Regex("[0-9a-f]{64}")))
        dao.insertRecordPhoto(RecordPhoto.from(record.inspectionId,photo))
    }
    suspend fun removeRecordPhoto(photo:Photo)=db.withTransaction{
        val current=requireNotNull(dao.recordPhoto(photo.id));draftInspection(current.inspectionId)
        dao.deleteRecordPhoto(current);dao.photoReferences(current.original)==0
    }
    suspend fun sign(value:Signature)=db.withTransaction{
        draftInspection(value.inspectionId);require(value.name.isNotBlank()&&value.role.isNotBlank()&&value.strokes.isNotBlank());dao.insertSignature(value)
    }
    suspend fun removeSignature(value:Signature)=db.withTransaction{
        val signature=requireNotNull(dao.signature(value.id));draftInspection(signature.inspectionId);dao.deleteSignature(signature)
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
        photos.filter{dao.photoReferences(it.original)==0}
    }
    suspend fun addPhoto(photo:Photo) = db.withTransaction {
        requireDraft(requireNotNull(dao.item(photo.itemId)).roomId)
        dao.insertPhoto(photo)
    }
    suspend fun savePhotoMarks(expected:Photo,updated:Photo):String?=db.withTransaction{
        val current=requireNotNull(dao.photo(expected.id))
        requireDraft(requireNotNull(dao.item(current.itemId)).roomId)
        require(current.annotation==expected.annotation&&current.marks==expected.marks&&current.original==expected.original)
        require(updated.id==expected.id&&updated.original==expected.original&&updated.itemId==expected.itemId)
        val marks=fi.vladi.rentpdf.media.MarkCodec.decode(updated.marks)
        require((updated.annotation==null&&updated.annotationSha256.isEmpty()&&marks.isEmpty())||
            (updated.annotation!=null&&updated.annotationSha256.matches(Regex("[0-9a-f]{64}"))&&marks.isNotEmpty()))
        check(dao.setPhotoMarks(current.id,updated.annotation,updated.annotationSha256,updated.marks)==1)
        current.annotation?.takeIf{it!=updated.annotation&&dao.annotationReferences(it)==0}
    }
    suspend fun removePhoto(photo:Photo) = db.withTransaction {
        val current=requireNotNull(dao.photo(photo.id));requireDraft(requireNotNull(dao.item(current.itemId)).roomId);dao.deletePhoto(current);dao.photoReferences(current.original)==0
    }
    suspend fun finish(id:String) = db.withTransaction {
        val details=requireNotNull(dao.load(id))
        require(details.rooms.any { it.items.isNotEmpty() } || details.records.isNotEmpty())
        check(dao.complete(id,System.currentTimeMillis())==1)
    }
}
