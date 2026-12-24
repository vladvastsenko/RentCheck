package fi.vladi.rentpdf.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fi.vladi.rentpdf.R
import fi.vladi.rentpdf.media.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private fun Labels.markKind(k:MarkKind)=s(when(k){
    MarkKind.ARROW->R.string.mark_arrow;MarkKind.ELLIPSE->R.string.mark_circle;MarkKind.RECTANGLE->R.string.mark_rectangle;MarkKind.PEN->R.string.mark_pen;MarkKind.TEXT->R.string.mark_text
})
@Composable private fun imageBitmap(file:File,maxSide:Int=1800):State<Bitmap?> = produceState<Bitmap?>(null,file,maxSide){
    value=withContext(Dispatchers.IO){runCatching{MarkRenderer.oriented(file,maxSide)}.getOrNull()}
}
/** Full-screen, aspect-correct editor. Save only explicit edits. Zoom viewer is independent. */
@Composable fun PhotoEditor(l:Labels,original:File,initial:String,close:()->Unit,save:(List<PhotoMark>)->Unit){
    val initialMarks=remember(initial){runCatching{MarkCodec.decode(initial)}.getOrDefault(emptyList())}
    var marks by remember(initial){mutableStateOf(initialMarks)}
    var active by remember{mutableStateOf<PhotoMark?>(null)}
    var kind by remember{mutableStateOf(MarkKind.ARROW)}
    var color by remember{mutableStateOf(MarkColor.RED)}
    var text by remember{mutableStateOf("")}
    var confirm by remember{mutableStateOf(false)}
    val bitmap by imageBitmap(original)
    fun dismiss(){if(marks!=initialMarks)confirm=true else close()}
    fun commit(mark:PhotoMark){
        if(marks.size<MarkCodec.MAX_MARKS&&runCatching{MarkCodec.validate(listOf(mark))}.isSuccess)marks=marks+mark
    }
    Dialog(onDismissRequest={dismiss()},properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick={dismiss()}){Text(l.s(R.string.cancel))}
                    Text(l.s(R.string.mark_edit),style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
                    Button(enabled=bitmap!=null&&marks!=initialMarks,onClick={save(marks)}){Text(l.s(R.string.save))}
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    MarkKind.entries.forEach{k->FilterChip(selected=kind==k,onClick={kind=k;active=null},label={Text(l.markKind(k))})}
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    MarkColor.entries.forEach{c->
                        FilterChip(selected=color==c,onClick={color=c},label={Box(Modifier.size(20.dp).background(Color(c.argb)).border(1.dp,MaterialTheme.colorScheme.outline))})
                    }
                    TextButton(enabled=marks.isNotEmpty(),onClick={marks=marks.dropLast(1)}){Text(l.s(R.string.mark_undo))}
                    TextButton(enabled=marks.isNotEmpty(),onClick={marks=emptyList()}){Text(l.s(R.string.mark_clear))}
                }
                if(kind==MarkKind.TEXT)OutlinedTextField(text,{text=it.take(120).replace("\n"," ").replace("\r"," ")},label={Text(l.s(R.string.mark_text))},singleLine=true,modifier=Modifier.fillMaxWidth())
                Text(l.s(if(kind==MarkKind.TEXT)R.string.mark_tap else R.string.mark_drag),style=MaterialTheme.typography.bodySmall)
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF202427)),contentAlignment=Alignment.Center){
                    bitmap?.let{bmp->
                        val aspect=bmp.width.toFloat()/bmp.height
                        val w=minOf(maxWidth,maxHeight*aspect)
                        val h=w/aspect
                        Box(Modifier.size(w,h)){
                            Image(bmp.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
                            val gestures=if(kind==MarkKind.TEXT)Modifier.pointerInput(kind,color,text,marks.size){
                                detectTapGestures{p->
                                    if(text.isNotBlank())commit(PhotoMark(kind,color,listOf(MarkPoint((p.x/size.width*10000).roundToInt().coerceIn(0,10000),(p.y/size.height*10000).roundToInt().coerceIn(0,10000))),text.trim()))
                                }
                            }else Modifier.pointerInput(kind,color,marks.size){
                                fun point(p:Offset)=MarkPoint((p.x/size.width.coerceAtLeast(1)*10000).roundToInt().coerceIn(0,10000),(p.y/size.height.coerceAtLeast(1)*10000).roundToInt().coerceIn(0,10000))
                                detectDragGestures(onDragStart={p->val a=point(p);active=PhotoMark(kind,color,listOf(a,a))},onDragEnd={active?.let{commit(it)};active=null},onDragCancel={active=null}){change,_->
                                    change.consume();val p=point(change.position)
                                    active=active?.let{m->if(kind==MarkKind.PEN){
                                        if(m.points.size<MarkCodec.MAX_POINTS&&p!=m.points.last())m.copy(points=m.points+p)else m
                                    }else m.copy(points=listOf(m.points.first(),p))}
                                }
                            }
                            Canvas(Modifier.fillMaxSize().then(gestures)){drawIntoCanvas{c->MarkRenderer.draw(c.nativeCanvas,size.width,size.height,marks+listOfNotNull(active))}}
                        }
                    }?:CircularProgressIndicator()
                }
                Text(l.s(R.string.mark_original_notice),style=MaterialTheme.typography.bodySmall)
            }
        }
        if(confirm)AlertDialog(onDismissRequest={confirm=false},text={Text(l.s(R.string.discard_changes))},confirmButton={TextButton(onClick={confirm=false;close()}){Text(l.s(R.string.confirm))}},dismissButton={TextButton(onClick={confirm=false}){Text(l.s(R.string.cancel))}})
    }
}
@Composable fun PhotoZoom(l:Labels,original:File,annotated:File?,close:()->Unit){
    var showOriginal by remember{mutableStateOf(annotated==null)}
    val bitmap by imageBitmap(if(showOriginal)original else annotated?:original,2400)
    var scale by remember(showOriginal){mutableFloatStateOf(1f)}
    var offset by remember(showOriginal){mutableStateOf(Offset.Zero)}
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.fillMaxSize().padding(12.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick=close){Text(l.s(R.string.back))}
                    if(annotated!=null){TextButton(onClick={showOriginal=!showOriginal}){Text(l.s(if(showOriginal)R.string.mark_annotated else R.string.mark_original))}}
                    TextButton(onClick={scale=1f;offset=Offset.Zero}){Text("1:1")}
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(Color(0xFF202427)),contentAlignment=Alignment.Center){
                    val state=rememberTransformableState{zoom,pan,_->
                        scale=(scale*zoom).coerceIn(1f,5f)
                        offset=if(scale==1f)Offset.Zero else offset+pan
                    }
                    bitmap?.let{Image(it.asImageBitmap(),null,Modifier.fillMaxSize().transformable(state).graphicsLayer{scaleX=scale;scaleY=scale;translationX=offset.x;translationY=offset.y},contentScale=ContentScale.Fit)}?:CircularProgressIndicator()
                }
            }
        }
    }
}
