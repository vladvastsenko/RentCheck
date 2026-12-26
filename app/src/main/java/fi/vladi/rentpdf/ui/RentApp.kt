@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package fi.vladi.rentpdf.ui

import android.content.ActivityNotFoundException
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import android.util.Log
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.vladi.rentpdf.BuildConfig
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.*
import fi.vladi.rentpdf.media.PhotoStore
import fi.vladi.rentpdf.media.PhotoMark
import kotlinx.coroutines.*
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun RentApp(repo:Repository,settingsRepo:SettingsRepository,settings:Settings,l:Labels,store:PhotoStore,incoming:Uri?=null,entitlement:Entitlement=PrototypeEntitlements.current(),appLock:fi.vladi.rentpdf.security.AppLock?=null,showInitialWelcome:Boolean=true,consumed:()->Unit={}){
    val properties by repo.dao.properties().collectAsStateWithLifecycle(initialValue=emptyList())
    val inspections by repo.dao.inspections().collectAsStateWithLifecycle(initialValue=emptyList())
    val templates by repo.dao.inspectionTemplates().collectAsStateWithLifecycle(initialValue=emptyList())
    val propertyIds=properties.map{it.id}
    val activeIds=entitlement.activeIds(propertyIds,settings.activePropertyId)
    val canCreate=entitlement.canCreateProperty(propertyIds,settings.activePropertyId)
    val activeProperties=properties.filter{it.id in activeIds}
    LaunchedEffect(entitlement.plan,propertyIds,settings.activePropertyId){
        if(entitlement.plan==Plan.FREE&&settings.activePropertyId==null)propertyIds.firstOrNull()?.let{settingsRepo.initializeActiveProperty(it)}
    }
    var page by rememberSaveable{mutableStateOf("home")}
    var templateEditId by rememberSaveable{mutableStateOf("")}
    var templateSeedName by rememberSaveable{mutableStateOf("")}
    var templateSeedLayout by rememberSaveable{mutableStateOf("[]")}
    var templateRoomId by rememberSaveable{mutableStateOf("")}
    var templateReturn by rememberSaveable{mutableStateOf("templates")}
    var templateDirty by remember{mutableStateOf(false)}
    var planReturn by rememberSaveable{mutableStateOf("home")}
    var documentsProperty by rememberSaveable{mutableStateOf<String?>(null)}
    var propertyId by rememberSaveable{mutableStateOf("")}
    var exchangeSource by rememberSaveable{mutableStateOf<String?>(null)}
    var inspectionId by rememberSaveable{mutableStateOf("")}
    var compareProperty by rememberSaveable{mutableStateOf("")}
    var compareBefore by rememberSaveable{mutableStateOf("")}
    var compareAfter by rememberSaveable{mutableStateOf("")}
    var compareReturn by rememberSaveable{mutableStateOf("home")}
    var roomId by rememberSaveable{mutableStateOf("")}
    var itemId by rememberSaveable{mutableStateOf("")}
    var splash by rememberSaveable{mutableStateOf(showInitialWelcome)}
    var busy by remember{mutableStateOf(false)}
    var itemDirty by remember{mutableStateOf(false)}
    var discardDialog by remember{mutableStateOf(false)}
    LaunchedEffect(incoming,busy,page){if(incoming!=null&&!busy&&page=="home"){exchangeSource=null;page="exchange"}}
    val scope=rememberCoroutineScope()
    val snackbar=remember{SnackbarHostState()}
    fun act(block:suspend ()->Unit){
        if(busy)return
        busy=true
        scope.launch{try{block()}catch(e:CancellationException){throw e}catch(e:Exception){if(BuildConfig.DEBUG)Log.e("RentPDF","Operation failed",e);scope.launch{snackbar.showSnackbar(l.s(if(e is PropertyLimitException)R.string.plan_limit else R.string.failed))}}finally{busy=false}}
    }
    fun showPlans(){if(page!="plans"){planReturn=page;page="plans"}}
    fun createProperty(p:Property){act{
        repo.createProperty(p,entitlement,settingsRepo.values.first().activePropertyId)
        if(entitlement.plan==Plan.FREE)settingsRepo.setActiveProperty(p.id)
    }}
    fun selectActive(id:String){act{
        check(entitlement.plan==Plan.FREE)
        val current=repo.dao.propertyIds()
        check(id.isEmpty() || id in current)
        if(id.isNotEmpty()&&entitlement.activeIds(current,settingsRepo.values.first().activePropertyId).isNotEmpty())throw PropertyLimitException()
        settingsRepo.setActiveProperty(id)
    }}
    fun openComparison(after:Inspection?=null,returnTo:String="home"){
        compareProperty=after?.propertyId.orEmpty()
        compareBefore=after?.baselineId.orEmpty()
        compareAfter=after?.id.orEmpty()
        compareReturn=returnTo
        page="compare"
    }
    fun editTemplate(value:InspectionTemplate,returnTo:String="templates"){
        templateEditId=value.id;templateSeedName=value.name;templateSeedLayout=value.layout
        templateRoomId="";templateReturn=returnTo;templateDirty=false;page="template_edit"
    }
    fun back(force:Boolean=false){
        if(page=="template_edit"&&templateRoomId.isNotEmpty()){templateRoomId="";return}
        if(page=="template_edit"&&templateDirty&&!force){discardDialog=true;return}
        if(page=="template_edit"){templateDirty=false;page=templateReturn;return}
        if(page=="item"&&itemDirty&&!force){discardDialog=true;return}
        itemDirty=false
        page=when(page){"property"->"properties";"property_photos"->"property";"inspection"->"history";"room"->"inspection";"item"->"room";"compare"->compareReturn;"compare_detail"->"compare";"compare_pdf"->"compare_detail";"handover"->"inspection";"pdf"->"inspection";"plans"->planReturn;"documents"->if(documentsProperty!=null)"property" else "home";"backup","pdf_profile"->"settings";else->"home"}
    }
    LaunchedEffect(Unit){if(splash){if(showInitialWelcome)delay(2000);splash=false}}
    BackHandler(enabled=!splash&&page!="home"){if(!busy)back()}
    if(splash&&showInitialWelcome){BrandWelcome(l,settings.name);return}
    if(incoming!=null&&!busy&&page!="home"&&page!="exchange"&&page!="lease")AlertDialog(
        onDismissRequest=consumed,title={Text(l.s(R.string.exchange_import))},
        text={Text(l.s(R.string.exchange_open_received))},
        confirmButton={TextButton(onClick={itemDirty=false;templateDirty=false;discardDialog=false;exchangeSource=null;page="exchange"}){Text(l.s(R.string.exchange_import))}},
        dismissButton={TextButton(onClick=consumed){Text(l.s(R.string.cancel))}})
    if(discardDialog)Confirm(l,l.s(R.string.discard_changes)){yes->discardDialog=false;if(yes)back(true)}
    val property=properties.find{it.id==propertyId}
    val current=inspections.find{it.id==inspectionId}
    val loaded by remember(inspectionId){repo.dao.details(inspectionId).map{InspectionLoad(inspectionId,it)}}.collectAsStateWithLifecycle(initialValue=null)
    val details=loaded?.takeIf{it.id==inspectionId}?.details
    val title=when(page){"properties"->l.s(R.string.properties);"new"->l.s(R.string.new_check);"property"->property?.name.orEmpty();"property_photos"->l.s(R.string.photos);"history"->l.s(R.string.history);"inspection"->current?.let{l.kind(it.kind)}.orEmpty();"room"->details?.rooms?.find{it.room.id==roomId}?.room?.let{l.room(it.kind,it.name)}.orEmpty();"item"->details?.rooms?.find{it.room.id==roomId}?.items?.find{it.item.id==itemId}?.item?.let(l::element)?:l.s(R.string.element);"compare","compare_detail"->l.s(R.string.comparison);"handover"->l.s(R.string.handover);"pdf","compare_pdf"->l.s(R.string.pdf_report);"exchange"->l.s(R.string.exchange_title);"lease"->l.s(R.string.lease_agreement);"settings"->l.s(R.string.settings);"templates","template_edit"->l.s(R.string.templates_title);"plans"->l.s(R.string.plan_title);"documents"->l.s(R.string.documents);"calendar"->l.s(R.string.calendar);"backup"->l.s(R.string.backup_title);"pdf_profile"->l.s(R.string.pdf_profile);else->"RentPDF"}
    Scaffold(containerColor=MaterialTheme.colorScheme.background,topBar={
        TopAppBar(title={
            Row(verticalAlignment=Alignment.CenterVertically){
                if(page=="home"){Image(painterResource(R.drawable.rentpdf_icon),contentDescription=null,modifier=Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)));Spacer(Modifier.width(10.dp))}
                Text(title)
            }
        },colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.surface),navigationIcon={if(page!="home")IconButton(onClick={if(!busy)back()},modifier=Modifier.testTag("navigate-back")){Icon(Icons.AutoMirrored.Filled.ArrowBack,l.s(R.string.back))}},actions={
            // The profile/plan control never replaces the working screen, particularly signing.
            if(page in setOf("home","properties","settings","plans")){
                TextButton(enabled=!busy&&page!="plans",onClick=::showPlans,modifier=Modifier.testTag("open-plans")){
                    if(entitlement.premium)PremiumCrown()
                    Text(l.s(when(entitlement.plan){Plan.FREE->R.string.plan_free;Plan.PERSONAL->R.string.plan_personal;Plan.PREMIUM->R.string.premium}),color=if(entitlement.premium)premiumGold()else MaterialTheme.colorScheme.primary)
                }
            }else if(entitlement.premium)Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(end=16.dp)){PremiumCrown();Text(l.s(R.string.premium),color=premiumGold())}
        })
    },snackbarHost={SnackbarHost(snackbar)}){padding->
        Box(Modifier.fillMaxSize().padding(padding),contentAlignment=Alignment.TopCenter){
            Column(Modifier.widthIn(max=760.dp).fillMaxWidth().padding(horizontal=16.dp)){
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                if(page in setOf("inspection","room","item","handover","pdf")&&details==null){
                    if(loaded?.id==inspectionId){Text(l.s(R.string.no_checks),Modifier.padding(16.dp));TextButton(onClick={page="history"}){Text(l.s(R.string.history))}}
                    else Box(Modifier.fillMaxWidth().padding(24.dp),contentAlignment=Alignment.Center){CircularProgressIndicator()}
                }
                when(page){
                    "home"->Home(l,settings,properties.size,inspections.size){exchangeSource=null;documentsProperty=null;if(it=="compare")openComparison()else page=it}
                    "properties"->Properties(l,properties,entitlement,activeIds,canCreate,busy,::createProperty,{propertyId=it;page="property"},::selectActive,::showPlans)
                    "property"->if(property!=null)PropertyScreen(l,repo,property,inspections.filter{it.propertyId==property.id},property.id in activeIds,::act,{page="new"},{inspectionId=it;page="inspection"},{documentsProperty=property.id;page="documents"},{page="property_photos"})
                    "property_photos"->property?.let{PropertyPhotosScreen(l,repo,it,store,it.id in activeIds){busy=it}}
                    "new"->NewCheck(l,activeProperties,properties.isNotEmpty(),canCreate,inspections,propertyId,busy,if(entitlement.permits(Feature.TEMPLATES))templates else emptyList(),::createProperty,{page="properties"}){p,k,b,date,t->act{inspectionId=repo.start(p,k,b,date,entitlement,settingsRepo.values.first().activePropertyId,t);propertyId=p;page="inspection"}}
                    "history"->History(l,inspections){inspectionId=it;page="inspection"}
                    "templates"->TemplatesList(l,templates,entitlement.permits(Feature.TEMPLATES),busy,
                        {editTemplate(InspectionTemplate(name="",layout="[]"))},
                        {editTemplate(it)},
                        {v->editTemplate(InspectionTemplate(name=v.name,layout=TemplateCodec.encode(TemplateCodec.decode(v.layout).map{it.duplicate()})))},
                        {id->act{repo.deleteTemplate(id)}},::showPlans)
                    "template_edit"->if(entitlement.permits(Feature.TEMPLATES)&&templateEditId.isNotEmpty()){
                        TemplateEditor(l,InspectionTemplate(templateEditId,templateSeedName,templateSeedLayout),templateRoomId,busy,{templateRoomId=it},{templateDirty=it}){value->act{
                            repo.saveTemplate(value,entitlement);templateDirty=false;templateRoomId="";page=templateReturn
                        }}
                    }else Text(l.s(R.string.template_premium))
                    "inspection"->details?.let{d->InspectionScreen(l,d,busy,{roomId=it;page="room"},{act{repo.finish(d.inspection.id)}},{openComparison(d.inspection,"inspection")},{page="handover"},{act{inspectionId=repo.revise(d.inspection.id);page="inspection"}},{page="pdf"},{exchangeSource=d.inspection.id;page="exchange"},{kind,name->act{roomId=repo.addInspectionRoom(d.inspection.id,kind,name);page="room"}},{date->act{repo.setInspectionDate(d.inspection.id,date)}},
                        {id,name->act{repo.renameInspectionRoom(id,name)}},
                        {id,name->act{roomId=repo.copyInspectionRoom(id,name);page="room"}},
                        {id->act{val (originals,annotations)=repo.removeInspectionRoom(id);originals.forEach(store::discard);annotations.forEach(store::discardAnnotation)}},
                        if(entitlement.permits(Feature.TEMPLATES)){{act{
                            val layout=TemplateCodec.encode(TemplateCodec.fromInspection(d))
                            TemplateCodec.decode(layout)
                            editTemplate(InspectionTemplate(name="",layout=layout),"inspection")
                        }}}else null)}
                    "room"->details?.let{d->
                        val r=d.rooms.find{it.room.id==roomId}
                        if(r==null)Box(Modifier.fillMaxWidth().padding(24.dp),contentAlignment=Alignment.Center){CircularProgressIndicator()}
                        else RoomScreen(l,r,d.inspection.completedAt!=null,busy,{itemId=it;itemDirty=false;page="item"},{name->act{repo.addItem(r.room.id,name)}})
                    }
                    "item"->details?.takeIf{it.inspection.id==inspectionId}?.let{d->d.rooms.find{it.room.id==roomId}?.items?.find{it.item.id==itemId}?.let{item->ItemScreen(l,item,d.inspection.completedAt!=null,store,busy,{v->act{repo.update(v)}},{uri->act{val photo=store.importPhoto(item.item.id,uri);try{repo.addPhoto(photo)}catch(e:Throwable){store.discard(photo);throw e}}},{act{val photos=repo.removeItem(item.item);photos.forEach(store::discard);item.photos.mapNotNull{it.annotation}.distinct().forEach{if(repo.dao.annotationReferences(it)==0)store.discardAnnotation(it)};itemDirty=false;page="room"}},{scope.launch{snackbar.showSnackbar(l.s(R.string.failed))}},{itemDirty=it},{p->act{if(repo.removePhoto(p))store.discard(p);p.annotation?.let{if(repo.dao.annotationReferences(it)==0)store.discardAnnotation(it)}}},{p,marks->act{
                        val updated=store.withMarks(p,marks)
                        val stale=try{repo.savePhotoMarks(p,updated)}
                        catch(t:Throwable){updated.annotation?.takeIf{it!=p.annotation}?.let(store::discardAnnotation);throw t}
                        stale?.let(store::discardAnnotation)
                    }})}}
                    "handover"->details?.takeIf{it.inspection.id==inspectionId}?.let{d->HandoverScreen(l,d,busy,store,properties.find{it.id==d.inspection.propertyId}?.currency.orEmpty(),{v->act{repo.saveRecord(v)}},{v->act{repo.removeRecord(v).forEach(store::discard)}},{exchangeSource=d.inspection.id;page="exchange"},{v->act{repo.removeSignature(v)}},
                        {id,uri->act{val photo=store.importPhoto(id,uri);try{repo.addRecordPhoto(photo)}catch(t:Throwable){store.discard(photo);throw t}}},
                        {p->act{if(repo.removeRecordPhoto(p))store.discard(p)}},{scope.launch{snackbar.showSnackbar(l.s(R.string.failed))}})}
                    "pdf"->details?.takeIf{it.inspection.id==inspectionId}?.let{d->PdfScreen(l,settings,d,repo,store,entitlement){busy=it}}
                    "compare"->ComparisonPicker(l,properties,inspections,compareProperty,compareBefore,compareAfter,
                        {pid,before,after->compareProperty=pid;compareBefore=before;compareAfter=after;page="compare_detail"},
                        {pid->propertyId=pid;page="new"})
                    "compare_detail","compare_pdf"->ComparisonPair(l,repo,compareBefore,compareAfter){
                        before,after->
                        if(page=="compare_pdf")PdfScreen(l,settings,after,repo,store,entitlement,before){busy=it}
                        else CompareScreen(l,before,after,store,entitlement.permits(Feature.EXTENDED_COMPARISON,after.inspection.propertyId)){page="compare_pdf"}
                    }
                    "settings"->SettingsScreen(l,settings,entitlement,appLock,{page="backup"},{page="pdf_profile"}){value->act{settingsRepo.save(value)}}
                    "plans"->PlansScreen(l,entitlement)
                    "exchange","lease"->key(page){ExchangeScreen(l,repo,store,settings,if(page=="lease")null else exchangeSource,incoming,entitlement,consumed,leaseMode=page=="lease",properties=properties,onPlans={showPlans()}){busy=it}}
                    "documents"->DocumentsScreen(l,repo,properties,documentsProperty){busy=it}
                    "calendar"->CalendarScreen(l,repo,settingsRepo,settings,properties,inspections){inspectionId=it;page="inspection"}
                    "backup"->BackupScreen(l,entitlement,settingsRepo) { busy=it }
                    "pdf_profile"->PdfProfileScreen(l,settings.pdfProfile,busy){value->act{
                        settingsRepo.savePdfProfile(value)
                        withContext(Dispatchers.IO){fi.vladi.rentpdf.pdf.LogoStore(l.context.applicationContext).pruneExcept(value.logo)}
                        page="settings"
                    }}
                }
            }
        }
    }
}
/** Preserve the uploaded artwork without cropping, including on an unfolded or landscape display. */
@Composable internal fun BrandWelcome(l:Labels,name:String,actions:@Composable ()->Unit={}){
    Surface(color=MaterialTheme.colorScheme.background,modifier=Modifier.fillMaxSize().testTag("brand-welcome")){
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)){
            val greeting:@Composable ()->Unit={
                Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Text(if(name.isBlank())l.s(R.string.welcome)else l.s(R.string.welcome_name,name),style=MaterialTheme.typography.headlineSmall,textAlign=TextAlign.Center,color=MaterialTheme.colorScheme.primary)
                    Text(l.s(R.string.home_intro),style=MaterialTheme.typography.bodyMedium,textAlign=TextAlign.Center)
                    Text("VLADI Mobile Tools & Vision",style=MaterialTheme.typography.labelSmall,textAlign=TextAlign.Center)
                    actions()
                }
            }
            if(maxWidth>maxHeight){
                Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(18.dp)){
                    Image(painterResource(R.drawable.rentpdf_welcome),contentDescription=l.s(R.string.app_name),modifier=Modifier.weight(1f).fillMaxHeight().testTag("welcome-art"),contentScale=ContentScale.Fit)
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center){greeting()}
                }
            }else{
                Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Image(painterResource(R.drawable.rentpdf_welcome),contentDescription=l.s(R.string.app_name),modifier=Modifier.weight(1f).widthIn(max=480.dp).fillMaxWidth().testTag("welcome-art"),contentScale=ContentScale.Fit)
                    greeting()
                }
            }
        }
    }
}

