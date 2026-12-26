package fi.vladi.rentpdf.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.PdfProfile
import fi.vladi.rentpdf.pdf.LogoStore
import kotlinx.coroutines.*

@Composable internal fun PdfProfileScreen(l:Labels,initial:PdfProfile,globallyBusy:Boolean,save:(PdfProfile)->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    val logoStore=remember{LogoStore(ctx.applicationContext)}
    var profile by remember(initial){mutableStateOf(initial)}
    var importing by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf(false)}
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null&&!importing){importing=true;error=false;scope.launch{
            try{profile=profile.copy(logo=logoStore.import(uri))}
            catch(e:CancellationException){throw e}
            catch(_:Exception){error=true}
            finally{importing=false}
        }}
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=12.dp).testTag("pdf-profile-screen"),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text(l.s(R.string.pdf_profile_note),style=MaterialTheme.typography.bodyMedium)
        PdfChoice(l.s(R.string.paper),listOf("A4","A3"),profile.paper,{it}){profile=profile.copy(paper=it)}
        PdfChoice(l.s(R.string.photos_per_page),listOf("2","4","6","9","12"),profile.photosPerPage.toString(),{it}){profile=profile.copy(photosPerPage=it.toInt())}
        PdfProfileFields(l,profile){profile=it}
        OutlinedButton(enabled=!importing&&!globallyBusy,onClick={launcher.launch(arrayOf("image/*"))},modifier=Modifier.fillMaxWidth().testTag("pdf-profile-logo")){Text(l.s(R.string.pdf_logo))}
        if(profile.logo.isNotBlank()){
            LogoPreview(l,logoStore,profile.logo)
            OutlinedButton(enabled=!importing&&!globallyBusy,onClick={profile=profile.copy(logo="")},modifier=Modifier.fillMaxWidth()){Text(l.s(R.string.delete))}
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(profile.logoAllPages,{profile=profile.copy(logoAllPages=it)});Text(l.s(R.string.pdf_logo_all))}
        }
        if(importing)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(error)Text(l.s(R.string.failed),color=MaterialTheme.colorScheme.error)
        Button(enabled=!importing&&!globallyBusy,onClick={save(profile.sanitized())},modifier=Modifier.fillMaxWidth().testTag("save-pdf-profile")){Text(l.s(R.string.save))}
    }
}

@Composable internal fun PdfProfileFields(l:Labels,profile:PdfProfile,change:(PdfProfile)->Unit){
    OutlinedTextField(profile.preparedBy,{change(profile.copy(preparedBy=it.take(120)))},label={Text(l.s(R.string.pdf_prepared_by))},modifier=Modifier.fillMaxWidth().testTag("pdf-prepared-by"),singleLine=true)
    OutlinedTextField(profile.contact,{change(profile.copy(contact=it.take(200)))},label={Text(l.s(R.string.contact))},modifier=Modifier.fillMaxWidth(),maxLines=3)
    OutlinedTextField(profile.header,{change(profile.copy(header=it.take(180)))},label={Text(l.s(R.string.pdf_header))},modifier=Modifier.fillMaxWidth(),maxLines=2)
    OutlinedTextField(profile.footer,{change(profile.copy(footer=it.take(180)))},label={Text(l.s(R.string.pdf_footer))},modifier=Modifier.fillMaxWidth(),maxLines=2)
}
@Composable private fun LogoPreview(l:Labels,store:LogoStore,name:String){
    val image by produceState<android.graphics.Bitmap?>(initialValue=null,name){
        value=null
        value=withContext(Dispatchers.IO){runCatching{BitmapFactory.decodeFile(store.file(name).path)}.getOrNull()}
    }
    image?.let{Image(it.asImageBitmap(),l.s(R.string.pdf_logo),Modifier.fillMaxWidth().height(80.dp),contentScale=ContentScale.Fit)}
}
