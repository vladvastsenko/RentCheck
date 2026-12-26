package fi.vladi.rentpdf.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import fi.vladi.rentpdf.ui.Labels
import fi.vladi.rentpdf.R

internal const val LOCK_AFTER_MS=60_000L
internal fun shouldAutoLock(enabled:Boolean,screenOff:Boolean,elapsed:Long)=enabled&&(screenOff||elapsed>=LOCK_AFTER_MS)

/** Android owns the screen credential and biometric verification. No app PIN,
 * password verifier or biometric data is stored or included in backups.
 * This is a local UI access gate, not encryption of the Room database. */
class AppLock(private val activity:AppCompatActivity){
    private val prefs=activity.getSharedPreferences("app-lock-v1",Context.MODE_PRIVATE)
    private val keyguard=activity.getSystemService(KeyguardManager::class.java)
    var enabled by mutableStateOf(prefs.getBoolean("device_auth",false))
        private set
    var locked by mutableStateOf(enabled)
        private set
    var authenticating by mutableStateOf(false)
        private set
    private var stoppedAt:Long?=null
    private var generation=0L
    private var callback:((Boolean)->Unit)?=null
    private var prompt:BiometricPrompt?=null
    private var credentialInFlight=false
    private var credentialToken=0L
    private val credential=activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        val token=credentialToken;credentialInFlight=false
        finish(token,result.resultCode==Activity.RESULT_OK)
    }
    init{secureWindow()}
    private var deviceSecure by mutableStateOf(keyguard.isDeviceSecure)
    fun available()=deviceSecure
    private fun secureWindow(){
        if(enabled)activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    fun onStop(){stoppedAt=SystemClock.elapsedRealtime()}
    fun onStart(){
        deviceSecure=keyguard.isDeviceSecure
        val elapsed=stoppedAt?.let{SystemClock.elapsedRealtime()-it}?:0
        stoppedAt=null
        if(shouldAutoLock(enabled,false,elapsed)&&!locked)lockNow()
    }
    fun screenOff(){if(shouldAutoLock(enabled,true,0))lockNow()}
    private fun lockNow(){
        locked=true
        cancelAuthentication()
    }
    private fun finish(token:Long,success:Boolean){
        if(token!=generation)return
        val done=callback?:return
        callback=null;prompt=null;authenticating=false
        done(success)
    }
    fun cancelAuthentication(){
        generation++
        val previous=callback;callback=null;authenticating=false
        val old=prompt;prompt=null;runCatching{old?.cancelAuthentication()}
        previous?.invoke(false)
    }
    @Suppress("DEPRECATION")
    private fun launchCredential(token:Long,l:Labels){
        if(token!=generation||callback==null)return
        if(credentialInFlight){finish(token,false);return}
        val intent=keyguard.createConfirmDeviceCredentialIntent("RentPDF",l.s(R.string.protection_unlock))
        if(intent==null){finish(token,false);return}
        credentialToken=token;credentialInFlight=true
        try{credential.launch(intent)}catch(_:Exception){credentialInFlight=false;finish(token,false)}
    }
    private fun authenticate(l:Labels,done:(Boolean)->Unit){
        if(callback!=null||credentialInFlight||!available()){done(false);return}
        val token=++generation;callback=done;authenticating=true
        val combined=Build.VERSION.SDK_INT>=30
        val strong=BiometricManager.Authenticators.BIOMETRIC_STRONG
        if(!combined&&BiometricManager.from(activity).canAuthenticate(strong)!=BiometricManager.BIOMETRIC_SUCCESS){launchCredential(token,l);return}
        val auth=object:BiometricPrompt.AuthenticationCallback(){
            override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult){finish(token,true)}
            override fun onAuthenticationError(errorCode:Int,errString:CharSequence){
                if(token!=generation||callback==null)return
                if(!combined&&errorCode in setOf(BiometricPrompt.ERROR_NEGATIVE_BUTTON,BiometricPrompt.ERROR_LOCKOUT,BiometricPrompt.ERROR_LOCKOUT_PERMANENT,BiometricPrompt.ERROR_NO_BIOMETRICS,BiometricPrompt.ERROR_HW_UNAVAILABLE)){
                    prompt=null;launchCredential(token,l)
                }else finish(token,false)
            }
        }
        try{
            val p=BiometricPrompt(activity,ContextCompat.getMainExecutor(activity),auth);prompt=p
            val info=BiometricPrompt.PromptInfo.Builder().setTitle("RentPDF")
            if(combined)info.setAllowedAuthenticators(strong or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            else info.setAllowedAuthenticators(strong).setNegativeButtonText(l.s(R.string.protection_pin))
            p.authenticate(info.build())
        }catch(_:Exception){finish(token,false)}
    }
    fun unlock(l:Labels,done:(Boolean)->Unit){
        if(!enabled){locked=false;done(true);return}
        authenticate(l){ok->if(ok)locked=false;done(ok)}
    }
    fun configure(value:Boolean,l:Labels,done:(Boolean)->Unit){
        if(locked){done(false);return}
        if(value==enabled){done(true);return}
        authenticate(l){ok->
            val saved=ok&&!locked&&prefs.edit().putBoolean("device_auth",value).commit()
            if(saved){enabled=value;locked=false;secureWindow()}
            done(saved)
        }
    }
}
