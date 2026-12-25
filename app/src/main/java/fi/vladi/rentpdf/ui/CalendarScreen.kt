@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package fi.vladi.rentpdf.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.calendar.Reminders
import fi.vladi.rentpdf.data.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import kotlinx.coroutines.launch

private fun Labels.eventKind(kind:String):String=when(kind){
    "LEASE_START"->s(R.string.lease_start);"LEASE_END"->s(R.string.lease_end)
    "INSPECTION"->s(R.string.calendar_planned_check);"KEYS"->s(R.string.kind_keys)
    "REPAIR"->s(R.string.repair_due);"MAINTENANCE"->s(R.string.calendar_maintenance)
    "CUSTOM"->s(R.string.calendar_custom);else->this.kind(kind)
}
@Composable fun CalendarScreen(l:Labels,repo:Repository,settingsRepo:SettingsRepository,settings:Settings,properties:List<Property>,inspections:List<Inspection>,openInspection:(String)->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    val events by repo.dao.events().collectAsStateWithLifecycle(emptyList())
    val repairs by repo.dao.repairDates().collectAsStateWithLifecycle(emptyList())
    val keys by repo.dao.keyDates().collectAsStateWithLifecycle(emptyList())
    val all=remember(properties,inspections,events,repairs,keys){agenda(properties,inspections,repairs,keys,events)}
    var monthText by rememberSaveable{mutableStateOf(YearMonth.now().toString())}
    var dayText by rememberSaveable{mutableStateOf(DateOnly.today().toString())}
    val month=YearMonth.parse(monthText);val day=LocalDate.parse(dayText)
    var editing by remember{mutableStateOf<CalendarEvent?>(null)}
    var deleting by remember{mutableStateOf<CalendarEvent?>(null)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf(false)}
    fun work(block:suspend ()->Unit){if(busy)return;busy=true;scope.launch{try{block()}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){error=true}finally{busy=false}}}
    fun reminders(enabled:Boolean){work{settingsRepo.setReminders(enabled);Reminders.schedule(ctx,enabled)}}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted)reminders(true)else error=true}
    val locale=l.context.resources.configuration.locales[0]
    val weekStart=WeekFields.of(locale).firstDayOfWeek
    val first=month.atDay(1)
    val offset=(first.dayOfWeek.value-weekStart.value+7)%7
    val start=first.minusDays(offset.toLong())
    val dots=all.groupBy{it.date}
    LazyColumn(Modifier.testTag("calendar-screen"),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)){
        item{
            Card(colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
                Column(Modifier.padding(8.dp)){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        IconButton(enabled=month.year>DateOnly.years.first||month.monthValue>1,onClick={monthText=month.minusMonths(1).toString();dayText=YearMonth.parse(monthText).atDay(1).toString()}){Icon(Icons.Default.ChevronLeft,l.s(R.string.previous))}
                        Text(month.format(DateTimeFormatter.ofPattern("LLLL yyyy",locale)),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,textAlign=TextAlign.Center)
                        IconButton(enabled=month.year<DateOnly.years.last||month.monthValue<12,onClick={monthText=month.plusMonths(1).toString();dayText=YearMonth.parse(monthText).atDay(1).toString()}){Icon(Icons.Default.ChevronRight,l.s(R.string.next))}
                    }
                    Row(Modifier.fillMaxWidth()){repeat(7){i->Text(weekStart.plus(i.toLong()).getDisplayName(TextStyle.SHORT,locale),Modifier.weight(1f),textAlign=TextAlign.Center,style=MaterialTheme.typography.labelSmall)}}
                    repeat(6){w->Row(Modifier.fillMaxWidth()){
                        repeat(7){i->
                            val date=start.plusDays((w*7+i).toLong())
                            val current=YearMonth.from(date)==month
                            val selected=date==day
                            Column(Modifier.weight(1f).heightIn(min=44.dp).background(if(selected)MaterialTheme.colorScheme.primaryContainer else ColorTransparent(),MaterialTheme.shapes.small)
                                .clickable(enabled=current){dayText=date.toString()}.padding(3.dp),horizontalAlignment=Alignment.CenterHorizontally){
                                Text(date.dayOfMonth.toString(),color=if(!current)MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.45f) else MaterialTheme.colorScheme.onSurface)
                                if(dots[date].orEmpty().isNotEmpty())Box(Modifier.size(6.dp).background(MaterialTheme.colorScheme.primary,MaterialTheme.shapes.small))
                            }
                        }
                    }}
                    TextButton(onClick={dayText=DateOnly.today().toString();monthText=YearMonth.from(DateOnly.today()).toString()}){Text(l.s(R.string.calendar_today))}
                }
            }
        }
        item{Row(verticalAlignment=Alignment.CenterVertically){
            Text(l.dateOnly(dayText),style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
            Button(enabled=!busy,onClick={editing=CalendarEvent(propertyId=null,kind=EventKind.CUSTOM.name,title="",date=dayText)},modifier=Modifier.testTag("add-event")){Icon(Icons.Default.Add,null);Text(l.s(R.string.calendar_add))}
        }}
        val daily=dots[day].orEmpty()
        if(daily.isEmpty())item{Text(l.s(R.string.calendar_empty))}
        items(daily,key={it.id}){entry->
            Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
                Column(Modifier.padding(12.dp)){
                    Text(l.eventKind(entry.kind),style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                    if(entry.title.isNotBlank())Text(if(entry.kind=="REPAIR"&&entry.manual==null&&ElementKind.entries.any{it.name==entry.title})l.element(Item(roomId="",logicalId="",kind=entry.title)) else entry.title,style=MaterialTheme.typography.titleMedium)
                    if(entry.propertyName.isNotBlank())Text(entry.propertyName)
                    if(entry.note.isNotBlank())Text(entry.note)
                    entry.manual?.let{e->
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Checkbox(e.done,{work{repo.dao.saveEvent(e.copy(done=it))}},enabled=!busy)
                            Text(l.s(R.string.calendar_done),Modifier.weight(1f))
                            IconButton(enabled=!busy,onClick={editing=e}){Icon(Icons.Default.Edit,l.s(R.string.edit))}
                            IconButton(enabled=!busy,onClick={deleting=e}){Icon(Icons.Default.Delete,l.s(R.string.delete))}
                        }
                    }
                    entry.inspectionId?.let{id->TextButton(onClick={openInspection(id)}){Text(l.s(R.string.open_inspection))}}
                }
            }
        }
        item{
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text(l.s(R.string.calendar_reminders));Text(l.s(R.string.calendar_reminder_note),style=MaterialTheme.typography.bodySmall)}
                Switch(checked=settings.remindersEnabled,onCheckedChange={enabled->if(enabled&&Build.VERSION.SDK_INT>=33&&!Reminders.allowed(ctx))permission.launch(Manifest.permission.POST_NOTIFICATIONS)else reminders(enabled)},enabled=!busy)
            }
        }
        if(error)item{Text(l.s(R.string.failed),color=MaterialTheme.colorScheme.error)}
    }
    editing?.let{event->
        var e by remember(event.id){mutableStateOf(event)}
        AlertDialog(onDismissRequest={editing=null},title={Text(l.s(R.string.calendar_add))},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                SimpleChoice(l.s(R.string.properties),listOf("")+properties.map{it.id},e.propertyId.orEmpty(),{id->properties.find{it.id==id}?.name?:l.s(R.string.none)}){e=e.copy(propertyId=it.ifBlank{null})}
                SimpleChoice(l.s(R.string.check_kind),EventKind.entries.map{it.name},e.kind,l::eventKind){e=e.copy(kind=it)}
                OutlinedTextField(e.title,{e=e.copy(title=it)},label={Text(l.s(R.string.name))},modifier=Modifier.fillMaxWidth().testTag("event-title"))
                DateField(l,R.string.record_date,e.date,allowClear=false){e=e.copy(date=it)}
                OutlinedTextField(e.note,{e=e.copy(note=it)},label={Text(l.s(R.string.comment))},modifier=Modifier.fillMaxWidth())
            }
        },confirmButton={TextButton(enabled=e.title.isNotBlank()&&DateOnly.valid(e.date)&&!busy,onClick={val value=e.copy(title=e.title.trim());work{repo.dao.saveEvent(value);dayText=value.date;monthText=YearMonth.from(LocalDate.parse(value.date)).toString()};editing=null},modifier=Modifier.testTag("save-event")){Text(l.s(R.string.save))}},dismissButton={TextButton(onClick={editing=null}){Text(l.s(R.string.cancel))}})
    }
    deleting?.let{e->AlertDialog(onDismissRequest={deleting=null},text={Text(l.s(R.string.calendar_delete))},confirmButton={TextButton(onClick={work{repo.dao.deleteEvent(e)};deleting=null}){Text(l.s(R.string.delete))}},dismissButton={TextButton(onClick={deleting=null}){Text(l.s(R.string.cancel))}})}
}
private fun ColorTransparent()=androidx.compose.ui.graphics.Color.Transparent

@Composable internal fun SimpleChoice(label:String,values:List<String>,selected:String,display:(String)->String,choose:(String)->Unit){
    var expanded by remember{mutableStateOf(false)}
    Column{Text(label,style=MaterialTheme.typography.labelMedium);Box{
        OutlinedButton(onClick={expanded=true},modifier=Modifier.fillMaxWidth()){Text(display(selected),Modifier.weight(1f));Icon(Icons.Default.ArrowDropDown,null)}
        DropdownMenu(expanded,{expanded=false}){values.forEach{v->DropdownMenuItem(text={Text(display(v))},onClick={choose(v);expanded=false})}}
    }}
}
