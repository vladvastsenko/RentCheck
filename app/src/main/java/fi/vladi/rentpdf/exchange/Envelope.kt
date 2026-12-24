package fi.vladi.rentpdf.exchange

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class PasswordRequired:Exception()
/** Optional interoperable envelope. Authenticate all bytes before passing the ZIP to the parser. */
object Envelope {
    private val magic="RENTPDFE1".toByteArray(Charsets.US_ASCII)
    const val ITERATIONS=600000
    private const val SALT=16
    private const val NONCE=12
    private const val TAG=16
    private const val HEADER=9+SALT+NONCE
    private const val LIMIT=Container.MAX_TOTAL+32L*1024*1024
    private fun random(n:Int)=ByteArray(n).also{SecureRandom().nextBytes(it)}
    // PBKDF2-HMAC-SHA256 with UTF-8 bytes (not platform-dependent PBEKeySpec chars), one 32-byte block.
    internal fun key(password:String,salt:ByteArray,iterations:Int=ITERATIONS):ByteArray {
        require(password.isNotEmpty()&&password.length<=1024&&iterations>0)
        val secret=password.toByteArray(Charsets.UTF_8)
        try{
            val mac=Mac.getInstance("HmacSHA256");mac.init(SecretKeySpec(secret,"HmacSHA256"))
            var u=mac.doFinal(salt+byteArrayOf(0,0,0,1))
            val key=u.copyOf()
            repeat(iterations-1){
                val next=mac.doFinal(u);u.fill(0);u=next
                for(i in key.indices)key[i]=(key[i].toInt() xor u[i].toInt()).toByte()
            }
            u.fill(0);return key
        }finally{secret.fill(0)}
    }
    fun encrypt(input:InputStream,output:OutputStream,password:String){
        require(password.length>=8)
        val salt=random(SALT);val nonce=random(NONCE);val header=magic+salt+nonce
        val key=key(password,salt)
        try{
            val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,nonce));cipher.updateAAD(header)
            output.write(header)
            val buffer=ByteArray(65536);var total=0L
            while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=ENCRYPTED_LIMIT);cipher.update(buffer,0,n)?.let{output.write(it)}}
            output.write(cipher.doFinal())
        }finally{key.fill(0)}
    }
    /** For plain ZIP returns same stream (with probe bytes restored); for encrypted ZIP returns private temp. */
    fun decode(input:InputStream,password:String?,temp:File):InputStream{
        val probe=PushbackInputStream(input.buffered(),magic.size)
        val prefix=ByteArray(magic.size);var count=0
        while(count<prefix.size){val n=probe.read(prefix,count,prefix.size-count);if(n<0)break;count+=n}
        if(count!=magic.size||!prefix.contentEquals(magic)){probe.unread(prefix,0,count);return probe}
        if(password==null)throw PasswordRequired()
        val rest=ByteArray(SALT+NONCE);var offset=0
        while(offset<rest.size){val n=probe.read(rest,offset,rest.size-offset);require(n>0);offset+=n}
        val header=magic+rest
        val key=key(password,rest.copyOfRange(0,SALT))
        try{
            // GCM authentication must precede import. Android providers may buffer plaintext on decrypt,
            // so constrain encrypted content more tightly to avoid exhausting mobile memory.
            val cipher=Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,rest.copyOfRange(SALT,SALT+NONCE)))
            cipher.updateAAD(header)
            val encrypted=ByteArray(65536);var total=0L
            temp.outputStream().use{out->
                while(true){val n=probe.read(encrypted);if(n<0)break;total+=n;require(total<=ENCRYPTED_LIMIT+TAG);cipher.update(encrypted,0,n)?.let{out.write(it)}}
                out.write(cipher.doFinal())
            }
            return temp.inputStream()
        }catch(e:Throwable){temp.delete();throw e}finally{key.fill(0)}
    }
    const val ENCRYPTED_LIMIT=64L*1024*1024
}
