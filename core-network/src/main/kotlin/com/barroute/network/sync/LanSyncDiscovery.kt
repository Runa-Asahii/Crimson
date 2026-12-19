package com.barroute.network.sync

import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import java.net.*
import com.barroute.network.sync.SyncCryptoEnvelope as C

object LanSyncDiscovery{
    internal fun interfacePriority(name:String,addr:Inet4Address):Pair<Int,Int>{
        val lo=name.lowercase()
        val kind=when{
            lo.startsWith("wlan")||lo.startsWith("eth")||lo.startsWith("ap")||lo.startsWith("en")->0
            listOf("tun","tap","rmnet","ccmni","dummy","vpn","wg","tailscale","zerotier","clash","mihomo","docker","veth").any{it in lo}->2
            else->1
        }
        val b=addr.address.map{it.toInt() and 255}
        val net=when{
            b[0]==192&&b[1]==168->0
            b[0]==10->1
            b[0]==172&&b[1] in 16..31->2
            else->3
        }
        return kind to net
    }
    fun interfaces()=runCatching{
        NetworkInterface.getNetworkInterfaces().toList()
            .filter{it.isUp&&!it.isLoopback&&!it.isPointToPoint}
            .flatMap{nif->nif.interfaceAddresses.map{nif.name to it}}
            .filter{(_,it)->
                val a=it.address
                a is Inet4Address&&!a.isLoopbackAddress&&it.broadcast!=null&&C.privateIp(a.hostAddress.orEmpty())
            }
            .sortedWith(compareBy({interfacePriority(it.first,it.second.address as Inet4Address).first},{interfacePriority(it.first,it.second.address as Inet4Address).second}))
            .map{it.second}
    }.getOrDefault(emptyList())
    suspend fun run(gate:Handshake,seen:(String,JsonObject)->Unit)=withContext(Dispatchers.IO){
        DatagramSocket(null).use{ socket->
            socket.reuseAddress=true;socket.broadcast=true;socket.soTimeout=500
            socket.bind(InetSocketAddress(47291))
            var next=0L
            while(isActive){
                if(now()>=next){
                    next=now()+3000
                    val data=gate.hello().toString().toByteArray()
                    val targets=interfaces().mapNotNull{it.broadcast}+InetAddress.getByName("255.255.255.255")
                    if(data.size<=512)targets.distinct().forEach{runCatching{socket.send(DatagramPacket(data,data.size,it,47291))}}
                }
                runCatching{
                    val p=DatagramPacket(ByteArray(513),513)
                    socket.receive(p)
                    val host=p.address.hostAddress.orEmpty()
                    require(C.privateIp(host)&&p.length<=512)
                    val v=p.data.decodeToString(0,p.length).obj()
                    if(v.str("proto")==PROTO&&v.str("deviceId")!=gate.hello().str("deviceId")&&v.num("httpPort") in 1..65535)seen(host,v)
                }
            }
        }
    }
}
