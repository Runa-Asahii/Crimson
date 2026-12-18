package com.barroute.app.service

import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import com.barroute.data.repository.*
import com.barroute.network.sync.*
import android.net.wifi.WifiManager
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncCoordinator @Inject constructor(private val repo:Repository,private val generation:GenerationCoordinator){
    val storage=SyncRepository(repo){generation.state.value.running}
    val gate=Handshake(storage)
    private val client=LanSyncClient(storage)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    val page=MutableStateFlow(false)
    val found=MutableStateFlow<Map<String,JsonObject>>(emptyMap())
    private val outboundOnline=MutableStateFlow<Set<String>>(emptySet())
    private val inboundPeers=MutableStateFlow<Set<String>>(emptySet())
    val online:StateFlow<Set<String>> = combine(outboundOnline,inboundPeers){a,b->a+b}.stateIn(scope,SharingStarted.Eagerly,emptySet())
    val logs=MutableStateFlow<List<String>>(emptyList())
    val addresses=MutableStateFlow<List<String>>(emptyList())
    val busy=MutableStateFlow(false)
    fun log(msg:String){logs.update{(listOf(java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.ROOT).format(java.util.Date())+"  "+msg)+it).take(20)}}
    private fun formatAddr(ip:String,port:Int)=if(ip.contains(':'))"[$ip]:$port" else "$ip:$port"
    private var started=false
    @Synchronized fun start(){
        if(started)return
        started=true
        scope.launch{
            storage.config=repo.prefs.flow.first()
            val enabled=combine(repo.prefs.flow,page){prefs,visible->
                storage.config=prefs
                if(prefs.syncServerEnabled||visible)prefs.syncPort else null
            }.distinctUntilChanged().stateIn(scope,SharingStarted.Eagerly,null)
            launch{
                enabled.collectLatest{port->
                    if(port==null)return@collectLatest
                    val server=LanSyncServer(gate)
                    val lock=runCatching{repo.context.applicationContext.getSystemService(WifiManager::class.java).createMulticastLock("BarRoute").apply{acquire()}}.getOrNull()
                    try{
                        server.start(port);log("正在监听 TCP $port")
                        coroutineScope{
                            launch{server.inbound.collect{inboundPeers.value=it}}
                            launch{
                                while(isActive){
                                    addresses.value=LanSyncDiscovery.interfaces().mapNotNull{it.address.hostAddress}.map{formatAddr(it,port)}
                                    found.update{it.filterValues{v->now()-v.lng("seen")<11000}}
                                    delay(3000)
                                }
                            }
                            try{
                                LanSyncDiscovery.run(gate){ip,v->
                                    val devId=v.str("deviceId")
                                    val devPort=v.num("httpPort",47292)
                                    found.update{it+(devId to v.patch{put("address",formatAddr(ip,devPort));put("seen",now())})}
                                    // Refresh paired peer's IP/port automatically on DHCP change
                                    launch{
                                        runCatching{
                                            val existing=storage.paired(devId)
                                            if(existing.peer.lastHost!=ip||existing.peer.lastPort!=devPort){
                                                storage.add(existing.copy(peer=existing.peer.copy(lastHost=ip,lastPort=devPort)))
                                            }
                                        }
                                    }
                                }
                            }catch(e:CancellationException){throw e}
                            catch(_:Exception){log("广播不可用，可手动输入地址")}
                            awaitCancellation()
                        }
                    }catch(e:CancellationException){throw e}catch(_:Exception){log("监听失败，请检查端口是否被占用")}
                    finally{server.stop();inboundPeers.value=emptySet();if(lock?.isHeld==true)lock.release();gate.code.value="" to 0L}
                }
            }
            launch{
                combine(enabled,storage.peers){port,peers->peers.filter{port!=null&&it.autoSyncEnabled}.map{it.copy(lastSyncAt=0)}}
                    .distinctUntilChanged().collectLatest{peers->coroutineScope{
                        val myId=storage.config.syncDeviceId
                        peers.forEach{p->launch{
                            if(myId>p.deviceId)delay(350)
                            while(isActive){
                                if(myId>p.deviceId&&p.deviceId in inboundPeers.value){
                                    delay(2000)
                                    continue
                                }
                                client.watch(p.deviceId,{on->outboundOnline.update{if(on)it+p.deviceId else it-p.deviceId}},::log)
                            }
                        }}
                    }}
            }
        }
    }
    private fun task(block:suspend ()->String){scope.launch{
        busy.value=true
        try{log(block())}catch(e:CancellationException){throw e}catch(e:Exception){
            log(if(e.message=="GENERATION_IN_PROGRESS")"生成中，已拒绝覆盖" else "操作失败，请检查局域网、配对码、设备时间与可用空间")
        }finally{busy.value=false}
    }}
    fun pair(ip:String,pin:String)=task{client.pair(ip.trim(),pin.trim());"配对成功"}
    fun perform(p:Peer,mode:String)=task{client.sync(p.deviceId,mode)}
    fun change(p:Peer)=task{
        storage.add(storage.paired(p.deviceId).copy(peer=p))
        if(p.autoSyncEnabled)repo.prefs.change{it.copy(syncServerEnabled=true)}
        "设备选项已更新"
    }
    fun forget(p:Peer)=task{storage.dao.forget(p.deviceId);"已解除配对"}
}
