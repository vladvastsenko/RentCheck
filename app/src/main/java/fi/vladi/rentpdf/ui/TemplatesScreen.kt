package fi.vladi.rentpdf.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*

@Composable internal fun TemplatesList(l:Labels,templates:List<InspectionTemplate>,allowed:Boolean,busy:Boolean,
    create:()->Unit,edit:(InspectionTemplate)->Unit,duplicate:(InspectionTemplate)->Unit,delete:(String)->Unit,plans:()->Unit){
    var removing by remember{mutableStateOf<InspectionTemplate?>(null)}
    LazyColumn(Modifier.fillMaxSize().testTag("templates-screen"),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)){
        if(!allowed)item{
            Text(l.s(R.string.template_premium))
            OutlinedButton(onClick=plans,enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.plan_title))}
        }
        if(allowed)item{Button(onClick=create,enabled=!busy,modifier=Modifier.fillMaxWidth().testTag("template-new")){Text(l.s(R.string.template_new))}}
        if(templates.isEmpty())item{Text(l.s(R.string.template_empty))}
        items(templates,key={it.id}){v->
            val rooms=remember(v.layout){runCatching{TemplateCodec.decode(v.layout)}.getOrDefault(emptyList())}
            Card(Modifier.fillMaxWidth().then(if(allowed&&!busy)Modifier.clickable{edit(v)}else Modifier)){
                Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(v.name,style=MaterialTheme.typography.titleMedium)
                        Text(l.s(R.string.rooms_count,rooms.size))
                    }
                    if(allowed){
                        IconButton(onClick={edit(v)},enabled=!busy,modifier=Modifier.testTag("template-edit-"+v.id)){Icon(Icons.Default.Edit,l.s(R.string.edit))}
                        IconButton(onClick={duplicate(v)},enabled=!busy){Icon(Icons.Default.ContentCopy,l.s(R.string.copy))}
                    }
                    IconButton(onClick={removing=v},enabled=!busy){Icon(Icons.Default.Delete,l.s(R.string.delete))}
                }
            }
        }
    }
    removing?.let{v->
        AlertDialog(onDismissRequest={removing=null},title={Text(v.name)},text={Text(l.s(R.string.template_delete_note))},
            confirmButton={TextButton(onClick={removing=null;delete(v.id)}){Text(l.s(R.string.delete))}},
            dismissButton={TextButton(onClick={removing=null}){Text(l.s(R.string.cancel))}})
    }
}

/** Editor values live independently of the source inspection and property. */
@Composable internal fun TemplateEditor(l:Labels,seed:InspectionTemplate,selectedRoom:String,busy:Boolean,
    onRoom:(String)->Unit,onDirty:(Boolean)->Unit,onSave:(InspectionTemplate)->Unit){
    var name by rememberSaveable(seed.id){mutableStateOf(seed.name)}
    var layout by rememberSaveable(seed.id){mutableStateOf(seed.layout)}
    val rooms=remember(layout){TemplateCodec.decode(layout,allowEmpty=true)}
    val room=rooms.find{it.id==selectedRoom}
    val total=rooms.sumOf{it.elements.size}
    val normalized=remember(layout){TemplateCodec.encode(TemplateCodec.normalized(rooms))}
    val valid=remember(name,normalized){runCatching{TemplateCodec.validate(seed.copy(name=name.trim(),layout=normalized))}.isSuccess}
    LaunchedEffect(name,layout){onDirty(name!=seed.name||layout!=seed.layout)}
    fun update(next:List<TemplateRoom>){layout=TemplateCodec.encode(next);onDirty(name!=seed.name||layout!=seed.layout)}
    fun replace(next:TemplateRoom){update(rooms.map{if(it.id==next.id)next else it})}

    if(room!=null){
        TemplateRoomEditor(l,room,busy,total,{replace(it)},{onRoom("")})
        return
    }
    var creating by remember{mutableStateOf(false)}
    LazyColumn(Modifier.fillMaxSize().testTag("template-editor"),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)){
        item{
            OutlinedTextField(name,{name=it.filterNot(Char::isISOControl).take(TemplateCodec.MAX_NAME);onDirty(true)},label={Text(l.s(R.string.name))},singleLine=true,modifier=Modifier.fillMaxWidth().testTag("template-name"))
            Text(l.s(R.string.template_structure_note),style=MaterialTheme.typography.bodySmall)
        }
        items(rooms,key={it.id}){r->
            Card(onClick={onRoom(r.id)},enabled=!busy,modifier=Modifier.fillMaxWidth()){
                Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(l.room(r.kind,r.name),style=MaterialTheme.typography.titleMedium)
                        Text(l.s(R.string.template_elements_count,r.elements.size),style=MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick={onRoom(r.id)},enabled=!busy,modifier=Modifier.testTag("template-room-edit")){Icon(Icons.Default.Edit,l.s(R.string.edit))}
                    IconButton(onClick={update(rooms+r.duplicate())},enabled=!busy&&rooms.size<TemplateCodec.MAX_ROOMS&&total+r.elements.size<=TemplateCodec.MAX_TOTAL_ELEMENTS){Icon(Icons.Default.ContentCopy,l.s(R.string.copy))}
                    IconButton(onClick={update(rooms.filterNot{it.id==r.id})},enabled=!busy){Icon(Icons.Default.Delete,l.s(R.string.delete))}
                }
            }
        }
        item{
            OutlinedButton(onClick={creating=true},enabled=!busy&&rooms.size<TemplateCodec.MAX_ROOMS&&total+14<=TemplateCodec.MAX_TOTAL_ELEMENTS,modifier=Modifier.fillMaxWidth().testTag("template-room-add")){Text(l.s(R.string.add_room))}
            if(!valid)Text(l.s(R.string.template_required),style=MaterialTheme.typography.bodySmall)
            Button(onClick={onSave(seed.copy(name=name.trim(),layout=normalized))},enabled=!busy&&valid,modifier=Modifier.fillMaxWidth().testTag("template-save")){Text(l.s(R.string.save))}
        }
    }
    if(creating){
        var kind by remember{mutableStateOf(RoomKind.ENTRY.name)}
        var custom by remember{mutableStateOf("")}
        AlertDialog(onDismissRequest={creating=false},title={Text(l.s(R.string.add_room))},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Choice(l.s(R.string.room_type),RoomKind.entries.map{it.name},kind,{l.room(it,"")},"template-room-kind"){kind=it}
                OutlinedTextField(custom,{custom=it.filterNot(Char::isISOControl).take(TemplateCodec.MAX_NAME)},label={Text(l.s(R.string.custom_name))},singleLine=true,modifier=Modifier.fillMaxWidth())
            }
        },confirmButton={TextButton(onClick={
            val r=TemplateRoom.standard(RoomKind.valueOf(kind),custom.trim())
            if(total+r.elements.size<=TemplateCodec.MAX_TOTAL_ELEMENTS){update(rooms+r);creating=false;onRoom(r.id)}
        },modifier=Modifier.testTag("template-room-confirm")){Text(l.s(R.string.save))}},dismissButton={TextButton(onClick={creating=false}){Text(l.s(R.string.cancel))}})
    }
}

