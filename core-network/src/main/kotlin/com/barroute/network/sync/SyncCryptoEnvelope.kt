package com.barroute.network.sync

import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import java.security.*
import java.security.spec.*
import java.security.interfaces.ECPublicKey
import java.math.BigInteger
import java.util.Base64
import javax.crypto.*
import javax.crypto.spec.*
import java.net.InetAddress

object SyncCryptoEnvelope {
    private val PIN_REGEX = Regex("[0-9]{6}")
    private val IPV4_REGEX = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})""")
    private val IPV6_REGEX = Regex("""[a-fA-F0-9:]*:[a-fA-F0-9:.]+""")

    val rng=SecureRandom()
    fun random(n:Int)=ByteArray(n).also(rng::nextBytes)
    fun encode64(data:ByteArray):String=Base64.getEncoder().encodeToString(data)
    fun bytes(s:String):ByteArray=Base64.getDecoder().decode(s)
    fun hex(data:ByteArray)=data.joinToString(""){"%02x".format(it)}
    fun sha(data:ByteArray)=hex(MessageDigest.getInstance("SHA-256").digest(data))
    fun sha(file:java.io.File):String{
        val md=MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(64*1024).use{ins->
            val buf=ByteArray(64*1024)
            while(true){val n=ins.read(buf);if(n<0)break;md.update(buf,0,n)}
        }
        return hex(md.digest())
    }
    fun hmac(key:ByteArray,data:ByteArray):ByteArray=Mac.getInstance("HmacSHA256").run{init(SecretKeySpec(key,"HmacSHA256"));doFinal(data)}
    fun proof(key:ByteArray,msg:String)=encode64(hmac(key,msg.toByteArray()))
    fun verify(key:ByteArray,msg:String,sig:String){require(MessageDigest.isEqual(hmac(key,msg.toByteArray()),bytes(sig)))}
    fun derive(key:ByteArray,salt:ByteArray,info:String)=hmac(hmac(salt,key),info.toByteArray()+byteArrayOf(1))
    fun ephemeral():KeyPair=KeyPairGenerator.getInstance("EC").apply{initialize(ECGenParameterSpec("secp256r1"),rng)}.generateKeyPair()
    fun pub(k:KeyPair):String{
        val w=(k.public as ECPublicKey).w
        fun field(n:BigInteger)=(ByteArray(32)+n.toByteArray()).takeLast(32).toByteArray()
        return encode64(byteArrayOf(4)+field(w.affineX)+field(w.affineY))
    }
    fun agree(k:KeyPair,peer:String,salt:ByteArray,pin:String):ByteArray{
        val raw=bytes(peer)
        require(pin.matches(PIN_REGEX)&&salt.size==16&&raw.size==65&&raw[0]==4.toByte())
        val point=ECPoint(BigInteger(1,raw.copyOfRange(1,33)),BigInteger(1,raw.copyOfRange(33,65)))
        val spec=ECPublicKeySpec(point,(k.public as ECPublicKey).params)
        val pk=KeyFactory.getInstance("EC").generatePublic(spec)
        val secret=KeyAgreement.getInstance("ECDH").run{init(k.private);doPhase(pk,true);generateSecret()}
        return derive(secret,salt,"barroute-pair-v1:$pin")
    }
    fun cipher(key:ByteArray,aad:String,data:ByteArray,encrypt:Boolean):ByteArray{
        require(key.size==32&&(encrypt||data.size>=28))
        val iv=if(encrypt)random(12) else data.copyOf(12)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(if(encrypt)Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE,SecretKeySpec(derive(key,iv,"barroute-envelope-v1"),"AES"),GCMParameterSpec(128,iv))
        cipher.updateAAD(aad.toByteArray())
        return if(encrypt)iv+cipher.doFinal(data) else cipher.doFinal(data,12,data.size-12)
    }
    fun wrap(key:ByteArray,aad:String,data:JsonObject):ByteArray{
        val body=cipher(key,aad,data.toString().toByteArray(),true)
        return buildJsonObject{put("iv",encode64(body.copyOf(12)));put("ct",encode64(body.copyOfRange(12,body.size)))}.toString().toByteArray()
    }
    fun unwrap(key:ByteArray,aad:String,data:ByteArray):JsonObject{
        val o=data.decodeToString().obj()
        val iv=bytes(o.str("iv"));require(iv.size==12)
        return cipher(key,aad,iv+bytes(o.str("ct")),false).decodeToString().obj()
    }
    fun signature(method:String,path:String,ts:Long,nonce:String,body:ByteArray)="$method\n$path\n$ts\n$nonce\n${sha(body)}"
    fun privateIp(host:String):Boolean=runCatching{
        val raw=host.trim().removeSurrounding("[","]").substringBefore('%')
        val v4=IPV4_REGEX.matchEntire(raw)
        if(v4!=null){
            require(v4.groupValues.drop(1).all{it.toInt() in 0..255})
        }else{
            require(IPV6_REGEX.matches(raw))
        }
        val ip=InetAddress.getByName(raw)
        val a=ip.address.map{it.toInt() and 255}
        if(ip.isLoopbackAddress) return@runCatching true
        if(a.size==16){
            // Handle IPv4-mapped IPv6 (::ffff:a.b.c.d)
            val isMapped=a.subList(0,10).all{it==0}&&a[10]==0xff&&a[11]==0xff
            if(isMapped){
                val b0=a[12];val b1=a[13]
                return@runCatching b0==127||b0==10||(b0==172&&b1 in 16..31)||(b0==192&&b1==168)||(b0==100&&b1 in 64..127)
            }
            (a[0] and 254)==252||ip.isLinkLocalAddress
        }else{
            ip.isSiteLocalAddress||(a[0]==100&&a[1] in 64..127)
        }
    }.getOrDefault(false)
}
