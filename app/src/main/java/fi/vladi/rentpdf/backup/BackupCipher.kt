package fi.vladi.rentpdf.backup

import fi.vladi.rentpdf.exchange.Envelope
import java.io.*
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** RENTBACK1 framed encryption: each record is authenticated; a final empty record
 * and EOF are mandatory. The caller never imports until the entire stream verifies. */
object BackupCipher {
    private val magic="RENTBACK1".toByteArray(Charsets.US_ASCII)
    private const val CHUNK=1024*1024
    const val MAX_BYTES=2L*1024*1024*1024
    private fun random(n:Int)=ByteArray(n).also{SecureRandom().nextBytes(it)}
    private fun number(n:Int)=ByteBuffer.allocate(4).putInt(n).array()
    private fun crypt(mode:Int,key:ByteArray,header:ByteArray,nonce:ByteArray,index:Int,size:Int,data:ByteArray):ByteArray {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode,SecretKeySpec(key,"AES"),GCMParameterSpec(128,nonce+number(index)))
        cipher.updateAAD(header+number(index)+number(size))
        return cipher.doFinal(data)
    }
    fun encrypt(input:InputStream,output:OutputStream,password:String){
        require(password.length in 8..1024)
        val salt=random(16);val nonce=random(8);val header=magic+salt+nonce
        val key=Envelope.key(password,salt)
        try{
            val out=DataOutputStream(output);out.write(header)
            val buffer=ByteArray(CHUNK)
            var index=0;var total=0L
            while(true){
                var length=0
                while(length<buffer.size){val n=input.read(buffer,length,buffer.size-length);if(n<0)break;if(n>0)length+=n}
                total+=length;require(total<=MAX_BYTES)
                out.writeInt(length);out.write(crypt(Cipher.ENCRYPT_MODE,key,header,nonce,index++,length,buffer.copyOf(length)))
                if(length==0)break
            }
            out.flush();buffer.fill(0)
        }finally{key.fill(0)}
    }
    fun decrypt(input:InputStream,output:OutputStream,password:String){
        require(password.length in 8..1024)
        val source=DataInputStream(input)
        val header=ByteArray(magic.size+24);source.readFully(header)
        require(header.copyOfRange(0,magic.size).contentEquals(magic))
        val salt=header.copyOfRange(magic.size,magic.size+16)
        val nonce=header.copyOfRange(magic.size+16,header.size)
        val key=Envelope.key(password,salt)
        try{
            var index=0;var total=0L
            while(true){
                val size=source.readInt()
                require(size in 0..CHUNK)
                total+=size;require(total<=MAX_BYTES)
                val bytes=ByteArray(size+16);source.readFully(bytes)
                val clear=crypt(Cipher.DECRYPT_MODE,key,header,nonce,index++,size,bytes)
                require(clear.size==size)
                if(size==0){require(source.read()==-1);break}
                output.write(clear);clear.fill(0)
            }
            output.flush()
        }finally{key.fill(0)}
    }
}