@Composable private fun TemplateRoomEditor(l:Labels,room:TemplateRoom,busy:Boolean,total:Int,change:(TemplateRoom)->Unit,done:()->Unit){
    var editing by remember(room.id){mutableStateOf<TemplateElement?>(null)}
    LazyColumn(Modifier.fillMaxSize().testTag("template-room-editor"),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(vertical=12.dp)){
        item{
            Choice(l.s(R.string.room_type),RoomKind.entries.map{it.name},room.kind,{l.room(it,"")}){change(room.copy(kind=it))}
            OutlinedTextField(room.name,{change(room.copy(name=it.filterNot(Char::isISOControl).take(TemplateCodec.MAX_NAME)))},label={Text(l.s(R.string.custom_name))},singleLine=true,modifier=Modifier.fillMaxWidth().testTag("template-room-name"))
        }
        items(room.elements,key={it.id}){e->
            Card(onClick={editing=e},enabled=!busy,modifier=Modifier.fillMaxWidth()){
                Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(l.element(Item(roomId="",logicalId=e.id,kind=e.kind,name=e.name)),Modifier.weight(1f))
                    IconButton(onClick={editing=e},enabled=!busy){Icon(Icons.Default.Edit,l.s(R.string.edit))}
                    IconButton(onClick={change(room.copy(elements=room.elements.filterNot{it.id==e.id}))},enabled=!busy,modifier=Modifier.testTag("template-element-remove")){Icon(Icons.Default.Delete,l.s(R.string.delete))}
                }
            }
        }
        item{
            OutlinedButton(onClick={editing=TemplateElement(kind=ElementKind.OTHER.name)},enabled=!busy&&room.elements.size<TemplateCodec.MAX_ELEMENTS&&total<TemplateCodec.MAX_TOTAL_ELEMENTS,modifier=Modifier.fillMaxWidth().testTag("template-element-add")){Text(l.s(R.string.add_element))}
            Button(onClick=done,modifier=Modifier.fillMaxWidth().testTag("template-room-done")){Text(l.s(R.string.back))}
        }
    }
    editing?.let{initial->
        var kind by remember(initial.id){mutableStateOf(initial.kind)}
        var name by remember(initial.id){mutableStateOf(initial.name)}
        AlertDialog(onDismissRequest={editing=null},title={Text(l.s(R.string.element))},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Choice(l.s(R.string.element),ElementKind.entries.map{it.name},kind,{l.element(Item(roomId="",logicalId="",kind=it))},"template-element-kind"){kind=it}
                OutlinedTextField(name,{name=it.filterNot(Char::isISOControl).take(TemplateCodec.MAX_NAME)},label={Text(l.s(R.string.custom_name))},singleLine=true,modifier=Modifier.fillMaxWidth().testTag("template-element-name"))
            }
        },confirmButton={TextButton(onClick={
            val v=initial.copy(kind=kind,name=name.trim())
            val list=if(room.elements.any{it.id==v.id})room.elements.map{if(it.id==v.id)v else it}else room.elements+v
            change(room.copy(elements=list));editing=null
        },modifier=Modifier.testTag("template-element-confirm")){Text(l.s(R.string.save))}},dismissButton={TextButton(onClick={editing=null}){Text(l.s(R.string.cancel))}})
    }
}
