package com.barroute.app.feature.studio

import com.barroute.engine.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import androidx.compose.runtime.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.barroute.app.Ui
import com.barroute.app.designsystem.*
import com.google.zxing.*

@Composable
fun Ui.SyncScreen(){
    DisposableEffect(sync){sync.page.value=true;onDispose{sync.page.value=false}}
    val pin by sync.gate.code.collectAsState()
    val ips by sync.addresses.collectAsState()
    val found by sync.found.collectAsState()
    val peers by remember(sync){sync.storage.peers}.collectAsState(emptyList())
    val online by sync.online.collectAsState()
    val logs by sync.logs.collectAsState()
    val isBusy by sync.busy.collectAsState()
    var host by remember{mutableStateOf("")}
    var input by remember{mutableStateOf("")}
    var port by remember(pref.syncPort){mutableStateOf(pref.syncPort.toString())}
    var name by remember(pref.syncDeviceName){mutableStateOf(pref.syncDeviceName)}
    var tick by remember{mutableLongStateOf(now())}
    LaunchedEffect(pin){
        tick=now()
        while(isActive&&pin.second>now()){
            delay(1000)
            tick=now()
        }
    }
    var confirm by remember{mutableStateOf<Pair<String,()->Unit>?>(null)}
    confirm?.let{(msg,run)->Confirm("确认操作",msg,{confirm=null}){confirm=null;run()}}
    Page("双端同 Wi-Fi 同步"){
        Glass{
            Toggle("允许同 Wi-Fi 设备发现与同步",pref.syncServerEnabled){on->preference{it.copy(syncServerEnabled=on)}}
            Caption("打开此页期间会临时监听。仅在可信的私有网络中配对。")
            Field("本机名称",name){name=it.take(48)}
            Field("监听端口",port){port=it.filter(Char::isDigit).take(5)}
            Item("保存设备信息"){val n=port.toIntOrNull()?:0
                if(n in 1024..65535&&name.isNotBlank())preference{it.copy(syncDeviceName=name,syncPort=n)}else toast("请输入名称与有效端口")}
            Label(ips.joinToString(" · ").ifEmpty{"等待局域网连接"})
            Action("展示配对码",!isBusy){sync.gate.issue()}
            if(pin.second>tick){
                Label(pin.first+"  ·  "+((pin.second-tick)/1000).coerceAtLeast(1)+" 秒后失效")
                ips.firstOrNull()?.let{ip->
                    val bmp=remember(ip,pin){
                        runCatching{
                            val mat=MultiFormatWriter().encode("barroute://pair?address=$ip&pin=${pin.first}",BarcodeFormat.QR_CODE,384,384)
                            android.graphics.Bitmap.createBitmap(IntArray(384*384){if(mat[it%384,it/384])-16777216 else -1},384,384,android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
                        }.getOrNull()
                    }
                    bmp?.let{img->
                        Box(Modifier.fillMaxWidth().padding(vertical=6.dp),contentAlignment=Alignment.Center){
                            Box(Modifier.background(Color.White,RoundedCornerShape(12.dp)).border(1.dp,ink.stroke,RoundedCornerShape(12.dp)).padding(8.dp)){
                                Image(img,"配对二维码",Modifier.size(192.dp))
                            }
                        }
                    }
                }
            }
        }
        Glass{
            Label("发现附近的设备")
            found.values.forEach{v->Item(v.str("deviceName"),v.str("address")){host=v.str("address")}}
            if(found.isEmpty())Caption("未收到广播时可手动输入对方的 IP 和端口。")
            Field("IP:端口",host){host=it}
            Field("对方的六位配对码",input){input=it.filter(Char::isDigit).take(6)}
            Action(if(isBusy)"同步处理中…" else "发起配对",!isBusy&&input.length==6&&host.isNotBlank()){sync.pair(host,input);input=""}
            logs.firstOrNull()?.let{Caption(it)}
        }
        peers.forEach{p->Glass{
            Label(p.deviceName+if(p.deviceId in online)" · 实时在线" else " · 已配对")
            Caption("${p.lastHost}:${p.lastPort} · "+if(p.lastSyncAt==0L)"尚未主动同步" else java.text.DateFormat.getDateTimeInstance().format(java.util.Date(p.lastSyncAt)))
            Toggle("实时自动增量同步",p.autoSyncEnabled){sync.change(p.copy(autoSyncEnabled=it))}
            Toggle("同步偏好、扩展及设置",p.syncIncludePrefs){sync.change(p.copy(syncIncludePrefs=it))}
            Toggle("同步密钥及自定义请求头",p.syncIncludeKeys){
                if(it)confirm="双方开启后，配对设备将获得密钥。确认信任这台设备？" to {sync.change(p.copy(syncIncludeKeys=true))}
                else sync.change(p.copy(syncIncludeKeys=false))
            }
            Action(if(isBusy)"同步中…" else "智能双向合并",!isBusy){sync.perform(p,"MERGE")}
            Item("推送到对方"){if(!isBusy)confirm="覆盖对方资料库，请先备份。" to {sync.perform(p,"PUSH")}}
            Item("从对方拉取"){if(!isBusy)confirm="覆盖本机资料库，请先备份。" to {sync.perform(p,"PULL")}}
            Item("解除配对"){if(!isBusy)confirm="清除此设备的配对密钥？" to {sync.forget(p)}}
        }}
        Glass{
            Label("最近同步日志与冲突报告")
            if(logs.isEmpty())Caption("暂无同步记录")
            logs.forEach{Caption(it)}
        }
    }
}