private data class InspectionLoad(val id:String,val details:InspectionDetails?)
@Composable private fun Home(l:Labels,settings:Settings,propertyCount:Int,checkCount:Int,open:(String)->Unit){
    LazyColumn(Modifier.testTag("home-screen"),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(vertical=12.dp)){
        item {
            Text(if(settings.name.isNotBlank())l.s(R.string.welcome_name,settings.name)else l.s(R.string.home_intro),style=MaterialTheme.typography.headlineSmall)
            Text(l.s(R.string.summary_counts,propertyCount,checkCount),color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { Button(onClick={open("new")},modifier=Modifier.fillMaxWidth().height(56.dp).testTag("new-check")){Icon(Icons.Default.Add,null);Spacer(Modifier.width(8.dp));Text(l.s(R.string.new_check))} }
        item{HomeCard(l.s(R.string.properties),Icons.Default.Home,MaterialTheme.colorScheme.secondary,"home-properties"){open("properties")}}
        item{HomeCard(l.s(R.string.templates_title),Icons.Default.Checklist,MaterialTheme.colorScheme.primary,"home-templates"){open("templates")}}
        item{HomeCard(l.s(R.string.history),Icons.AutoMirrored.Filled.List,Color(0xFF4168A3)){open("history")}}
        item{HomeCard(l.s(R.string.comparison),Icons.AutoMirrored.Filled.CompareArrows,Color(0xFF8A5EAE),"home-compare"){open("compare")}}
        item{HomeCard(l.s(R.string.exchange_title),Icons.Default.Edit,MaterialTheme.colorScheme.primary){open("exchange")}}
        item{HomeCard(l.s(R.string.lease_agreement)+" · "+l.s(R.string.premium),Icons.Default.Description,Color(0xFFB88A28)){open("lease")}}
        item{HomeCard(l.s(R.string.documents),Icons.Default.Description,Color(0xFFB36B25),"home-documents"){open("documents")}}
        item{HomeCard(l.s(R.string.calendar),Icons.Default.DateRange,Color(0xFF668347),"home-calendar"){open("calendar")}}
        item{HomeCard(l.s(R.string.settings),Icons.Default.Settings,Color(0xFF52686C),"home-settings"){open("settings")}}
        item{Text("VLADI Mobile Tools & Vision · vladi.fi",style=MaterialTheme.typography.labelSmall)}
    }
}
@Composable private fun HomeCard(title:String,icon:ImageVector,color:Color,tag:String="",onClick:()->Unit){
    Card(onClick=onClick,modifier=Modifier.fillMaxWidth().then(if(tag.isNotBlank())Modifier.testTag(tag) else Modifier),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
        Row(Modifier.padding(18.dp),verticalAlignment=Alignment.CenterVertically){Icon(icon,null,tint=if(MaterialTheme.colorScheme.background.luminance()<.5f&&color.luminance()<.35f)lerp(color,Color.White,.35f)else color,modifier=Modifier.size(30.dp));Spacer(Modifier.width(16.dp));Text(title,style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f));Icon(Icons.Default.ChevronRight,null)}
    }
}
@Composable private fun Properties(l:Labels,properties:List<Property>,entitlement:Entitlement,activeIds:Set<String>,canCreate:Boolean,busy:Boolean,save:(Property)->Unit,open:(String)->Unit,selectActive:(String)->Unit,plans:()->Unit){
    var editing by remember{mutableStateOf(false)}
    var archive by remember{mutableStateOf<String?>(null)}
    LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)){
        item{
            if(canCreate)Button(enabled=!busy,onClick={editing=true},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.add_property))}
            else{
                Text(l.s(if(entitlement.plan==Plan.PERSONAL)R.string.plan_one_property else R.string.plan_limit),style=MaterialTheme.typography.bodyMedium)
                OutlinedButton(enabled=!busy,onClick=plans,modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.plan_title))}
            }
        }
        if(properties.isEmpty())item{Text(l.s(R.string.no_properties))}
        items(properties,key={it.id}){p->
            val active=p.id in activeIds
            Card(onClick={open(p.id)},modifier=Modifier.fillMaxWidth()){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text(p.name,style=MaterialTheme.typography.titleLarge)
                    if(p.address.isNotBlank())Text(p.address)
                    if(!entitlement.premium){
                        Text(l.s(if(active)R.string.plan_active else R.string.exchange_archived),color=if(active)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        if(entitlement.plan==Plan.FREE){
                            if(active)TextButton(enabled=!busy,onClick={archive=p.id}){Text(l.s(R.string.plan_archive))}
                            else if(activeIds.isEmpty())OutlinedButton(enabled=!busy,onClick={selectActive(p.id)}){Text(l.s(R.string.plan_activate))}
                        }
                    }
                }
            }
        }
    }
    if(editing)PropertyDialog(l,null,{editing=false}){save(it);editing=false}
    archive?.let{Confirm(l,l.s(R.string.plan_archive_confirm)){yes->archive=null;if(yes)selectActive("")}}
}
@Composable private fun PropertyDialog(l:Labels,existing:Property?,dismiss:()->Unit,save:(Property)->Unit){
    val init=remember{existing?:Property(name="")}
    var p by remember{mutableStateOf(init)}
    AlertDialog(onDismissRequest=dismiss,title={Text(l.s(if(existing==null)R.string.add_property else R.string.edit))},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Field(l.s(R.string.name),p.name,Modifier.testTag("property-name")){p=p.copy(name=it)}
            Field(l.s(R.string.address),p.address){p=p.copy(address=it)}
            Field(l.s(R.string.property_type),p.type){p=p.copy(type=it)}
            Field(l.s(R.string.area),p.area){p=p.copy(area=it)}
            Field(l.s(R.string.owner),p.owner){p=p.copy(owner=it)}
            Field(l.s(R.string.tenant),p.tenant){p=p.copy(tenant=it)}
            Field(l.s(R.string.contact),p.contact){p=p.copy(contact=it)}
            DateField(l,R.string.lease_start,p.leaseStart,Modifier.testTag("lease-start")){p=p.copy(leaseStart=it)}
            DateField(l,R.string.lease_end,p.leaseEnd,Modifier.testTag("lease-end")){p=p.copy(leaseEnd=it)}
            Field(l.s(R.string.deposit),p.deposit){p=p.copy(deposit=it)}
            Field(l.s(R.string.currency),p.currency){p=p.copy(currency=it)}
        }
    },confirmButton={TextButton(enabled=p.name.isNotBlank(),onClick={save(p.copy(name=p.name.trim()))},modifier=Modifier.testTag("save-property")){Text(l.s(R.string.save))}},dismissButton={TextButton(onClick=dismiss){Text(l.s(R.string.cancel))}})
}
@Composable private fun Field(label:String,value:String,modifier:Modifier=Modifier,change:(String)->Unit){OutlinedTextField(value,change,label={Text(label)},modifier=modifier.fillMaxWidth())}
@Composable private fun PropertyScreen(l:Labels,repo:Repository,p:Property,history:List<Inspection>,active:Boolean,act:(suspend ()->Unit)->Unit,newCheck:()->Unit,open:(String)->Unit,documents:()->Unit,photos:()->Unit){
    val rooms by remember(p.id){repo.dao.rooms(p.id)}.collectAsStateWithLifecycle(initialValue=emptyList())
    val images by remember(p.id){repo.dao.propertyPhotos(p.id)}.collectAsStateWithLifecycle(initialValue=emptyList())
    var edit by remember{mutableStateOf(false)}
    var roomEdit by remember{mutableStateOf<RoomSpec?>(null)}
    var delete by remember{mutableStateOf<RoomSpec?>(null)}
    LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)){
        item{Card(Modifier.fillMaxWidth()){Column(Modifier.padding(16.dp)){Text(p.name,style=MaterialTheme.typography.headlineSmall);listOf(p.address,p.type,p.area,p.owner,p.tenant,p.contact,l.dateOnly(p.leaseStart),l.dateOnly(p.leaseEnd),p.deposit.takeIf{it.isNotBlank()}?.let{"$it ${p.currency}"}.orEmpty()).filter{it.isNotBlank()}.forEach{Text(it)};if(active)TextButton(onClick={edit=true}){Text(l.s(R.string.edit))}}}}
        item{if(active)Button(onClick=newCheck,modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.new_check))}else Text(l.s(R.string.plan_archived_note),style=MaterialTheme.typography.bodyMedium)}
        item{OutlinedButton(onClick=photos,modifier=Modifier.fillMaxWidth().testTag("property-photos")){Icon(Icons.Default.PhotoCamera,null);Spacer(Modifier.width(8.dp));Text(l.s(R.string.photos)+" ("+images.size+")")}}
        item{Text(l.s(R.string.rooms_count,rooms.size),style=MaterialTheme.typography.titleLarge)}
        items(rooms,key={it.id}){room->Card(Modifier.fillMaxWidth()){Row(Modifier.padding(8.dp),verticalAlignment=Alignment.CenterVertically){Text(l.room(room.kind,room.name),Modifier.weight(1f).padding(8.dp));if(active){IconButton(onClick={roomEdit=room}){Icon(Icons.Default.Edit,l.s(R.string.edit))};IconButton(onClick={act{repo.dao.saveRoom(room.copy(id=newId()))}}){Icon(Icons.Default.ContentCopy,l.s(R.string.copy))};IconButton(onClick={delete=room}){Icon(Icons.Default.Delete,l.s(R.string.delete))}}}}}
        if(active)item{OutlinedButton(onClick={roomEdit=RoomSpec(propertyId=p.id,kind=RoomKind.OTHER.name)},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.add_room))}}
        item{OutlinedButton(onClick=documents,modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.documents))}}
        item{Text(l.s(R.string.history),style=MaterialTheme.typography.titleLarge)}
        items(history,key={it.id}){CheckCard(l,it){open(it.id)}}
    }
    if(edit)PropertyDialog(l,p,{edit=false}){act{repo.dao.saveProperty(it)};edit=false}
    roomEdit?.let{initial->
        var r by remember(initial.id){mutableStateOf(initial)}
        AlertDialog(onDismissRequest={roomEdit=null},title={Text(l.s(R.string.rooms))},text={Column(Modifier.verticalScroll(rememberScrollState())){Choice(l.s(R.string.room_type),RoomKind.entries.map{it.name},r.kind,{l.room(it,"")}){r=r.copy(kind=it)};Field(l.s(R.string.custom_name),r.name){r=r.copy(name=it)}}},confirmButton={TextButton(onClick={act{repo.dao.saveRoom(r)};roomEdit=null}){Text(l.s(R.string.save))}},dismissButton={TextButton(onClick={roomEdit=null}){Text(l.s(R.string.cancel))}})
    }
    delete?.let{r->Confirm(l,l.s(R.string.delete_room)){yes->if(yes)act{repo.dao.deleteRoom(r)};delete=null}}
}
@Composable internal fun Choice(label:String,values:List<String>,selected:String,display:(String)->String,tag:String="",choose:(String)->Unit){
    var expanded by remember{mutableStateOf(false)}
    Column{Text(label,style=MaterialTheme.typography.labelMedium);Box{OutlinedButton(onClick={expanded=true},modifier=Modifier.fillMaxWidth().then(if(tag.isNotEmpty())Modifier.testTag(tag) else Modifier)){Text(display(selected),Modifier.weight(1f));Icon(Icons.Default.ArrowDropDown,null)};DropdownMenu(expanded,{expanded=false}){values.forEach{v->DropdownMenuItem(text={Text(display(v))},modifier=if(tag.isNotEmpty())Modifier.testTag("$tag-$v") else Modifier,onClick={choose(v);expanded=false})}}}}
}
@Composable private fun NewCheck(l:Labels,properties:List<Property>,hasAnyProperty:Boolean,canCreate:Boolean,history:List<Inspection>,initial:String,busy:Boolean,templates:List<InspectionTemplate>,saveProperty:(Property)->Unit,openProperties:()->Unit,create:(String,CheckKind,String?,String,String?)->Unit){
    var selected by rememberSaveable{mutableStateOf(initial)}
    var kind by rememberSaveable{mutableStateOf(CheckKind.MOVE_IN.name)}
    var baseline by rememberSaveable{mutableStateOf("")}
    var selectedTemplate by rememberSaveable{mutableStateOf("")}
    var date by rememberSaveable{mutableStateOf(DateOnly.today().toString())}
    var addingProperty by rememberSaveable{mutableStateOf(false)}
    val choices=comparisonChoices(history,selected).filter{it.kind==CheckKind.MOVE_IN.name&&it.completedAt!=null}
    LaunchedEffect(templates){if(templates.none{it.id==selectedTemplate})selectedTemplate=""}
    LaunchedEffect(properties){if(properties.none{it.id==selected})selected=properties.firstOrNull()?.id.orEmpty()}
    LaunchedEffect(selected,kind,choices){if(kind==CheckKind.MOVE_OUT.name&&choices.none{it.id==baseline})baseline=choices.firstOrNull()?.id.orEmpty()}
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=16.dp).testTag("new-check-screen"),verticalArrangement=Arrangement.spacedBy(14.dp)){
        if(properties.isEmpty()){
            Text(l.s(if(hasAnyProperty)R.string.plan_no_active else R.string.no_properties))
            if(canCreate)Button(enabled=!busy,onClick={addingProperty=true},modifier=Modifier.fillMaxWidth().testTag("add-property-inline")){Text(l.s(R.string.add_property))}
            if(hasAnyProperty||!canCreate)OutlinedButton(onClick=openProperties,modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.properties))}
        }else{
            Choice(l.s(R.string.properties),properties.map{it.id},selected,{id->properties.find{it.id==id}?.name.orEmpty()},"select-property"){selected=it;baseline=""}
            Choice(l.s(R.string.check_kind),CheckKind.entries.map{it.name},kind,l::kind,"select-kind"){kind=it;baseline=""}
            if(kind==CheckKind.MOVE_OUT.name){
                Choice(l.s(R.string.baseline),listOf("")+choices.map{it.id},baseline,{id->choices.find{it.id==id}?.let{l.inspectionChoice(it)}?:l.s(R.string.no_baseline)}){baseline=it}
                Text(l.s(R.string.baseline_note),style=MaterialTheme.typography.bodySmall)
            }
            val linked=kind==CheckKind.MOVE_OUT.name&&baseline.isNotBlank()
            if(!linked&&templates.isNotEmpty()){
                Choice(l.s(R.string.templates_title),listOf("")+templates.map{it.id},selectedTemplate,
                    {id->templates.find{it.id==id}?.name?:l.s(R.string.template_property_layout)},"select-template"){selectedTemplate=it}
                if(selectedTemplate.isNotEmpty())Text(l.s(R.string.template_structure_note),style=MaterialTheme.typography.bodySmall)
            }
            DateField(l,R.string.inspection_date,date,Modifier.testTag("new-inspection-date"),enabled=!busy,allowClear=false){date=it}
            Button(enabled=!busy&&properties.any{it.id==selected},onClick={create(selected,CheckKind.valueOf(kind),baseline.takeIf{linked},date,selectedTemplate.takeIf{!linked&&it.isNotBlank()&&templates.any{t->t.id==it}})},modifier=Modifier.fillMaxWidth().testTag("start-inspection")){Text(l.s(R.string.start))}
            Text(l.s(R.string.rooms_required),style=MaterialTheme.typography.bodySmall)
        }
    }
    if(addingProperty)PropertyDialog(l,null,{addingProperty=false}){saveProperty(it);addingProperty=false}
}

