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
    val inbound=MutableStateFlow<Set<String>>(emptySet())
    fun stop(){engine?.stop(100,800);engine=null;inbound.value=emptySet()}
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
                    inbound.update{it+peerId}
                    val writer=launch{
                        db.changes.collect{
                            if(runCatching{db.paired(peerId)}.isFailure){
                                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY,"unpaired"))
                                return@collect
                            }
                            send(Frame.Text(it.toString()))
                        }
                    }
                    try{
                        for(frame in incoming){
                            if(frame is Frame.Close)break
                            if(runCatching{db.paired(peerId)}.isFailure){
                                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY,"unpaired"))
                                break
                            }
                        }
                    }finally{writer.cancel();inbound.update{it-peerId}}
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
        val max=when(route){"file"->FILE_LIMIT+28;"push"->BODY_LIMIT;"pull"->16777216;else->8192}
        val channel=call.receiveChannel()
        val out=ByteArrayOutputStream()
        val buf=ByteArray(32768)
        while(true){
            val n=channel.readAvailable(buf)
            if(n<0)break
            require(out.size()+n<=max)
            out.write(buf,0,n)
        }
        val body=out.toByteArray()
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
