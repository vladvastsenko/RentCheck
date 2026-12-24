package fi.vladi.rentpdf.exchange

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/** RENTPDF canonical JSON v1: ASCII object keys, Unicode scalar strings, no floats. */
object Canonical {
    private val key = Regex("[A-Za-z0-9_./-]+")
    fun encode(value:Any?):ByteArray = render(value).toByteArray(Charsets.UTF_8)
    private fun render(value:Any?):String = when {
        value==null || value===JSONObject.NULL -> "null"
        value is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",", "{", "}") {
            require(key.matches(it)); quote(it)+":"+render(value.get(it))
        }
        value is JSONArray -> (0 until value.length()).joinToString(",", "[", "]"){render(value.get(it))}
        value is String -> quote(value)
        value is Boolean -> value.toString()
        value is Int || value is Long -> value.toString()
        else -> error("Unsupported JSON scalar")
    }
    private fun quote(value:String):String=buildString {
        append('"');var i=0
        while(i<value.length){
            val c=value[i++]
            when {
                c=='"' || c=='\\' -> {append('\\');append(c)}
                c.code<32 -> append("\\u"+c.code.toString(16).padStart(4,'0'))
                Character.isHighSurrogate(c) -> {require(i<value.length && Character.isLowSurrogate(value[i]));append(c);append(value[i++])}
                Character.isLowSurrogate(c) -> error("Invalid Unicode")
                else -> append(c)
            }
        }
        append('"')
    }
    // Require canonical bytes, which also rejects duplicated keys, invalid UTF-8 and ambiguous JSON syntax.
    fun readObject(file:File):JSONObject{
        require(file.length() in 2..MAX_JSON)
        val bytes=file.readBytes()
        val text=bytes.toString(Charsets.UTF_8)
        var depth=0;var quoted=false;var escaped=false
        text.forEach{c->
            if(quoted){if(escaped)escaped=false else if(c=='\\')escaped=true else if(c=='"')quoted=false}
            else when(c){'"'->quoted=true;'[','{'->{depth++;require(depth<=64)};']','}'->{depth--;require(depth>=0)}}
        }
        require(depth==0&&!quoted)
        val obj=JSONObject(text)
        require(encode(obj).contentEquals(bytes)){"Noncanonical JSON"}
        return obj
    }
    fun write(file:File,obj:JSONObject){file.parentFile?.mkdirs();file.writeBytes(encode(obj))}
    const val MAX_JSON=16L*1024*1024
    fun hash(bytes:ByteArray):String=MessageDigest.getInstance("SHA-256").digest(bytes).hex()
    fun hash(file:File):String{
        val digest=MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use{input->val buf=ByteArray(65536);while(true){val n=input.read(buf);if(n<0)break;digest.update(buf,0,n)}}
        return digest.digest().hex()
    }
    private fun ByteArray.hex()=joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
}
internal fun obj(vararg values:Pair<String,Any?>)=JSONObject().apply{values.forEach{(k,v)->put(k,v?:JSONObject.NULL)}}
internal fun arr(values:Iterable<Any?>)=JSONArray().apply{values.forEach{put(it?:JSONObject.NULL)}}
internal fun JSONArray.objects():List<JSONObject> =(0 until length()).map{getJSONObject(it)}
internal fun JSONObject.copyJson()=JSONObject(toString())
internal fun JSONObject.nullString(key:String):String?=if(isNull(key))null else getString(key)
internal fun JSONObject.text(key:String)=getString(key)
internal fun JSONObject.id(key:String)=getString(key).also{require(isUuid(it))}
internal fun isUuid(value:String)=runCatching{UUID.fromString(value).toString()==value}.getOrDefault(false)
internal fun sha(value:String)=value.also{require(it.matches(Regex("[0-9a-f]{64}")))}
internal fun iso(value:String)=value.also{require(Instant.parse(it).toString()==it)}
internal fun nowIso()=Instant.now().toString()
