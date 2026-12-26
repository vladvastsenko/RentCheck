package fi.vladi.rentpdf.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.media.PhotoStore
import kotlinx.coroutines.flow.map

internal fun Labels.inspectionChoice(i:Inspection):String =
    kind(i.kind)+" · "+dateOnly(i.observedDate.ifBlank{DateOnly.fromTimestamp(i.createdAt)})+
        " · "+s(if(i.completedAt==null)R.string.draft else R.string.completed)+
        (if(i.revision>1)" · "+s(R.string.revision_number,i.revision)else "")+
        " · "+s(R.string.added_date)+": "+date(i.createdAt)

@Composable internal fun ComparisonPicker(l:Labels,properties:List<Property>,inspections:List<Inspection>,
    initialProperty:String,initialBefore:String,initialAfter:String,
    open:(String,String,String)->Unit,newCheck:(String)->Unit){
    var property by rememberSaveable{mutableStateOf(initialProperty)}
    var beforeId by rememberSaveable{mutableStateOf(initialBefore)}
    var afterId by rememberSaveable{mutableStateOf(initialAfter)}
    val pid=property.takeIf{id->properties.any{it.id==id}}
        ?:properties.firstOrNull{p->inspections.count{it.propertyId==p.id}>=2}?.id
        ?:properties.firstOrNull()?.id.orEmpty()
    val choices=remember(inspections,pid){comparisonChoices(inspections,pid)}
    val after=choices.find{it.id==afterId}?:defaultComparisonAfter(choices)
    val before=after?.let{a->choices.find{it.id==beforeId&&it.id!=a.id}?:defaultComparisonBefore(choices,a)}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=16.dp).testTag("compare-picker"),verticalArrangement=Arrangement.spacedBy(14.dp)){
        Text(l.s(R.string.comparison_choose))
        if(properties.isEmpty()){
            Text(l.s(R.string.no_properties))
            Button(onClick={newCheck("")},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.new_check))}
        }else{
            Choice(l.s(R.string.properties),properties.map{it.id},pid,{id->properties.find{it.id==id}?.let{p->listOf(p.name,p.address).filter{it.isNotBlank()}.distinct().joinToString(" · ")}.orEmpty()},"compare-property"){property=it;beforeId="";afterId=""}
            if(choices.size<2){
                Text(l.s(R.string.comparison_need_two),modifier=Modifier.testTag("compare-need-two"))
                Button(onClick={newCheck(pid)},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.new_check))}
            }else if(after!=null&&before!=null){
                // Each control excludes the other selected check; switching either is always read-only.
                Choice(l.s(R.string.before),choices.filter{it.id!=after.id}.map{it.id},before.id,{id->l.inspectionChoice(choices.first{it.id==id})},"compare-before"){beforeId=it;afterId=after.id;property=pid}
                Choice(l.s(R.string.after),choices.filter{it.id!=before.id}.map{it.id},after.id,{id->l.inspectionChoice(choices.first{it.id==id})},"compare-after"){afterId=it;beforeId=before.id;property=pid}
                // Enable swapping when the only two checks were chosen in reverse order.
                OutlinedButton(onClick={beforeId=after.id;afterId=before.id;property=pid},modifier=Modifier.fillMaxWidth().testTag("compare-swap")){Text(l.s(R.string.comparison_swap))}
                if(before.completedAt==null||after.completedAt==null)Text(l.s(R.string.comparison_draft_note),color=MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick={open(pid,before.id,after.id)},modifier=Modifier.fillMaxWidth().testTag("compare-show")){Text(l.s(R.string.comparison))}
            }
        }
    }
}

private data class PairLoad(val id:String,val details:InspectionDetails?)
@Composable internal fun ComparisonPair(l:Labels,repo:Repository,beforeId:String,afterId:String,
    content:@Composable (InspectionDetails,InspectionDetails)->Unit){
    val a by remember(beforeId){repo.dao.details(beforeId).map{PairLoad(beforeId,it)}}.collectAsStateWithLifecycle(null)
    val b by remember(afterId){repo.dao.details(afterId).map{PairLoad(afterId,it)}}.collectAsStateWithLifecycle(null)
    val before=a?.takeIf{it.id==beforeId}
    val after=b?.takeIf{it.id==afterId}
    if(before==null||after==null){Box(Modifier.fillMaxWidth().padding(24.dp),contentAlignment=Alignment.Center){CircularProgressIndicator()};return}
    val x=before.details;val y=after.details
    if(x==null||y==null||beforeId==afterId||x.inspection.propertyId!=y.inspection.propertyId){
        Text(l.s(R.string.comparison_need_two),Modifier.padding(16.dp));return
    }
    content(x,y)
}

