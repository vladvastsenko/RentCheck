package fi.vladi.rentpdf.data
import org.json.JSONArray

data class Point(val x:Float,val y:Float)
object SignatureCodec {
    fun encode(strokes:List<List<Point>>):String=JSONArray().apply{
        strokes.filter{it.size>=2}.forEach{stroke->put(JSONArray().apply{stroke.forEach{p->put(JSONArray().put(p.x.toDouble()).put(p.y.toDouble()))}})}
    }.toString()
    fun decode(encoded:String):List<List<Point>> = runCatching {
        val root=JSONArray(encoded)
        require(root.length()<=300)
        (0 until root.length()).map { i ->
            val arr=root.getJSONArray(i);require(arr.length()<=20000)
            (0 until arr.length()).map { j-> val p=arr.getJSONArray(j);Point(p.getDouble(0).toFloat().coerceIn(0f,1f),p.getDouble(1).toFloat().coerceIn(0f,1f)) }
        }.filter { it.size>=2 }
    }.getOrDefault(emptyList())
}
