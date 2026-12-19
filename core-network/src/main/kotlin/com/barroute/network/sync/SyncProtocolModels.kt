package com.barroute.network.sync

import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import com.barroute.network.sync.SyncCryptoEnvelope as C
import java.util.UUID

const val PROTO="barroute-sync-v1"
const val FILE_LIMIT=67108864
const val BODY_LIMIT=201326592
private val NONCE_REGEX=Regex("[0-9a-f]{32}")

@Serializable data class Stamp(val id:String,val updatedAt:Long,val deletedAt:Long=0,val hash:String){
    fun wins(other:Stamp?)=other==null||maxOf(updatedAt,deletedAt)>maxOf(other.updatedAt,other.deletedAt)||
        maxOf(updatedAt,deletedAt)==maxOf(other.updatedAt,other.deletedAt)&&hash>other.hash
}
typealias Meta=Map<String,Map<String,Stamp>>
@Serializable data class Peer(val deviceId:String,val deviceName:String,val platform:String,val lastHost:String,val lastPort:Int,
    val autoSyncEnabled:Boolean=false,val syncIncludeKeys:Boolean=false,val syncIncludePrefs:Boolean=true,val lastSyncAt:Long=0,val pairedAt:Long=now())
data class PeerKey(val peer:Peer,val key:ByteArray){
    override fun equals(other:Any?):Boolean=this===other||(other is PeerKey&&peer==other.peer&&key.contentEquals(other.key))
    override fun hashCode():Int=31*peer.hashCode()+key.contentHashCode()
}
data class SyncFile(val relPath:String,val bytes:ByteArray){
    override fun equals(other:Any?):Boolean=this===other||(other is SyncFile&&relPath==other.relPath&&bytes.contentEquals(other.bytes))
    override fun hashCode():Int=31*relPath.hashCode()+bytes.contentHashCode()
}
interface SyncStorage {
    fun hello():JsonObject
    fun generating():Boolean
    suspend fun paired(id:String):PeerKey
    suspend fun add(peer:PeerKey)
    suspend fun manifest(peer:Peer,since:Long):JsonObject
    suspend fun packet(peer:Peer,req:JsonObject):JsonObject
    suspend fun apply(peer:Peer,packet:JsonObject):Int
    suspend fun file(peer:Peer,rel:String):ByteArray
    suspend fun write(peer:Peer,rel:String,data:ByteArray)
    val changes:Flow<JsonObject>
    suspend fun synced(peer:Peer,ts:Long)
}
fun pairing(v:JsonObject,ip:String,port:Int,secret:ByteArray):PeerKey{
    val id=v.str("deviceId")
    require(C.privateIp(ip)&&port in 1..65535&&runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false))
    return PeerKey(Peer(id,v.str("deviceName").take(48),v.str("platform"),ip,port),secret)
}
class Handshake(val storage:SyncStorage){
    private data class Challenge(val host:String,val expires:Long,val key:ByteArray,val salt:ByteArray,val client:JsonObject)
    private val challenges=mutableMapOf<String,Challenge>()
    private val attempts=mutableMapOf<String,MutableList<Long>>()
    private val nonces=mutableMapOf<String,Long>()
    val code=MutableStateFlow("" to 0L)
    @Synchronized fun issue():String{
        challenges.clear()
        val pin=C.rng.nextInt(1000000).toString().padStart(6,'0')
        code.value=pin to now()+300000
        return pin
    }
    fun hello()=storage.hello().patch{put("pairable",code.value.second>now());put("timestamp",now());put("proto",PROTO)}
    @Synchronized fun init(host:String,client:JsonObject):JsonObject{
        val (pin,end)=code.value
        val ts=now()
        val clientId=client.str("deviceId")
        val clientPort=client.num("httpPort",47292)
        require(C.privateIp(host)&&ts<end&&clientId!=hello().str("deviceId")&&clientPort in 1..65535&&runCatching{UUID.fromString(clientId).toString()==clientId}.getOrDefault(false))
        attempts.entries.removeAll{(_,v)->v.removeAll{ts-it>60000};v.isEmpty()}
        val times=attempts.getOrPut(host){mutableListOf()};require(times.size<5);times+=ts
        challenges.entries.removeAll{it.value.expires<=ts}
        val sk=C.ephemeral();val salt=C.random(16);val cid=newId()
        val key=C.agree(sk,client.str("clientPubKeyB64"),salt,pin)
        challenges[cid]=Challenge(host,end,key,salt,client)
        return buildJsonObject{put("challengeId",cid);put("serverPubKeyB64",C.pub(sk));put("saltB64",C.encode64(salt))}
    }
    suspend fun confirm(host:String,v:JsonObject):JsonObject{
        val cid=v.str("challengeId")
        val ch=synchronized(this){
            val x=requireNotNull(challenges.remove(cid))
            require(x.host==host&&x.expires>now()&&x.expires==code.value.second)
            C.verify(x.key,"confirm:${x.client.str("deviceId")}:$cid",v.str("clientProofB64"))
            code.value="" to 0L;challenges.clear();x
        }
        storage.add(pairing(ch.client,host,ch.client.num("httpPort",47292),C.derive(ch.key,ch.salt,"barroute-secret-v1")))
        val h=hello()
        return h.patch{put("serverProofB64",C.proof(ch.key,"server:${h.str("deviceId")}:$cid"))}
    }
    suspend fun preAuth(get:(String)->String):PeerKey{
        val id=get("X-BarRoute-Device");val ts=get("X-BarRoute-Timestamp").toLong();val nonce=get("X-BarRoute-Nonce")
        val current=now()
        require(ts in current-120000..current+120000&&nonce.matches(NONCE_REGEX))
        val p=storage.paired(id)
        synchronized(nonces){
            nonces.entries.removeAll{current-it.value>300000}
            require(nonce !in nonces && nonces.size<50000)
        }
        return p
    }
    suspend fun auth(method:String,path:String,body:ByteArray,get:(String)->String):Pair<PeerKey,String>{
        val id=get("X-BarRoute-Device");val ts=get("X-BarRoute-Timestamp").toLong();val nonce=get("X-BarRoute-Nonce")
        val current=now()
        require(ts in current-120000..current+120000&&nonce.matches(NONCE_REGEX))
        val p=storage.paired(id)
        C.verify(p.key,C.signature(method,path,ts,nonce,body),get("X-BarRoute-Sig"))
        synchronized(nonces){
            nonces.entries.removeAll{current-it.value>300000}
            require(nonce !in nonces && nonces.size<50000);nonces[nonce]=current
        }
        return p to "$id$path$ts"
    }
}
fun deltaRequest(here:JsonObject,other:JsonObject,prefs:Boolean,keys:Boolean,full:Boolean)=buildJsonObject{
    if(!full)put("entities",buildJsonObject{
        other.mapAt("tables").forEach{(t,items)->
            val known=here.mapAt("tables").listAt(t).mapNotNull{it as? JsonObject}.associateBy{it.str("id")}
            val itemObjs=items.jsonArray.mapNotNull{it as? JsonObject}
            val selected=if(keys&&t=="connection_profiles"){
                itemObjs.mapNotNull{it["id"]}
            }else{
                itemObjs.filter{known[it.str("id")]!=it}.mapNotNull{it["id"]}
            }
            put(t,JsonArray(selected))
        }
    })
    put("includePrefs",prefs&&(full||keys||here["prefsMeta"]!=other["prefsMeta"]))
    put("includeKeys",keys);put("mode",if(full)"REPLACE_REMOTE" else "MERGE")
}
