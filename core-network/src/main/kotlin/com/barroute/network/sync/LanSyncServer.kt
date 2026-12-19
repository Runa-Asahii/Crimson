package com.barroute.network.sync

import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import com.barroute.network.sync.SyncCryptoEnvelope as C
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import io.ktor.utils.io.*
import java.io.ByteArrayOutputStream
import java.time.Duration

class LanSyncServer(val gate:Handshake){
    private val db=gate.storage
    private var engine:ApplicationEngine?=null
    private val inboundLock=Any()
    private val bigBodySemaphore=kotlinx.coroutines.sync.Semaphore(1)
    private val pullSemaphore=kotlinx.coroutines.sync.Semaphore(2)
    private val inboundConns=MutableStateFlow<Map<String,Set<String>>>(emptyMap())
    val inbound=MutableStateFlow<Set<String>>(emptySet())
    private suspend fun isStillPaired(peerId:String):Boolean=try{
        db.paired(peerId);true
    }catch(e:kotlinx.coroutines.CancellationException){
        throw e
    }catch(_:Exception){false}
    fun stop(){engine?.stop(100,800);engine=null;inboundConns.value=emptyMap();inbound.value=emptySet()}
    fun start(port:Int){
        stop()
        engine=embeddedServer(CIO,port=port,host="0.0.0.0"){
            install(WebSockets){pingPeriod=Duration.ofSeconds(20);maxFrameSize=4096}
            routing{
                webSocket("/sync/v1/events"){
                    val req=call.request
                    require(C.privateIp(req.local.remoteAddress))
                    val (who,_)=gate.auth("GET",req.uri,byteArrayOf()){req.headers[it].orEmpty()}
                    val peerId=who.peer.deviceId
                    val connId=java.util.UUID.randomUUID().toString()
                    synchronized(inboundLock){
                        val nextAdd=inboundConns.updateAndGet{m->m+(peerId to (m[peerId].orEmpty()+connId))}
                        inbound.value=nextAdd.keys
                    }
                    val writer=launch{
                        db.changes.collect{
                            if(!isStillPaired(peerId)){
                                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY,"unpaired"))
                                return@collect
                            }
                            send(Frame.Text(it.toString()))
                        }
                    }
                    try{
                        for(frame in incoming){
                            if(frame is Frame.Close)break
                            if(!isStillPaired(peerId)){
                                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY,"unpaired"))
                                break
                            }
                        }
                    }finally{
                        writer.cancel()
                        synchronized(inboundLock){
                            val nextRem=inboundConns.updateAndGet{m->
                                val left=m[peerId].orEmpty()-connId
                                if(left.isEmpty())m-peerId else m+(peerId to left)
                            }
                            inbound.value=nextRem.keys
                        }
                    }
                }
                route("/sync/v1/{action...}"){
                    handle{
                        try{process(call)}
                        catch(e:kotlinx.coroutines.CancellationException){throw e}
                        catch(e:IllegalStateException){
                            if(e.message=="GENERATION_IN_PROGRESS"){
                                call.respondText("""{"code":"GENERATION_IN_PROGRESS"}""",ContentType.Application.Json,HttpStatusCode.Conflict)
                            }else{
                                call.respondText("""{"code":"REJECTED"}""",ContentType.Application.Json,HttpStatusCode.Forbidden)
                            }
                        }
                        catch(_:Exception){call.respondText("""{"code":"REJECTED"}""",ContentType.Application.Json,HttpStatusCode.Forbidden)}
                    }
                }
            }
        }.start(false)
    }
    private suspend fun process(call:ApplicationCall){
        val req=call.request
        val ip=req.local.remoteAddress
        require(C.privateIp(ip))
        val route=req.path().removePrefix("/sync/v1/")
        val verb=req.httpMethod.value
        val isPublic=(verb=="GET"&&route=="hello")||(verb=="POST"&&(route=="pair/init"||route=="pair/confirm"))
        if(!isPublic){
            try{
                gate.preAuth{req.headers[it].orEmpty()}
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){
                return call.respondText("""{"code":"UNAUTHORIZED"}""",ContentType.Application.Json,HttpStatusCode.Unauthorized)
            }
        }
        val max=when("$verb $route"){
            "GET hello","GET manifest","GET file"->0
            "POST pair/init","POST pair/confirm"->4096
            "POST pull"->16777216
            "POST push"->BODY_LIMIT
            "PUT file"->FILE_LIMIT+28
            else->return call.respond(HttpStatusCode.NotFound)
        }
        val cl=req.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        if(cl!=null&&cl>max)return call.respond(HttpStatusCode.PayloadTooLarge)
        val sem=when{max>16777216->bigBodySemaphore;max>4096->pullSemaphore;else->null}
        if(sem!=null&&!sem.tryAcquire())return call.respond(HttpStatusCode.TooManyRequests)
        var statusErr:HttpStatusCode?=null
        val body=try{
            if(max==0)byteArrayOf()
            else{
                val channel=call.receiveChannel()
                val initCap=if(cl!=null&&cl in 1L..65536L)cl.toInt()else 8192
                val out=ByteArrayOutputStream(initCap)
                val buf=ByteArray(32768)
                var tooLarge=false
                val ok=withTimeoutOrNull(30_000L){
                    while(true){
                        val n=channel.readAvailable(buf)
                        if(n<0)break
                        if(out.size()+n>max){tooLarge=true;break}
                        out.write(buf,0,n)
                    }
                    true
                }
                if(ok==null){statusErr=HttpStatusCode.RequestTimeout;byteArrayOf()}
                else if(tooLarge){statusErr=HttpStatusCode.PayloadTooLarge;byteArrayOf()}
                else out.toByteArray()
            }
        }finally{
            sem?.release()
        }
        statusErr?.let{return call.respond(it)}
        val reply=when("$verb $route"){
            "GET hello"->gate.hello()
            "POST pair/init"->gate.init(ip,body.decodeToString().obj())
            "POST pair/confirm"->gate.confirm(ip,body.decodeToString().obj())
            else->null
        }
        if(reply!=null)return call.respondText(reply.toString(),ContentType.Application.Json)
        val (auth,aad)=gate.auth(verb,req.uri,body){req.headers[it].orEmpty()}
        val (peer,key)=auth
        if(db.generating()&&(route=="push"||verb=="PUT"))return call.respondText("""{"code":"GENERATION_IN_PROGRESS"}""",ContentType.Application.Json,HttpStatusCode.Conflict)
        val path=req.queryParameters["path"].orEmpty()
        val result=when("$verb $route"){
            "GET manifest"->db.manifest(peer,req.queryParameters["since"]?.toLongOrNull()?:0)
            "POST pull"->db.packet(peer,C.unwrap(key,aad,body))
            "POST push"->{
                val n=db.apply(peer,C.unwrap(key,aad,body))
                buildJsonObject{put("applied",n)}
            }
            "GET file"->{
                val raw=db.file(peer,path)
                call.response.header("X-Plain-SHA256",C.sha(raw))
                return call.respondBytes(C.cipher(key,aad,raw,true),ContentType.Application.OctetStream)
            }
            "PUT file"->{
                val raw=C.cipher(key,aad,body,false)
                require(req.headers["X-Plain-SHA256"]==C.sha(raw))
                db.write(peer,path,raw)
                buildJsonObject{put("ok",true)}
            }
            else->error("route")
        }
        call.respondBytes(C.wrap(key,aad,result),ContentType.Application.Json)
    }
}
