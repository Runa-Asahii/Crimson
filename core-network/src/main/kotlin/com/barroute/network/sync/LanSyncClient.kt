package com.barroute.network.sync

import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import com.barroute.network.sync.SyncCryptoEnvelope as C
import okhttp3.*
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LanSyncClient(private val db:SyncStorage){
    private val http=OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
        .connectTimeout(6,TimeUnit.SECONDS).readTimeout(120,TimeUnit.SECONDS).writeTimeout(120,TimeUnit.SECONDS).pingInterval(20,TimeUnit.SECONDS).build()
    private val mutex=Mutex()
    private fun base(ip:String,port:Int):String{
        require(C.privateIp(ip)&&port in 1..65535)
        return "http://"+(if(ip.contains(':'))"[$ip]" else ip)+":$port"
    }
    private fun fetch(req:Request,max:Int=BODY_LIMIT):Pair<Headers,ByteArray> = http.newCall(req).execute().use{r->
        check(r.code!=409){"GENERATION_IN_PROGRESS"}
        require(r.isSuccessful)
        val src=requireNotNull(r.body).source()
        val data=okio.Buffer()
        while(src.read(data,32768)!=-1L)require(data.size<=max)
        r.headers to data.readByteArray()
    }
    suspend fun pair(address:String,pin:String)=withContext(Dispatchers.IO){
        val ip=address.substringBeforeLast(':').removeSurrounding("[","]")
        val port=address.substringAfterLast(':').toInt()
        val url=base(ip,port)+"/sync/v1/pair/"
        fun post(route:String,obj:JsonObject)=fetch(Request.Builder().url(url+route).post(obj.toString().toRequestBody()).header("Content-Type","application/json").build(),16384).second.decodeToString().obj()
        val k=C.ephemeral()
        val hello=db.hello()
        val v=post("init",hello.patch{put("clientPubKeyB64",C.pub(k))})
        val cid=v.str("challengeId")
        val salt=C.bytes(v.str("saltB64"))
        val key=C.agree(k,v.str("serverPubKeyB64"),salt,pin)
        val h=post("confirm",buildJsonObject{
            put("challengeId",cid);put("clientProofB64",C.proof(key,"confirm:${hello.str("deviceId")}:$cid"))
        })
        C.verify(key,"server:${h.str("deviceId")}:$cid",h.str("serverProofB64"))
        db.add(pairing(h,ip,port,C.derive(key,salt,"barroute-secret-v1")))
    }
    private inner class Link(val auth:PeerKey){
        val p=auth.peer
        val id=db.hello().str("deviceId")
        val key=auth.key
        fun signed(method:String,path:String,ts:Long,data:ByteArray):Request.Builder{
            val nonce=C.hex(C.random(16))
            return Request.Builder().url(base(p.lastHost,p.lastPort)+path)
                .header("X-BarRoute-Device",id).header("X-BarRoute-Nonce",nonce).header("X-BarRoute-Timestamp",ts.toString())
                .header("X-BarRoute-Sig",C.proof(key,C.signature(method,path,ts,nonce,data)))
                .method(method,if(method=="GET")null else data.toRequestBody())
        }
        suspend fun call(action:String,obj:JsonObject?=null,rel:String?=null,upload:Boolean=false):JsonObject{
            val ts=now()
            val path="/sync/v1/$action"
            val aad="$id$path$ts"
            val raw=if(upload)db.file(p,requireNotNull(rel))else null
            val body=when{raw!=null->C.cipher(key,aad,raw,true);obj!=null->C.wrap(key,aad,obj);else->byteArrayOf()}
            val req=signed(if(upload)"PUT" else if(obj!=null)"POST" else "GET",path,ts,body)
            if(raw!=null)req.header("X-Plain-SHA256",C.sha(raw))
            val (headers,resp)=fetch(req.build(),if(rel!=null)FILE_LIMIT+28 else BODY_LIMIT)
            if(rel!=null&&!upload){
                val data=C.cipher(key,aad,resp,false)
                require(C.sha(data)==headers["X-Plain-SHA256"])
                db.write(p,rel,data)
                return JsonObject(emptyMap())
            }
            return C.unwrap(key,aad,resp)
        }
        suspend fun files(from:JsonObject,to:JsonObject,push:Boolean,prefs:Boolean){
            val present=to.listAt("files").associate{it.jsonObject.str("relPath") to it.jsonObject.str("sha256")}
            for(f in from.listAt("files").map{it.jsonObject}){
                val rel=f.str("relPath")
                if((!prefs&&rel.startsWith("extensions/"))||present[rel]==f.str("sha256"))continue
                val escaped=java.net.URLEncoder.encode(rel,"UTF-8").replace("+","%20")
                call("file?path=$escaped",rel=rel,upload=push)
            }
        }
    }
    suspend fun sync(id:String,mode:String="MERGE",auto:Boolean=false)=withContext(Dispatchers.IO){mutex.withLock{
        val link=Link(db.paired(id))
        val p=link.p
        val ts=now()
        val since=if(auto)(p.lastSyncAt-120000).coerceAtLeast(0) else 0L
        check(!db.generating()){"GENERATION_IN_PROGRESS"}
        val remote=link.call("manifest?since=$since")
        check(!remote.bool("isGenerating")){"GENERATION_IN_PROGRESS"}
        var local=db.manifest(p,since)
        val keys=p.syncIncludeKeys&&remote.bool("includeKeys")
        val prefs=p.syncIncludePrefs&&remote.bool("includePrefs")
        var got=0;var sent=0
        if(mode!="PUSH"){
            val packet=link.call("pull",deltaRequest(local,remote,prefs,keys,mode=="PULL"))
            link.files(remote,local,false,prefs)
            got=db.apply(p,packet)
            if(mode=="MERGE"&&got>0)local=db.manifest(p,since)
        }
        if(mode!="PULL"){
            val packet=db.packet(p,deltaRequest(remote,local,prefs,keys,mode=="PUSH"))
            link.files(local,remote,true,prefs)
            sent=link.call("push",packet).num("applied")
        }
        db.synced(p,ts)
        "接收 $got 项，发送 $sent 项，冲突按时间与摘要裁决"
    }}
    suspend fun watch(id:String,online:(Boolean)->Unit,report:(String)->Unit)=coroutineScope{
        var tries=0
        while(isActive){
            val events=Channel<Unit>(Channel.CONFLATED)
            val opened=CompletableDeferred<Boolean>()
            var ws:WebSocket?=null
            try{
                val link=Link(db.paired(id))
                ws=http.newWebSocket(link.signed("GET","/sync/v1/events",now(),byteArrayOf()).build(),object:WebSocketListener(){
                    override fun onOpen(webSocket:WebSocket,response:Response){
                        opened.complete(true)
                        events.trySend(Unit)
                    }
                    override fun onMessage(webSocket:WebSocket,text:String){
                        val e=text.safeObj()?:return
                        if(e.str("type")=="delta"&&e.str("originDeviceId")!=link.id)events.trySend(Unit)
                    }
                    override fun onClosing(webSocket:WebSocket,code:Int,reason:String){
                        webSocket.close(1000,null)
                        opened.complete(false)
                        events.close()
                    }
                    override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){
                        opened.complete(false)
                        events.close()
                    }
                })
                if(!opened.await()) throw IllegalStateException("WS_CONNECT_FAILED")
                online(true);tries=0
                val changes=launch{db.changes.collect{events.trySend(Unit)}}
                try{
                    for(event in events){
                        while(db.generating())delay(200)
                        try{
                            report(sync(id,auto=true))
                        }catch(e:IllegalStateException){
                            if(e.message=="GENERATION_IN_PROGRESS"){
                                delay(1500)
                                events.trySend(Unit)
                            }else throw e
                        }
                    }
                }finally{changes.cancel()}
            }catch(e:CancellationException){throw e}catch(_:Exception){report("连接中断，稍后自动重连")}
            finally{ws?.cancel();online(false)}
            delay(listOf(2000L,4000L,8000L,30000L)[tries.coerceAtMost(3)]);tries++
        }
    }
}
