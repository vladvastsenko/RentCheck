@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package fi.vladi.rentpdf.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fi.vladi.rentpdf.media.*
import java.io.File
import kotlinx.coroutines.CancellationException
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
fun Labels.inventoryKind(kind:String):String=s(when(kind){
    InventoryKind.FURNITURE.name->R.string.element_furniture;InventoryKind.APPLIANCES.name->R.string.element_appliances
    InventoryKind.ELECTRONICS.name->R.string.inventory_electronics;InventoryKind.DISHES.name->R.string.inventory_dishes
    InventoryKind.DECOR.name->R.string.inventory_decor;InventoryKind.TOOLS.name->R.string.inventory_tools
    InventoryKind.OTHER.name->R.string.room_other;else->R.string.none
})
fun recordDateLabel(r:HandoverRecord)=when(r.category){RecordKind.KEY.name->R.string.handover_date;RecordKind.METER.name->R.string.reading_date;else->R.string.record_date}
fun Labels.recordLines(r:HandoverRecord):List<Pair<String,String>> = when(r.category){
    RecordKind.KEY.name->listOf(s(R.string.identifier) to r.identifier,s(R.string.issued) to r.issued,s(R.string.returned) to r.returned)
    RecordKind.METER.name->listOf(s(R.string.identifier) to r.identifier,s(R.string.reading) to r.reading,s(R.string.unit) to r.unit)
    else->listOf(s(R.string.inventory_category) to r.inventoryKind.takeIf{it.isNotBlank()}?.let(::inventoryKind).orEmpty(),
        s(R.string.identifier) to r.identifier,s(R.string.inventory_manufacturer) to r.manufacturer,s(R.string.inventory_model) to r.model,
        s(R.string.inventory_serial) to r.serialNumber,s(R.string.inventory_barcode) to r.barcode,s(R.string.quantity) to r.quantity,
        s(R.string.condition) to condition(r.condition),s(R.string.inventory_value) to r.estimatedValue.takeIf{it.isNotBlank()}?.let{it+" "+r.valueCurrency}.orEmpty())
}.filter{it.second.isNotBlank()}+listOf(s(recordDateLabel(r)) to dateOnly(r.recordDate),s(R.string.comment) to r.note).filter{it.second.isNotBlank()}

