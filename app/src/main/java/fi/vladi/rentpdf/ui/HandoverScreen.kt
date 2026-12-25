@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package fi.vladi.rentpdf.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*

fun Labels.recordKind(kind:String):String=s(when(kind){RecordKind.KEY.name->R.string.keys;RecordKind.METER.name->R.string.meters;else->R.string.inventory})
fun recordDateLabel(r:HandoverRecord)=when(r.category){RecordKind.KEY.name->R.string.handover_date;RecordKind.METER.name->R.string.reading_date;else->R.string.record_date}
fun Labels.recordLines(r:HandoverRecord):List<Pair<String,String>> = when(r.category){
    RecordKind.KEY.name->listOf(s(R.string.identifier) to r.identifier,s(R.string.issued) to r.issued,s(R.string.returned) to r.returned)
    RecordKind.METER.name->listOf(s(R.string.identifier) to r.identifier,s(R.string.reading) to r.reading,s(R.string.unit) to r.unit)
    else->listOf(s(R.string.identifier) to r.identifier,s(R.string.quantity) to r.quantity,s(R.string.condition) to condition(r.condition))
}.filter{it.second.isNotBlank()}+listOf(s(recordDateLabel(r)) to dateOnly(r.recordDate),s(R.string.comment) to r.note).filter{it.second.isNotBlank()}

