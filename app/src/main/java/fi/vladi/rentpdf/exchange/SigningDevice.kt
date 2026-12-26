package fi.vladi.rentpdf.exchange

import android.content.Context
import android.provider.Settings
import android.util.AtomicFile
import java.io.File

/**
 * Offline, document-scoped device separation. This is not device attestation or
 * proof of identity. No raw Android ID is exported. A reset, profile change, or
 * modified client can bypass device identification; the receiver can detect
 * duplicate tags, not prove physical device ownership.
 */
internal class SigningDevice(
    val tag:String,
    private val lookup:()->String?,
    private val bind:(String)->Unit
){
    init { sha(tag) }
    fun participant():String?=lookup()
    fun claim(participant:String){require(isUuid(participant));check(lookup().let{it==null||it==participant});bind(participant)}
}

internal class DeviceBindings(context:Context){
    private val app=context.applicationContext
    private val root=File(app.noBackupFilesDir,"signing-bindings").apply{check(isDirectory||mkdirs())}
    private fun read(file:File):String?{
        val atomic=AtomicFile(file)
        return try{atomic.openRead().use{it.readBytes().toString(Charsets.UTF_8)}.also{require(isUuid(it))}}
        catch(e:java.io.FileNotFoundException){if(file.exists()||File(file.path+".bak").exists())throw e else null}
    }
    @android.annotation.SuppressLint("HardwareIds")
    fun forDocument(id:String):SigningDevice{
        require(isUuid(id))
        val identifier=requireNotNull(Settings.Secure.getString(app.contentResolver,Settings.Secure.ANDROID_ID)).also{require(it.isNotBlank())}
        val tag=Canonical.hash("RentPDF-device-v1\u0000$id\u0000android:$identifier".toByteArray(Charsets.UTF_8))
        val file=File(root,id)
        return SigningDevice(tag,{synchronized(lock){read(file)}},{participant->
            synchronized(lock){
                val old=read(file)
                check(old==null||old==participant){"This device already belongs to another participant"}
                if(old==null){
                    val atomic=AtomicFile(file);val stream=atomic.startWrite()
                    try{stream.write(participant.toByteArray(Charsets.UTF_8));stream.fd.sync();atomic.finishWrite(stream)}
                    catch(t:Throwable){atomic.failWrite(stream);throw t}
                }
            }
        })
    }
    private companion object{val lock=Any()}
}