@Composable
fun HandoverScreen(l:Labels,d:InspectionDetails,busy:Boolean,store:PhotoStore,defaultCurrency:String,save:(HandoverRecord)->Unit,delete:(HandoverRecord)->Unit,sign:(Signature)->Unit,deleteSignature:(Signature)->Unit,
    importPhoto:(String,Uri)->Unit,deletePhoto:(Photo)->Unit,error:()->Unit){
    var targetId by rememberSaveable{mutableStateOf("")}
    var capturePath by rememberSaveable{mutableStateOf("")}
    var removePhoto by remember{mutableStateOf<Photo?>(null)}
    val gallery=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null&&targetId.isNotBlank())importPhoto(targetId,uri);targetId=""}
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
        if(capturePath.isNotEmpty()){
            val f=File(capturePath)
            if(ok&&f.length()>0&&targetId.isNotBlank())importPhoto(targetId,Uri.fromFile(f))else f.delete()
        }
        capturePath="";targetId=""
    }
    val locked=d.inspection.completedAt!=null
    var editing by rememberSaveable(stateSaver=NullableRecordSaver){mutableStateOf<HandoverRecord?>(null)}
    var signing by remember{mutableStateOf(false)}
    var removing by remember{mutableStateOf<HandoverRecord?>(null)}
    var removeSign by remember{mutableStateOf<Signature?>(null)}
    LazyColumn(Modifier.testTag("handover-screen"),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(vertical=12.dp)){
        RecordKind.entries.forEach{kind->
            item{Text(l.recordKind(kind.name),style=MaterialTheme.typography.titleLarge)}
            items(d.records.filter{it.category==kind.name},key={it.id}){r->
                Card(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text(r.label,style=MaterialTheme.typography.titleMedium,modifier=Modifier.then(if(!locked)Modifier.clickable(enabled=!busy){editing=r} else Modifier))
                    l.recordLines(r).forEach{(label,value)->Text("$label: $value")}
                    val photos=d.photosFor(r.id)
                    if(photos.isNotEmpty())Text(l.s(R.string.photos)+" ("+photos.size+")",style=MaterialTheme.typography.titleSmall)
                    photos.forEach{p->PhotoView(l,store,p);PhotoMetadata(l,store,p)
                        if(!locked)TextButton(onClick={removePhoto=p},enabled=!busy){Text(l.s(R.string.delete_photo))}
                    }
                    if(!locked){
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            OutlinedButton(enabled=!busy,onClick={try{val f=store.cameraFile();capturePath=f.path;targetId=r.id;camera.launch(store.cameraUri(f))}catch(_:Exception){if(capturePath.isNotBlank())File(capturePath).delete();capturePath="";targetId="";error()}},modifier=Modifier.weight(1f)){Text(l.s(R.string.camera))}
                            OutlinedButton(enabled=!busy,onClick={targetId=r.id;gallery.launch("image/*")},modifier=Modifier.weight(1f)){Text(l.s(R.string.gallery))}
                        }
                        Row{TextButton(enabled=!busy,onClick={editing=r},modifier=Modifier.testTag("edit-record-"+r.id)){Text(l.s(R.string.edit))};TextButton(enabled=!busy,onClick={removing=r}){Text(l.s(R.string.delete))}}
                    }
                }}
            }
            if(!locked)item{OutlinedButton(enabled=!busy,onClick={editing=HandoverRecord(inspectionId=d.inspection.id,category=kind.name,label="",recordDate=DateOnly.today().toString())},modifier=Modifier.fillMaxWidth().testTag("add-record-"+kind.name)){Text(l.s(R.string.add_record))}}
        }
        item{Text(l.s(R.string.signatures),style=MaterialTheme.typography.titleLarge)}
        items(d.signatures,key={it.id}){sig->
            Card(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){Text(sig.role+" · "+sig.name);Text(l.date(sig.signedAt));SignatureInk(SignatureCodec.decode(sig.strokes),Modifier.fillMaxWidth().height(100.dp));if(!locked)TextButton(enabled=!busy,onClick={removeSign=sig}){Text(l.s(R.string.delete))}}}
        }
        item{Text(l.s(R.string.exchange_sign_hint),style=MaterialTheme.typography.bodySmall)}
        item{Text(l.s(R.string.neutral_note),style=MaterialTheme.typography.bodySmall)}
    }
    editing?.let{original->RecordDialog(l,original,store,defaultCurrency,{editing=null}){save(it);editing=null}}
    removePhoto?.let{p->AlertDialog(onDismissRequest={removePhoto=null},text={Text(l.s(R.string.delete_photo_warning))},confirmButton={TextButton(onClick={deletePhoto(p);removePhoto=null}){Text(l.s(R.string.delete))}},dismissButton={TextButton(onClick={removePhoto=null}){Text(l.s(R.string.cancel))}})}
    if(signing)SignatureDialog(l,d.inspection.id,{signing=false}){sign(it);signing=false}
    removing?.let{r->AlertDialog(onDismissRequest={removing=null},text={Text(l.s(R.string.delete_record_warning))},confirmButton={TextButton(onClick={delete(r);removing=null}){Text(l.s(R.string.delete))}},dismissButton={TextButton(onClick={removing=null}){Text(l.s(R.string.cancel))}})}
    removeSign?.let{r->AlertDialog(onDismissRequest={removeSign=null},text={Text(l.s(R.string.delete_record_warning))},confirmButton={TextButton(onClick={deleteSignature(r);removeSign=null}){Text(l.s(R.string.delete))}},dismissButton={TextButton(onClick={removeSign=null}){Text(l.s(R.string.cancel))}})}
}
@Composable internal fun RecordDialog(l:Labels,initial:HandoverRecord,store:PhotoStore,defaultCurrency:String,close:()->Unit,save:(HandoverRecord)->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var r by rememberSaveable(initial.id,stateSaver=RecordSaver){mutableStateOf(initial)}
    var scanMode by rememberSaveable{mutableStateOf("")}
    var sourceDialog by rememberSaveable{mutableStateOf(false)}
    var capturePath by rememberSaveable{mutableStateOf("")}
    var scanBusy by remember{mutableStateOf(false)}
    var scanError by remember{mutableStateOf(false)}
    var ocrText by remember{mutableStateOf("")}
    var ocrLanguage by rememberSaveable{mutableStateOf(l.context.resources.configuration.locales[0].language.takeIf{it in inventoryOcrLanguages}?: "en")}
    fun scan(uri:Uri){
        val mode=scanMode;val language=ocrLanguage;scanBusy=true;scanError=false
        scope.launch{
            try{
                val result=InventoryScanner(ctx).scan(uri,language.takeIf{mode=="OCR"})
                if(mode=="OCR")ocrText=result else r=r.copy(barcode=result)
            }catch(e:CancellationException){throw e}catch(_:Exception){scanError=true}
            finally{scanBusy=false;if(uri.scheme=="file")uri.path?.let{File(it).delete()}}
        }
    }
    val gallery=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)scan(uri)}
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
        if(capturePath.isNotBlank()){
            val f=File(capturePath);if(ok&&f.length()>0)scan(Uri.fromFile(f))else f.delete();capturePath=""
        }
    }
    @Composable fun field(label:Int,value:String,tag:String="",change:(String)->Unit){OutlinedTextField(value,change,label={Text(l.s(label))},modifier=Modifier.fillMaxWidth().then(if(tag.isNotBlank())Modifier.testTag(tag)else Modifier))}
    val canSave=r.label.isNotBlank()&&r.validInventory()&&!scanBusy
    Dialog(onDismissRequest={if(!scanBusy)close()},properties=DialogProperties(usePlatformDefaultWidth=false,dismissOnClickOutside=false)){
        Surface(Modifier.fillMaxSize()){
            Column(Modifier.fillMaxSize().padding(16.dp).testTag("record-editor"),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text(l.recordKind(r.category),style=MaterialTheme.typography.headlineSmall)
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    field(R.string.name,r.label,"record-name"){r=r.copy(label=it)}
                    when(r.category){
                        RecordKind.KEY.name->{field(R.string.identifier,r.identifier){r=r.copy(identifier=it)};field(R.string.issued,r.issued){r=r.copy(issued=it)};field(R.string.returned,r.returned){r=r.copy(returned=it)}}
                        RecordKind.METER.name->{field(R.string.identifier,r.identifier){r=r.copy(identifier=it)};field(R.string.reading,r.reading){r=r.copy(reading=it)};field(R.string.unit,r.unit){r=r.copy(unit=it)}}
                        else->{
                            Choice(l.s(R.string.inventory_category),listOf("")+InventoryKind.entries.map{it.name},r.inventoryKind,l::inventoryKind,"inventory-kind"){r=r.copy(inventoryKind=it)}
                            field(R.string.inventory_manufacturer,r.manufacturer,"inventory-manufacturer"){r=r.copy(manufacturer=it.take(300))}
                            field(R.string.inventory_model,r.model,"inventory-model"){r=r.copy(model=it.take(300))}
                            field(R.string.inventory_serial,r.serialNumber,"inventory-serial"){r=r.copy(serialNumber=it.take(300))}
                            field(R.string.inventory_barcode,r.barcode,"inventory-barcode"){r=r.copy(barcode=it.take(4096))}
                            OutlinedButton(enabled=!scanBusy,onClick={scanMode="BARCODE";sourceDialog=true},modifier=Modifier.fillMaxWidth().testTag("scan-barcode")){Text(l.s(R.string.inventory_scan_code))}
                            OutlinedButton(enabled=!scanBusy,onClick={scanMode="OCR";sourceDialog=true},modifier=Modifier.fillMaxWidth().testTag("scan-ocr")){Text(l.s(R.string.inventory_scan_text))}
                            if(scanBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
                            if(scanError)Text(l.s(R.string.inventory_scan_failed),color=MaterialTheme.colorScheme.error)
                            field(R.string.identifier,r.identifier){r=r.copy(identifier=it)}
                            field(R.string.quantity,r.quantity){r=r.copy(quantity=it)}
                            ConditionPicker(l,r.condition){r=r.copy(condition=it)}
                            field(R.string.inventory_value,r.estimatedValue,"inventory-value"){r=r.copy(estimatedValue=it.take(40),valueCurrency=if(it.isNotBlank()&&r.valueCurrency.isBlank())defaultCurrency.takeIf{code->code.matches(Regex("[A-Z]{3}"))}.orEmpty() else r.valueCurrency)}
                            field(R.string.currency,r.valueCurrency,"inventory-currency"){r=r.copy(valueCurrency=it.uppercase(java.util.Locale.ROOT).take(3))}
                            if(!r.validInventory())Text(l.s(R.string.inventory_value_invalid),color=MaterialTheme.colorScheme.error)
                        }
                    }
                    DateField(l,recordDateLabel(r),r.recordDate){r=r.copy(recordDate=it)}
                    field(R.string.comment,r.note){r=r.copy(note=it)}
                }
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton(enabled=!scanBusy,onClick=close,modifier=Modifier.weight(1f)){Text(l.s(R.string.cancel))}
                    Button(enabled=canSave,onClick={save(r.copy(label=r.label.trim()))},modifier=Modifier.weight(1f).testTag("save-record")){Text(l.s(R.string.save))}
                }
            }
        }
        if(sourceDialog)AlertDialog(onDismissRequest={sourceDialog=false},title={Text(l.s(if(scanMode=="OCR")R.string.inventory_scan_text else R.string.inventory_scan_code))},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(scanMode=="OCR")Choice(l.s(R.string.language),inventoryOcrLanguages.keys.toList(),ocrLanguage,{languageName(l,it)}){ocrLanguage=it}
                OutlinedButton(onClick={sourceDialog=false;try{val f=store.cameraFile();capturePath=f.path;camera.launch(store.cameraUri(f))}catch(_:Exception){if(capturePath.isNotBlank())File(capturePath).delete();capturePath="";scanError=true}},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.camera))}
                OutlinedButton(onClick={sourceDialog=false;gallery.launch("image/*")},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.gallery))}
            }
        },confirmButton={TextButton(onClick={sourceDialog=false}){Text(l.s(R.string.cancel))}})
        if(ocrText.isNotBlank()){
            val hints=plateHints(ocrText,l.s(R.string.inventory_model),l.s(R.string.inventory_serial))
            AlertDialog(onDismissRequest={ocrText=""},title={Text(l.s(R.string.inventory_scan_text))},text={
                Column(Modifier.verticalScroll(rememberScrollState())){
                    SelectionContainer{Text(ocrText)}
                    if(hints.model.isNotBlank())Text(l.s(R.string.inventory_model)+": "+hints.model)
                    if(hints.serial.isNotBlank())Text(l.s(R.string.inventory_serial)+": "+hints.serial)
                }
            },confirmButton={TextButton(onClick={
                // Keep all user-entered values; only fill empty labelled fields.
                r=r.copy(model=r.model.ifBlank{hints.model},serialNumber=r.serialNumber.ifBlank{hints.serial},note=listOf(r.note,ocrText).filter{it.isNotBlank()}.joinToString("\n"));ocrText=""
            }){Text(l.s(R.string.inventory_use_text))}},dismissButton={TextButton(onClick={ocrText=""}){Text(l.s(R.string.cancel))}})
        }
    }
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
@Composable fun RecordComparison(l:Labels,before:InspectionDetails,after:InspectionDetails,photo:@Composable (Photo)->Unit){
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
        compareRecords(before.records,after.records).forEach{pair->
            val entry=pair.after?:pair.before?:return@forEach
            Text(l.recordKind(entry.category)+" · "+entry.label,style=MaterialTheme.typography.titleMedium)
            if(entry.category==RecordKind.INVENTORY.name)Text(l.change(recordChange(pair.before,pair.after)))
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Column(Modifier.weight(1f)){Text(l.s(R.string.before));pair.before?.let{l.recordLines(it).forEach{(k,v)->Text("$k: $v")};before.photosFor(it.id).forEach{p->photo(p)}}?:Text("—")}
                Column(Modifier.weight(1f)){Text(l.s(R.string.after));pair.after?.let{l.recordLines(it).forEach{(k,v)->Text("$k: $v")};after.photosFor(it.id).forEach{p->photo(p)}}?:Text("—")}
            }
            meterDifference(pair.before,pair.after)?.let{Text(l.s(R.string.reading_difference)+": "+it+" "+entry.unit)}
            HorizontalDivider()
        }
    }
}

private fun recordFields(it:HandoverRecord)=listOf(it.id,it.inspectionId,it.logicalId,it.category,it.label,it.identifier,it.issued,it.returned,it.reading,it.unit,it.quantity,it.condition,it.note,it.recordDate)+it.inventoryValues()
private fun recordFromFields(it:List<String>)=HandoverRecord(it[0],it[1],it[2],it[3],it[4],it[5],it[6],it[7],it[8],it[9],it[10],it[11],it[12],it[13],it[14],it[15],it[16],it[17],it[18],it[19],it[20])
private val RecordSaver=listSaver<HandoverRecord,String>(save={recordFields(it)},restore={recordFromFields(it)})
private val NullableRecordSaver=listSaver<HandoverRecord?,String>(save={it?.let(::recordFields).orEmpty()},restore={if(it.isEmpty())null else recordFromFields(it)})