@Composable
fun HandoverScreen(l:Labels,d:InspectionDetails,busy:Boolean,save:(HandoverRecord)->Unit,delete:(HandoverRecord)->Unit,sign:(Signature)->Unit,deleteSignature:(Signature)->Unit){
    val locked=d.inspection.completedAt!=null
    var editing by remember{mutableStateOf<HandoverRecord?>(null)}
    var signing by remember{mutableStateOf(false)}
    var removing by remember{mutableStateOf<HandoverRecord?>(null)}
    var removeSign by remember{mutableStateOf<Signature?>(null)}
    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(vertical=12.dp)){
        RecordKind.entries.forEach{kind->
            item{Text(l.recordKind(kind.name),style=MaterialTheme.typography.titleLarge)}
            items(d.records.filter{it.category==kind.name},key={it.id}){r->
                Card(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp)){
                    Text(r.label,style=MaterialTheme.typography.titleMedium)
                    l.recordLines(r).forEach{(label,value)->Text("$label: $value")}
                    if(!locked)Row{TextButton(enabled=!busy,onClick={editing=r}){Text(l.s(R.string.edit))};TextButton(enabled=!busy,onClick={removing=r}){Text(l.s(R.string.delete))}}
                }}
            }
            if(!locked)item{OutlinedButton(enabled=!busy,onClick={editing=HandoverRecord(inspectionId=d.inspection.id,category=kind.name,label="",recordDate=DateOnly.today().toString())},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.add_record))}}
        }
        item{Text(l.s(R.string.signatures),style=MaterialTheme.typography.titleLarge)}
        items(d.signatures,key={it.id}){sig->
            Card(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){Text(sig.role+" · "+sig.name);Text(l.date(sig.signedAt));SignatureInk(SignatureCodec.decode(sig.strokes),Modifier.fillMaxWidth().height(100.dp));if(!locked)TextButton(enabled=!busy,onClick={removeSign=sig}){Text(l.s(R.string.delete))}}}
        }
        item{Text(l.s(R.string.exchange_sign_hint),style=MaterialTheme.typography.bodySmall)}
        item{Text(l.s(R.string.neutral_note),style=MaterialTheme.typography.bodySmall)}
    }
    editing?.let{original->RecordDialog(l,original,{editing=null}){save(it);editing=null}}
    if(signing)SignatureDialog(l,d.inspection.id,{signing=false}){sign(it);signing=false}
    removing?.let{r->AlertDialog(onDismissRequest={removing=null},text={Text(l.s(R.string.delete_record_warning))},confirmButton={TextButton(onClick={delete(r);removing=null}){Text(l.s(R.string.delete))}},dismissButton={TextButton(onClick={removing=null}){Text(l.s(R.string.cancel))}})}
    removeSign?.let{r->AlertDialog(onDismissRequest={removeSign=null},text={Text(l.s(R.string.delete_record_warning))},confirmButton={TextButton(onClick={deleteSignature(r);removeSign=null}){Text(l.s(R.string.delete))}},dismissButton={TextButton(onClick={removeSign=null}){Text(l.s(R.string.cancel))}})}
}
@Composable private fun RecordDialog(l:Labels,initial:HandoverRecord,close:()->Unit,save:(HandoverRecord)->Unit){
    var r by remember(initial.id){mutableStateOf(initial)}
    @Composable fun field(label:Int,value:String,change:(String)->Unit){OutlinedTextField(value,change,label={Text(l.s(label))},modifier=Modifier.fillMaxWidth())}
    AlertDialog(onDismissRequest=close,title={Text(l.recordKind(r.category))},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            field(R.string.name,r.label){r=r.copy(label=it)}
            field(R.string.identifier,r.identifier){r=r.copy(identifier=it)}
            when(r.category){
                RecordKind.KEY.name->{field(R.string.issued,r.issued){r=r.copy(issued=it)};field(R.string.returned,r.returned){r=r.copy(returned=it)}}
                RecordKind.METER.name->{field(R.string.reading,r.reading){r=r.copy(reading=it)};field(R.string.unit,r.unit){r=r.copy(unit=it)}}
                else->{field(R.string.quantity,r.quantity){r=r.copy(quantity=it)};ConditionPicker(l,r.condition){r=r.copy(condition=it)}}
            }
            DateField(l,recordDateLabel(r),r.recordDate){r=r.copy(recordDate=it)}
            field(R.string.comment,r.note){r=r.copy(note=it)}
        }
    },confirmButton={TextButton(enabled=r.label.isNotBlank(),onClick={save(r.copy(label=r.label.trim()))}){Text(l.s(R.string.save))}},dismissButton={TextButton(onClick=close){Text(l.s(R.string.cancel))}})
}
@Composable private fun ConditionPicker(l:Labels,selected:String,choose:(String)->Unit){
    var open by remember{mutableStateOf(false)}
    Box{OutlinedButton(onClick={open=true}){Text(l.condition(selected))};DropdownMenu(open,{open=false}){Condition.entries.forEach{c->DropdownMenuItem(text={Text(l.condition(c.name))},onClick={choose(c.name);open=false})}}}
}
@Composable private fun SignatureDialog(l:Labels,id:String,close:()->Unit,save:(Signature)->Unit){
    var name by remember{mutableStateOf("")};var role by remember{mutableStateOf("")}
    var strokes by remember{mutableStateOf<List<List<Point>>>(emptyList())}
    var active by remember{mutableStateOf<List<Point>>(emptyList())}
    AlertDialog(onDismissRequest=close,title={Text(l.s(R.string.sign))},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(name,{name=it},label={Text(l.s(R.string.name))},modifier=Modifier.fillMaxWidth())
            OutlinedTextField(role,{role=it},label={Text(l.s(R.string.role))},modifier=Modifier.fillMaxWidth())
            Text(l.s(R.string.draw_signature),style=MaterialTheme.typography.bodySmall)
            val pad=Modifier.fillMaxWidth().height(150.dp).pointerInput(Unit){
                fun point(p:Offset)=Point((p.x/size.width.coerceAtLeast(1)).coerceIn(0f,1f),(p.y/size.height.coerceAtLeast(1)).coerceIn(0f,1f))
                detectDragGestures(onDragStart={active=listOf(point(it))},onDragEnd={if(active.size>=2)strokes=strokes+listOf(active);active=emptyList()},onDragCancel={active=emptyList()}){change,_->change.consume();active=active+point(change.position)}
            }
            SignatureInk(strokes+listOf(active),pad)
            TextButton(onClick={strokes=emptyList();active=emptyList()}){Text(l.s(R.string.clear_signature))}
        }
    },confirmButton={TextButton(enabled=name.isNotBlank()&&role.isNotBlank()&&strokes.isNotEmpty(),onClick={save(Signature(inspectionId=id,name=name.trim(),role=role.trim(),strokes=SignatureCodec.encode(strokes)))}){Text(l.s(R.string.save))}},dismissButton={TextButton(onClick=close){Text(l.s(R.string.cancel))}})
}
@Composable fun SignatureInk(strokes:List<List<Point>>,modifier:Modifier=Modifier){
    Canvas(modifier.background(Color.White).border(1.dp,Color(0xFFBBC7C7))) {
        strokes.forEach{stroke->stroke.zipWithNext().forEach{(a,b)->drawLine(Color(0xFF26343D),Offset(a.x*size.width,a.y*size.height),Offset(b.x*size.width,b.y*size.height),strokeWidth=2.dp.toPx(),cap=StrokeCap.Round)}}
    }
}
@Composable fun PhotoMetadata(l:Labels,store:fi.vladi.rentpdf.media.PhotoStore,photo:Photo){
    var verified by remember(photo.id,photo.sha256){mutableStateOf<Boolean?>(null)}
    val scope=rememberCoroutineScope()
    Text(l.s(R.string.added_date)+": "+l.date(photo.createdAt),style=MaterialTheme.typography.bodySmall)
    photo.capturedAt?.let{Text(l.s(R.string.capture_date)+": "+it,style=MaterialTheme.typography.bodySmall)}
    if(photo.sha256.isNotBlank()){
        Text("SHA-256: "+photo.sha256,style=MaterialTheme.typography.labelSmall)
        TextButton(onClick={scope.launch{verified=store.verify(photo)}}){Text(l.s(R.string.verify_photo))}
        verified?.let{Text(l.s(if(it)R.string.hash_matches else R.string.hash_mismatch))}
    }
    if(photo.annotationSha256.isNotBlank())Text(l.s(R.string.mark_annotated)+" SHA-256: "+photo.annotationSha256,style=MaterialTheme.typography.labelSmall)
    Text(l.s(R.string.hash_notice),style=MaterialTheme.typography.bodySmall)
}
@Composable fun RecordComparison(l:Labels,before:List<HandoverRecord>,after:List<HandoverRecord>){
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
        compareRecords(before,after).forEach{pair->
            val entry=pair.after?:pair.before?:return@forEach
            Text(l.recordKind(entry.category)+" · "+entry.label,style=MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Column(Modifier.weight(1f)){Text(l.s(R.string.before));pair.before?.let{l.recordLines(it).forEach{(k,v)->Text("$k: $v")}}?:Text("—")}
                Column(Modifier.weight(1f)){Text(l.s(R.string.after));pair.after?.let{l.recordLines(it).forEach{(k,v)->Text("$k: $v")}}?:Text("—")}
            }
            meterDifference(pair.before,pair.after)?.let{Text(l.s(R.string.reading_difference)+": "+it+" "+entry.unit)}
            HorizontalDivider()
        }
    }
}
