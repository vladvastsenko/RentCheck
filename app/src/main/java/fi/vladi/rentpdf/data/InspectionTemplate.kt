package fi.vladi.rentpdf.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A reusable structure, never an assessment, party, property or evidence. */
@Entity(tableName="inspection_templates")
data class InspectionTemplate(@PrimaryKey val id:String=newId(),val name:String,val layout:String)

data class TemplateElement(val id:String=newId(),val kind:String,val name:String="")
data class TemplateRoom(val id:String=newId(),val kind:String,val name:String="",val elements:List<TemplateElement>){
    fun duplicate()=copy(id=newId(),elements=elements.map{it.copy(id=newId())})
    companion object{
        fun standard(kind:RoomKind,name:String="")=TemplateRoom(kind=kind.name,name=name,
            elements=template(kind).map{TemplateElement(kind=it.name)})
    }
}
object TemplateCodec{
    const val MAX_ROOMS=100
    const val MAX_ELEMENTS=100
    const val MAX_TOTAL_ELEMENTS=1000
    const val MAX_NAME=120
    private fun uuid(value:String)=runCatching{UUID.fromString(value).toString()==value}.getOrDefault(false)
    private fun label(value:String,allowUntrimmed:Boolean=false)=value.length<=MAX_NAME&&(allowUntrimmed||value==value.trim())&&value.none{it.isISOControl()}
    fun validName(value:String)=label(value)&&value.isNotEmpty()
    fun encode(rooms:List<TemplateRoom>):String=JSONArray(rooms.map{r->
        JSONObject().put("id",r.id).put("kind",r.kind).put("name",r.name)
            .put("elements",JSONArray(r.elements.map{e->JSONObject().put("id",e.id).put("kind",e.kind).put("name",e.name)}))
    }).toString()
    fun decode(value:String,allowEmpty:Boolean=false):List<TemplateRoom>{
        require(value.length<=600_000)
        val a=JSONArray(value);require(a.length()<=MAX_ROOMS)
        val rooms=(0 until a.length()).map{i->
            val r=a.getJSONObject(i);require(r.keys().asSequence().toSet()==setOf("id","kind","name","elements"))
            val items=r.getJSONArray("elements");require(items.length()<=MAX_ELEMENTS)
            TemplateRoom(str(r,"id"),str(r,"kind"),str(r,"name"),(0 until items.length()).map{j->
                val e=items.getJSONObject(j);require(e.keys().asSequence().toSet()==setOf("id","kind","name"))
                TemplateElement(str(e,"id"),str(e,"kind"),str(e,"name"))
            })
        }
        require(rooms.map{it.id}.distinct().size==rooms.size)
        require(rooms.sumOf{it.elements.size}<=MAX_TOTAL_ELEMENTS)
        require(rooms.isNotEmpty()||allowEmpty)
        rooms.forEach{r->
            require(uuid(r.id)&&r.kind in RoomKind.entries.map{it.name}&&label(r.name,allowEmpty))
            require(r.elements.isNotEmpty()||allowEmpty)
            require(r.elements.map{it.id}.distinct().size==r.elements.size)
            r.elements.forEach{e->require(uuid(e.id)&&e.kind in ElementKind.entries.map{it.name}&&label(e.name,allowEmpty))}
        }
        return rooms
    }
    private fun str(j:JSONObject,key:String)=j.get(key) as? String?:error("Invalid template field")
    fun validate(value:InspectionTemplate):List<TemplateRoom>{
        require(uuid(value.id)&&validName(value.name));return decode(value.layout)
    }
    fun clean(value:String)=value.map{if(it.isISOControl())' ' else it}.joinToString("").trim().take(MAX_NAME).trim()
    fun normalized(rooms:List<TemplateRoom>)=rooms.map{r->r.copy(name=clean(r.name),elements=r.elements.map{e->e.copy(name=clean(e.name))})}
    fun fromInspection(details:InspectionDetails):List<TemplateRoom> =
        details.rooms.filter{it.items.isNotEmpty()}.map{r->TemplateRoom(kind=r.room.kind,name=clean(r.room.name),
            elements=r.items.map{e->TemplateElement(kind=e.item.kind,name=clean(e.item.name))})}
}