@Composable internal fun CompareScreen(l:Labels,before:InspectionDetails,after:InspectionDetails,store:PhotoStore,extended:Boolean,pdf:()->Unit){
    val rows=remember(before,after){compare(before,after)}
    val counts=remember(rows){rows.groupingBy{it.change}.eachCount()}
    var filter by rememberSaveable(before.inspection.id,after.inspection.id){mutableStateOf("")}
    val visible=if(filter.isEmpty())rows else rows.filter{it.change.name==filter}
    LazyColumn(Modifier.testTag("compare-results"),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)){
        item{
            Text(after.inspection.propertyName,style=MaterialTheme.typography.headlineSmall)
            if(after.inspection.address.isNotBlank())Text(after.inspection.address)
            Text(l.s(R.string.before)+": "+l.inspectionChoice(before.inspection),modifier=Modifier.testTag("compare-before-summary"))
            Text(l.s(R.string.after)+": "+l.inspectionChoice(after.inspection),modifier=Modifier.testTag("compare-after-summary"))
            if(before.inspection.completedAt==null||after.inspection.completedAt==null)Text(l.s(R.string.comparison_draft_note),color=MaterialTheme.colorScheme.primary)
            Text(l.s(R.string.neutral_note),style=MaterialTheme.typography.bodySmall)
            Text(l.s(R.string.comparison_matching_note),style=MaterialTheme.typography.bodySmall)
        }
        if(extended)item{Button(onClick=pdf,modifier=Modifier.fillMaxWidth().testTag("compare-pdf")){Text(l.s(R.string.pdf_report))}}
        if(rows.isNotEmpty())item{
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(l.s(R.string.before_after),style=MaterialTheme.typography.titleLarge)
                Change.entries.filter{counts.containsKey(it)}.forEach{c->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        Text(l.change(c),Modifier.weight(1f),color=if(c==Change.NEW_DAMAGE)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(counts.getValue(c).toString())
                    }
                }
                Choice(l.s(R.string.comparison),listOf("")+Change.entries.filter{it in counts}.map{it.name},filter,{if(it.isEmpty())l.s(R.string.comparison_all)else l.change(Change.valueOf(it))},"compare-filter"){filter=it}
            }
        }
        if(rows.isEmpty()&&before.records.isEmpty()&&after.records.isEmpty())item{Text(l.s(R.string.comparison_empty),modifier=Modifier.testTag("compare-empty"))}
        items(visible){r->
            Card(Modifier.fillMaxWidth().testTag("compare-row-"+(r.after?:r.before)!!.item.kind),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(l.room(r.room.kind,r.room.name)+" · "+l.element((r.after?:r.before)!!.item),style=MaterialTheme.typography.titleMedium)
                    Text(l.change(r.change),color=if(r.change==Change.NEW_DAMAGE)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Column(Modifier.weight(1f)){Text(l.s(R.string.before),style=MaterialTheme.typography.labelLarge);ComparisonDetails(l,r.before)}
                        Column(Modifier.weight(1f)){Text(l.s(R.string.after),style=MaterialTheme.typography.labelLarge);ComparisonDetails(l,r.after)}
                    }
                    val left=r.before?.photos.orEmpty();val right=r.after?.photos.orEmpty()
                    repeat(maxOf(left.size,right.size)){i->
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Column(Modifier.weight(1f)){left.getOrNull(i)?.let{PhotoView(l,store,it)}?:Text("—")}
                            Column(Modifier.weight(1f)){right.getOrNull(i)?.let{PhotoView(l,store,it)}?:Text("—")}
                        }
                    }
                }
            }
        }
        if(before.records.isNotEmpty()||after.records.isNotEmpty())item{
            Text(l.s(R.string.handover),style=MaterialTheme.typography.titleLarge)
            RecordComparison(l,before,after){p->PhotoView(l,store,p)}
        }
    }
}
@Composable private fun ComparisonDetails(l:Labels,value:ItemPhotos?){
    val i=value?.item
    if(i==null){Text("—");return}
    Text(l.condition(i.condition))
    if(i.comment.isNotBlank())Text(i.comment)
    if(i.damageSize.isNotBlank())Text(l.s(R.string.damage_size)+": "+i.damageSize)
    if(i.needsRepair)Text(l.s(R.string.repair_needed))
    if(i.repairCost.isNotBlank())Text(l.s(R.string.repair_cost)+": "+i.repairCost)
    if(i.repairDue.isNotBlank())Text(l.s(R.string.repair_due)+": "+l.dateOnly(i.repairDue))
    if(i.repairStatus.isNotBlank())Text(l.s(R.string.repair_status)+": "+i.repairStatus)
}
