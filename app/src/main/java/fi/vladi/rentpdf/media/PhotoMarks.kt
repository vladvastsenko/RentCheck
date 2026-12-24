package fi.vladi.rentpdf.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.exifinterface.media.ExifInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.*

enum class MarkKind { ARROW, ELLIPSE, RECTANGLE, PEN, TEXT }
enum class MarkColor(val argb:Int) {
    RED(0xFFE53935.toInt()), YELLOW(0xFFFFD600.toInt()), GREEN(0xFF00C853.toInt()), BLUE(0xFF1565C0.toInt()), WHITE(Color.WHITE), BLACK(Color.BLACK)
}
data class MarkPoint(val x:Int,val y:Int)
data class PhotoMark(val kind:MarkKind,val color:MarkColor,val points:List<MarkPoint>,val text:String="")

/** Portable vector marks: coordinates are integers in [0,10000] on the oriented original. */
object MarkCodec {
    const val MAX_MARKS=200
    const val MAX_POINTS=1000
    fun validate(marks:List<PhotoMark>){
        require(marks.size<=MAX_MARKS)
        marks.forEach{m->
            require(m.points.all{it.x in 0..10000&&it.y in 0..10000})
            when(m.kind){
                MarkKind.TEXT->require(m.points.size==1&&m.text.isNotBlank()&&m.text.length<=120&&!m.text.any{it=='\n'||it=='\r'})
                MarkKind.PEN->require(m.points.size in 2..MAX_POINTS&&m.text.isEmpty())
                else->require(m.points.size==2&&m.points.first()!=m.points.last()&&m.text.isEmpty())
            }
        }
    }
    fun encode(marks:List<PhotoMark>):JSONArray {
        validate(marks)
        return JSONArray().apply{marks.forEach{m->put(JSONObject().put("kind",m.kind.name).put("color",m.color.name).put("text",m.text).put("points",JSONArray().apply{m.points.forEach{p->put(JSONArray().put(p.x).put(p.y))}}))}}
    }
    fun decode(encoded:String):List<PhotoMark> = if(encoded.isBlank())emptyList()else decode(JSONArray(encoded))
    fun decode(array:JSONArray):List<PhotoMark>{
        require(array.length()<=MAX_MARKS)
        return (0 until array.length()).map{i->
            val o=array.getJSONObject(i);val ps=o.getJSONArray("points");require(ps.length()<=MAX_POINTS)
            val points=(0 until ps.length()).map{j->val p=ps.getJSONArray(j);require(p.length()==2&&p.get(0) is Int&&p.get(1) is Int);MarkPoint(p.getInt(0),p.getInt(1))}
            PhotoMark(MarkKind.valueOf(o.getString("kind")),MarkColor.valueOf(o.getString("color")),points,o.getString("text"))
        }.also(::validate)
    }
}
object MarkRenderer {
    /** Original remains untouched. Normalize EXIF orientation, including mirrors, before drawing. */
    fun oriented(file:File,maxSide:Int=2400):Bitmap{
        val b=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeFile(file.path,b)
        require(b.outWidth in 1..30000&&b.outHeight in 1..30000)
        var sample=1
        while((maxOf(b.outWidth,b.outHeight)+sample-1)/sample>maxSide)sample*=2
        val decoded=requireNotNull(BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{inSampleSize=sample}))
        try{
            val exif=runCatching{ExifInterface(file.path)}.getOrNull()
            val matrix=Matrix().apply{if(exif?.isFlipped==true)postScale(-1f,1f);postRotate((exif?.rotationDegrees?:0).toFloat())}
            val result=Bitmap.createBitmap(decoded,0,0,decoded.width,decoded.height,matrix,true)
            if(result!==decoded)decoded.recycle()
            return result
        }catch(e:Throwable){decoded.recycle();throw e}
    }
    fun render(original:File,marks:List<PhotoMark>,output:File){
        MarkCodec.validate(marks);require(marks.isNotEmpty())
        val source=oriented(original)
        var bitmap:Bitmap?=null
        try{
            val result=requireNotNull(source.copy(Bitmap.Config.ARGB_8888,true));bitmap=result
            draw(Canvas(result),result.width.toFloat(),result.height.toFloat(),marks)
            output.parentFile?.mkdirs()
            output.outputStream().use{check(result.compress(Bitmap.CompressFormat.PNG,100,it))}
        }finally{bitmap?.recycle();source.recycle()}
    }
    /** Used by the editor and export, with identical normalized geometry. */
    fun draw(canvas:Canvas,width:Float,height:Float,marks:List<PhotoMark>){
        val short=min(width,height)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
        canvas.save();canvas.clipRect(0f,0f,width,height)
        try{
            marks.forEach{m->
                if(m.points.isEmpty())return@forEach
                fun x(p:MarkPoint)=p.x/10000f*width
                fun y(p:MarkPoint)=p.y/10000f*height
                val a=m.points.first();val b=m.points.last()
                val ax=x(a);val ay=y(a);val bx=x(b);val by=y(b)
                fun geometry(){
                    when(m.kind){
                        MarkKind.ARROW->{
                            canvas.drawLine(ax,ay,bx,by,paint)
                            val angle=atan2(by-ay,bx-ax)
                            val length=min(short*.055f,hypot(bx-ax,by-ay)*.42f)
                            canvas.drawLine(bx,by,bx-length*cos(angle-.55f),by-length*sin(angle-.55f),paint)
                            canvas.drawLine(bx,by,bx-length*cos(angle+.55f),by-length*sin(angle+.55f),paint)
                        }
                        MarkKind.ELLIPSE->canvas.drawOval(RectF(min(ax,bx),min(ay,by),max(ax,bx),max(ay,by)),paint)
                        MarkKind.RECTANGLE->canvas.drawRect(min(ax,bx),min(ay,by),max(ax,bx),max(ay,by),paint)
                        MarkKind.PEN->{val path=Path().apply{moveTo(ax,ay);m.points.drop(1).forEach{lineTo(x(it),y(it))}};canvas.drawPath(path,paint)}
                        MarkKind.TEXT->{
                            paint.textSize=short*.045f
                            paint.typeface=android.graphics.Typeface.DEFAULT_BOLD
                            val textWidth=paint.measureText(m.text)
                            if(textWidth>width*.94f)paint.textSize*=width*.94f/textWidth
                            val px=ax.coerceIn(0f,(width-paint.measureText(m.text)).coerceAtLeast(0f))
                            val py=ay.coerceIn((-paint.ascent()).coerceAtMost(height), (height-paint.descent()).coerceAtLeast(-paint.ascent()))
                            canvas.drawText(m.text,px,py,paint)
                        }
                    }
                }
                // Contrasting outline remains visible on light and dark photos.
                paint.style=Paint.Style.STROKE;paint.color=if(m.color==MarkColor.BLACK)Color.WHITE else Color.BLACK
                paint.strokeWidth=(short*.010f).coerceAtLeast(2f);geometry()
                paint.color=m.color.argb;paint.strokeWidth=(short*.0055f).coerceAtLeast(1f)
                if(m.kind==MarkKind.TEXT)paint.style=Paint.Style.FILL
                geometry()
            }
        }finally{canvas.restore()}
    }
}
