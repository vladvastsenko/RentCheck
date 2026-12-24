@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package fi.vladi.rentpdf.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.data.DateOnly

fun Labels.dateOnly(value:String)=DateOnly.display(value,context.resources.configuration.locales[0])

/** All user-entered dates use the same keyboard-free, localized Material calendar. */
@Composable
fun DateField(l:Labels,label:Int,value:String,modifier:Modifier=Modifier,enabled:Boolean=true,allowClear:Boolean=true,change:(String)->Unit){
    var open by rememberSaveable{mutableStateOf(false)}
    Column(Modifier.fillMaxWidth()){
        Text(l.s(label),style=MaterialTheme.typography.labelMedium)
        OutlinedButton(enabled=enabled,onClick={open=true},modifier=modifier.fillMaxWidth()){
            Text(l.dateOnly(value).ifBlank{"—"},Modifier.weight(1f))
            Icon(Icons.Default.DateRange,l.s(label))
        }
    }
    if(open){
        // DatePicker's own month/day strings and accessibility labels follow the app language.
        CompositionLocalProvider(LocalContext provides l.context,LocalConfiguration provides l.context.resources.configuration){
            val initial=DateOnly.legacy(value)?.let(DateOnly::toPickerMillis)
            val state=rememberDatePickerState(
                initialSelectedDateMillis=initial,
                initialDisplayedMonthMillis=initial?:DateOnly.toPickerMillis(DateOnly.today()),
                yearRange=DateOnly.years
            )
            // A scrollable dialog also works in landscape and on the closed foldable display.
            Dialog(onDismissRequest={open=false},properties=DialogProperties(usePlatformDefaultWidth=false)){
                Surface(Modifier.padding(8.dp).widthIn(max=410.dp).fillMaxWidth(),shape=MaterialTheme.shapes.extraLarge,color=MaterialTheme.colorScheme.surface){
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=6.dp)){
                        DatePicker(state=state,modifier=Modifier.fillMaxWidth().testTag("calendar-picker"),title={Text(l.s(label),Modifier.padding(start=24.dp,top=16.dp))},showModeToggle=false)
                        if(allowClear&&value.isNotBlank())TextButton(onClick={change("");open=false},modifier=Modifier.align(Alignment.Start).padding(horizontal=8.dp).testTag("calendar-clear")){Text(l.s(R.string.clear_date))}
                        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick={open=false},modifier=Modifier.testTag("calendar-cancel")){Text(l.s(R.string.cancel))}
                            TextButton(enabled=state.selectedDateMillis!=null,onClick={change(DateOnly.fromPickerMillis(requireNotNull(state.selectedDateMillis)));open=false},modifier=Modifier.testTag("calendar-confirm")){Text(l.s(R.string.confirm))}
                        }
                    }
                }
            }
        }
    }
}
