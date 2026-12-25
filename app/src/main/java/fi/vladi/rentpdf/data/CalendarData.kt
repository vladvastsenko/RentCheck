package fi.vladi.rentpdf.data

import java.time.LocalDate

/** Stable keys separate derived calendar entries from user-editable events. */
data class AgendaEntry(val id:String,val date:LocalDate,val propertyId:String?,val propertyName:String,
    val kind:String,val title:String="",val note:String="",val inspectionId:String?=null,val manual:CalendarEvent?=null)
fun agenda(properties:List<Property>,inspections:List<Inspection>,repairs:List<RepairDate>,keys:List<CalendarRecordDate>,events:List<CalendarEvent>):List<AgendaEntry>{
    val names=properties.associate{it.id to it.name}
    val out=mutableListOf<AgendaEntry>()
    fun add(id:String,date:String,pid:String?,name:String,kind:String,title:String="",note:String="",inspection:String?=null,manual:CalendarEvent?=null){
        DateOnly.legacy(date)?.let{out+=AgendaEntry(id,it,pid,name,kind,title,note,inspection,manual)}
    }
    properties.forEach{p->
        add("lease-start-"+p.id,p.leaseStart,p.id,p.name,"LEASE_START")
        add("lease-end-"+p.id,p.leaseEnd,p.id,p.name,"LEASE_END")
    }
    inspections.forEach{i->add("inspection-"+i.id,i.observedDate.ifBlank{DateOnly.fromTimestamp(i.createdAt)},i.propertyId,i.propertyName,i.kind,inspection=i.id)}
    repairs.forEach{r->add("repair-"+r.id,r.date,r.propertyId,r.propertyName,"REPAIR",r.itemName.ifBlank{r.itemKind},inspection=r.inspectionId)}
    keys.forEach{k->add("key-"+k.id,k.date,k.propertyId,k.propertyName,"KEYS",k.label,inspection=k.inspectionId)}
    events.forEach{e->add("event-"+e.id,e.date,e.propertyId,names[e.propertyId].orEmpty(),e.kind,e.title,e.note,manual=e)}
    return out.sortedWith(compareBy<AgendaEntry>{it.date}.thenBy{it.propertyName}.thenBy{it.id})
}