@Composable private fun CheckCard(l:Labels,v:Inspection,open:()->Unit){
    Card(onClick=open,modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(16.dp)){Text(v.propertyName,style=MaterialTheme.typography.titleMedium);Text("${l.kind(v.kind)} · ${l.dateOnly(v.observedDate.ifBlank{DateOnly.fromTimestamp(v.createdAt)})}");Text(l.s(if(v.completedAt==null)R.string.draft else R.string.completed),color=MaterialTheme.colorScheme.primary)}}
}
@Composable private fun History(l:Labels,inspections:List<Inspection>,open:(String)->Unit){
    LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)){if(inspections.isEmpty())item{Text(l.s(R.string.no_checks))};items(inspections,key={it.id}){v->CheckCard(l,v){open(v.id)}}}
}
@Composable private fun InspectionScreen(l:Labels,d:InspectionDetails,busy:Boolean,open:(String)->Unit,finish:()->Unit,compare:()->Unit,handover:()->Unit,revise:()->Unit,pdf:()->Unit,exchange:()->Unit,addRoom:(RoomKind,String)->Unit,setDate:(String)->Unit,renameRoom:(String,String)->Unit,copyRoom:(String,String)->Unit,removeRoom:(String)->Unit,saveTemplate:(()->Unit)?){
    var addingRoom by rememberSaveable(d.inspection.id){mutableStateOf(false)}
    var roomAction by remember{mutableStateOf<Pair<String,InspectionRoom>?>(null)}
    var deletingRoom by remember{mutableStateOf<InspectionRoom?>(null)}
    var confirm by remember{mutableStateOf(false)}
    var revisionConfirm by remember{mutableStateOf(false)}
    val all=d.rooms.flatMap{it.items}
    val checked=all.count{it.item.condition!=Condition.UNCHECKED.name}
    val draft=d.inspection.completedAt==null
    LazyColumn(Modifier.testTag("inspection-screen"),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)){
        item{Text(d.inspection.propertyName,style=MaterialTheme.typography.headlineSmall);Text(l.s(R.string.progress,checked,all.size));LinearProgressIndicator(progress={if(all.isEmpty())0f else checked.toFloat()/all.size},modifier=Modifier.fillMaxWidth())}
        item{
            val date=d.inspection.observedDate.ifBlank{DateOnly.fromTimestamp(d.inspection.createdAt)}
            if(draft)DateField(l,R.string.inspection_date,date,Modifier.testTag("inspection-date"),enabled=!busy,allowClear=false,change=setDate)
            else Text(l.s(R.string.inspection_date)+": "+l.dateOnly(date))
        }
        items(d.rooms,key={it.room.id}){r->
            Column{
                Card(onClick={open(r.room.id)},enabled=!busy,modifier=Modifier.fillMaxWidth().testTag("inspection-room")){
                    Column(Modifier.padding(16.dp)){Text(l.room(r.room.kind,r.room.name),style=MaterialTheme.typography.titleLarge);Text(l.s(R.string.progress,r.items.count{it.item.condition!=Condition.UNCHECKED.name},r.items.size))}
                }
                if(draft)Row{
                    TextButton(enabled=!busy,onClick={roomAction="rename" to r.room},modifier=Modifier.weight(1f)){Text(l.s(R.string.edit))}
                    TextButton(enabled=!busy,onClick={roomAction="copy" to r.room},modifier=Modifier.weight(1f)){Text(l.s(R.string.copy))}
                    TextButton(enabled=!busy,onClick={deletingRoom=r.room},modifier=Modifier.weight(1f)){Text(l.s(R.string.delete))}
                }
            }
        }
        if(draft)item{
            if(d.rooms.isEmpty())Text(l.s(R.string.rooms_required))
            Button(enabled=!busy,onClick={addingRoom=true},modifier=Modifier.fillMaxWidth().testTag("add-inspection-room")){Text(l.s(R.string.add_room))}
        }
        if(saveTemplate!=null&&all.isNotEmpty())item{OutlinedButton(onClick=saveTemplate,enabled=!busy,modifier=Modifier.fillMaxWidth().testTag("save-as-template")){Text(l.s(R.string.template_from_inspection))}}
        item{OutlinedButton(onClick=handover,modifier=Modifier.fillMaxWidth().testTag("inspection-handover")){Text(l.s(R.string.handover))}}
        item{Button(onClick=exchange,modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.exchange_title))}}
        item{OutlinedButton(onClick=pdf,modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.pdf_report))}}
        if(d.inspection.revision>1)item{Text(l.s(R.string.revision_number,d.inspection.revision))}
        item{OutlinedButton(onClick=compare,modifier=Modifier.fillMaxWidth().testTag("compare-inspection")){Text(l.s(R.string.comparison))}}
        if(d.inspection.completedAt==null)item{Button(onClick={confirm=true},modifier=Modifier.fillMaxWidth(),enabled=!busy&&(all.isNotEmpty()||d.records.isNotEmpty())){Text(l.s(R.string.finish))}}else item{Text(l.s(R.string.completed));OutlinedButton(onClick={revisionConfirm=true},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.new_revision))}}
    }
    if(addingRoom){
        var kind by rememberSaveable{mutableStateOf(RoomKind.ENTRY.name)}
        var name by rememberSaveable{mutableStateOf("")}
        AlertDialog(onDismissRequest={addingRoom=false},title={Text(l.s(R.string.add_room))},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Choice(l.s(R.string.room_type),RoomKind.entries.map{it.name},kind,{l.room(it,"")},"room-kind"){kind=it}
                Field(l.s(R.string.custom_name),name){name=it}
                Text(l.s(R.string.rooms_required),style=MaterialTheme.typography.bodySmall)
            }
        },confirmButton={TextButton(enabled=!busy,onClick={addRoom(RoomKind.valueOf(kind),name);addingRoom=false},modifier=Modifier.testTag("save-inspection-room")){Text(l.s(R.string.save))}},dismissButton={TextButton(onClick={addingRoom=false}){Text(l.s(R.string.cancel))}})
    }
    roomAction?.let{(action,room)->DraftRoomDialog(l,action,room,{roomAction=null}){_,name->
        roomAction=null;if(action=="rename")renameRoom(room.id,name)else copyRoom(room.id,name)
    }}
    deletingRoom?.let{room->Confirm(l,l.s(R.string.delete_draft_room)){yes->deletingRoom=null;if(yes)removeRoom(room.id)}}
    if(revisionConfirm)Confirm(l,l.s(R.string.revision_warning)){yes->revisionConfirm=false;if(yes)revise()}
    if(confirm)Confirm(l,l.s(R.string.finish_warning)){yes->confirm=false;if(yes)finish()}
}
@Composable private fun Confirm(l:Labels,message:String,result:(Boolean)->Unit){AlertDialog(onDismissRequest={result(false)},text={Text(message)},confirmButton={TextButton(onClick={result(true)}){Text(l.s(R.string.confirm))}},dismissButton={TextButton(onClick={result(false)}){Text(l.s(R.string.cancel))}})}
private fun statusColor(value:String):Color=when(value){Condition.NEW.name,Condition.EXCELLENT.name,Condition.GOOD.name->Color(0xFF2E7D60);Condition.FAIR.name,Condition.WORN.name->Color(0xFFAB721D);Condition.DAMAGED.name,Condition.BROKEN.name->Color(0xFFBE4942);else->Color(0xFF7C8789)}
@Composable private fun RoomScreen(l:Labels,r:RoomItems,readOnly:Boolean,busy:Boolean,open:(String)->Unit,add:(String)->Unit){
    var adding by remember{mutableStateOf(false)}
    LazyColumn(Modifier.testTag("room-screen"),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(vertical=12.dp)){
        items(r.items,key={it.item.id}){entry->
            Card(
                onClick={open(entry.item.id)},enabled=!busy,
                modifier=Modifier.fillMaxWidth().testTag("element-${entry.item.kind}"),
                colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)
            ){
                Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.size(12.dp).background(statusColor(entry.item.condition),MaterialTheme.shapes.small))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        Text(l.element(entry.item),style=MaterialTheme.typography.titleMedium)
                        // Status is part of the one clickable card, not a second editing control.
                        Text(l.condition(entry.item.condition),modifier=Modifier.testTag("element-status-${entry.item.kind}"),color=MaterialTheme.colorScheme.onSurfaceVariant)
                        if(entry.item.comment.isNotBlank())Text(entry.item.comment,maxLines=2,style=MaterialTheme.typography.bodySmall)
                        if(entry.photos.isNotEmpty())Row(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){
                            Icon(Icons.Default.PhotoCamera,l.s(R.string.photos),Modifier.size(16.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(entry.photos.size.toString(),style=MaterialTheme.typography.labelMedium)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(if(readOnly)Icons.Default.ChevronRight else Icons.Default.Edit,if(readOnly)null else l.s(R.string.edit),tint=MaterialTheme.colorScheme.primary)
                }
            }
        }
        if(!readOnly)item{OutlinedButton(onClick={adding=true},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.add_element))}}
    }
    if(adding){var name by remember{mutableStateOf("")};AlertDialog(onDismissRequest={adding=false},title={Text(l.s(R.string.add_element))},text={Field(l.s(R.string.name),name){name=it}},confirmButton={TextButton(enabled=name.isNotBlank(),onClick={add(name);adding=false}){Text(l.s(R.string.save))}},dismissButton={TextButton(onClick={adding=false}){Text(l.s(R.string.cancel))}})}
}
@Composable private fun ItemScreen(l:Labels,entry:ItemPhotos,readOnly:Boolean,store:PhotoStore,busy:Boolean,save:(Item)->Unit,onImport:(Uri)->Unit,remove:()->Unit,error:()->Unit,onDirty:(Boolean)->Unit,deletePhoto:(Photo)->Unit,saveMarks:(Photo,List<PhotoMark>)->Unit){
    val original=entry.item
    var value by rememberSaveable(original.id,original.condition,original.comment,original.damageSize,original.needsRepair,original.repairCost,original.repairDue,original.repairStatus,stateSaver=ItemSaver){mutableStateOf(original)}
    LaunchedEffect(value,original){onDirty(!readOnly&&value!=original)}
    var capturePath by rememberSaveable(original.id){mutableStateOf("")}
    var confirm by remember{mutableStateOf(false)}
    var photoToDelete by remember{mutableStateOf<Photo?>(null)}
    var editingPhoto by remember{mutableStateOf<Photo?>(null)}
    val gallery=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)onImport(uri)}
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
        val file=File(capturePath)
        if(capturePath.isNotEmpty()){
            if(ok&&file.exists()&&file.length()>0)onImport(Uri.fromFile(file))else file.delete()
            capturePath=""
        }
    }
    LazyColumn(Modifier.testTag("item-screen"),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(vertical=12.dp)){
        if(!readOnly){
            item{Choice(l.s(R.string.condition),Condition.entries.map{it.name},value.condition,l::condition,"select-condition"){value=value.copy(condition=it)}}
            item{Field(l.s(R.string.comment),value.comment,Modifier.testTag("item-comment")){value=value.copy(comment=it)}}
            item{Field(l.s(R.string.damage_size),value.damageSize){value=value.copy(damageSize=it)}}
            item{Row(verticalAlignment=Alignment.CenterVertically){Checkbox(value.needsRepair,{value=value.copy(needsRepair=it)});Text(l.s(R.string.repair_needed))}}
            item{Field(l.s(R.string.repair_cost),value.repairCost){value=value.copy(repairCost=it)};DateField(l,R.string.repair_due,value.repairDue,Modifier.testTag("repair-due")){value=value.copy(repairDue=it)};Field(l.s(R.string.repair_status),value.repairStatus){value=value.copy(repairStatus=it)}}
            item{Button(enabled=!busy&&value!=original,onClick={save(value)},modifier=Modifier.fillMaxWidth().testTag("save-item")){Text(l.s(R.string.save))}}
        }else item{Text(l.condition(original.condition));listOf(original.comment,original.damageSize,original.repairCost,l.dateOnly(original.repairDue),original.repairStatus).filter{it.isNotBlank()}.forEach{Text(it)}}
        item{
            Text(l.s(R.string.photos),style=MaterialTheme.typography.titleLarge)
            if(!readOnly)Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.padding(top=6.dp)){
                OutlinedButton(enabled=!busy,onClick={try{val f=store.cameraFile();capturePath=f.path;camera.launch(store.cameraUri(f))}catch(_:Exception){if(capturePath.isNotEmpty())File(capturePath).delete();capturePath="";error()}},modifier=Modifier.weight(1f)){Text(l.s(R.string.camera))}
                OutlinedButton(enabled=!busy,onClick={gallery.launch("image/*")},modifier=Modifier.weight(1f)){Text(l.s(R.string.gallery))}
            }
        }
        items(entry.photos,key={it.id}){p->Column{PhotoView(l,store,p)
            if(!readOnly)Row{TextButton(onClick={editingPhoto=p},enabled=!busy){Text(l.s(R.string.mark_edit))};TextButton(onClick={photoToDelete=p},enabled=!busy){Text(l.s(R.string.delete_photo))}}}}
        if(!readOnly){
            item{TextButton(onClick={confirm=true},enabled=!busy){Text(l.s(R.string.delete),color=MaterialTheme.colorScheme.error)}}
        }
    }
    editingPhoto?.let{p->PhotoEditor(l,store.file(p.original),p.marks,{editingPhoto=null}){marks->editingPhoto=null;saveMarks(p,marks)}}
    photoToDelete?.let{p->Confirm(l,l.s(R.string.delete_photo_warning)){yes->photoToDelete=null;if(yes)deletePhoto(p)}}
    if(confirm)Confirm(l,l.s(R.string.delete_element)){yes->confirm=false;if(yes)remove()}
}
private val ItemSaver=androidx.compose.runtime.saveable.listSaver<Item,String>(save={listOf(it.id,it.roomId,it.logicalId,it.kind,it.name,it.condition,it.comment,it.damageSize,it.needsRepair.toString(),it.repairCost,it.repairDue,it.repairStatus)},restore={Item(it[0],it[1],it[2],it[3],it[4],it[5],it[6],it[7],it[8].toBoolean(),it[9],it[10],it[11])})
@Composable internal fun PhotoView(l:Labels,store:PhotoStore,photo:Photo){
    var zoom by remember(photo.id){mutableStateOf(false)}
    val bitmap by produceState<android.graphics.Bitmap?>(null,photo.displayFile){value=withContext(Dispatchers.IO){runCatching{BitmapFactory.decodeFile(store.file(photo.displayFile).path,BitmapFactory.Options().apply{inSampleSize=2})}.getOrNull()}}
    bitmap?.let{Image(it.asImageBitmap(),l.s(R.string.mark_zoom),Modifier.fillMaxWidth().heightIn(max=240.dp).clickable{zoom=true},contentScale=ContentScale.Fit)}
    if(photo.annotation!=null)Text(l.s(R.string.mark_annotated),style=MaterialTheme.typography.labelSmall)
    if(zoom)PhotoZoom(l,store.file(photo.original),photo.annotation?.let(store::file)){zoom=false}
}
@Composable private fun SettingsScreen(l:Labels,settings:Settings,entitlement:Entitlement,appLock:fi.vladi.rentpdf.security.AppLock?,backup:()->Unit,pdfProfile:()->Unit,save:(Settings)->Unit){
    var value by remember(settings){mutableStateOf(settings)}
    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Field(l.s(R.string.name),value.name){value=value.copy(name=it)}
        Choice(l.s(R.string.theme),listOf("system","light","dark"),value.theme,{when(it){"light"->l.s(R.string.light);"dark"->l.s(R.string.dark);else->l.s(R.string.system)}}){value=value.copy(theme=it)}
        Choice(l.s(R.string.language),listOf("system")+supportedLanguages,value.language,{languageName(l,it)}){value=value.copy(language=it)}
        Choice(l.s(R.string.pdf_language),listOf("system")+supportedLanguages,value.pdfLanguage,{languageName(l,it)}){value=value.copy(pdfLanguage=it)}
        if(entitlement.plan!=Plan.FREE)Choice(l.s(R.string.second_language),listOf("")+supportedLanguages,value.pdfSecondLanguage,{languageName(l,it)}){value=value.copy(pdfSecondLanguage=it)}
        Button(onClick={save(value)},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.save))}
        OutlinedButton(onClick=pdfProfile,modifier=Modifier.fillMaxWidth().testTag("open-pdf-profile")){Text(l.s(R.string.pdf_profile))}
        OutlinedButton(onClick=backup,modifier=Modifier.fillMaxWidth().testTag("open-backup")){Text(l.s(R.string.backup_title))}
        appLock?.let{ProtectionSettings(l,it)}
        if(BuildConfig.DEVELOPER_PREMIUM)Text(l.s(R.string.dev_mode),color=MaterialTheme.colorScheme.primary)
        Text("RentPDF ${BuildConfig.VERSION_NAME}");Text("VLADI Mobile Tools & Vision · vladi.fi")
    }
}

@Composable private fun premiumGold()=if(MaterialTheme.colorScheme.background.luminance()>.5f)Color(0xFF946817)else Color(0xFFFFCB65)

@Composable private fun PremiumCrown(){
    val gold=premiumGold()
    Canvas(Modifier.size(24.dp).padding(2.dp)){
        val w=size.width;val h=size.height
        drawPath(Path().apply{
            moveTo(w*.08f,h*.23f);lineTo(w*.29f,h*.43f);lineTo(w*.5f,h*.13f)
            lineTo(w*.71f,h*.43f);lineTo(w*.92f,h*.23f);lineTo(w*.78f,h*.73f)
            lineTo(w*.22f,h*.73f);close()
        },gold)
        drawRect(gold,topLeft=androidx.compose.ui.geometry.Offset(w*.22f,h*.80f),size=androidx.compose.ui.geometry.Size(w*.56f,h*.12f))
    }
}
