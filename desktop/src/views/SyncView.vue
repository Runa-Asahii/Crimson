<script setup lang="ts">
import {computed,ref,watch,onMounted,onUnmounted} from 'vue'
import {useLibrary} from '../stores/library'
import {date,confirmAction,type Row} from '../api/tauri'
import Glass from '../components/common/GlassCard.vue'
import {useSync} from '../stores/sync'
import QRCode from 'qrcode'
const l=useLibrary(),s=useSync(),status=computed(()=>s.status)
const ip=ref(''),code=ref(''),port=ref(l.p.syncPort||47292),name=ref(l.p.syncDeviceName||'Crimson Windows'),qr=ref(''),address=ref(''),nowMs=ref(Date.now())
watch(()=>[l.p.syncPort,l.p.syncDeviceName],([pt,nm])=>{if(pt)port.value=pt;if(nm)name.value=nm})
const local=computed(()=>status.value.addresses?.map((a:string)=>a+':'+(status.value.hello?.httpPort||port.value))||[])
const pinRemain=computed(()=>{const exp=Number(status.value.expires||0);if(!status.value.pin||!exp)return '';const sec=Math.max(0,Math.ceil((exp-nowMs.value)/1000));return sec>0?`${Math.floor(sec/60)}:${String(sec%60).padStart(2,'0')}`:'已过期'})
watch(()=>[status.value.pin,address.value,local.value[0]],async()=>{const host=address.value||local.value[0];qr.value=status.value.pin&&host?await QRCode.toDataURL('barroute://pair?address='+host+'&pin='+status.value.pin,{width:176}):''},{immediate:true})
let clock:number|undefined
onMounted(()=>{s.run('page',{open:true});clock=window.setInterval(()=>{nowMs.value=Date.now()},1000)})
onUnmounted(()=>{if(clock)clearInterval(clock);s.run('page',{open:false})})
const configure=(enabled:boolean)=>s.run('configure',{enabled,name:name.value,port:port.value})
async function options(p:Row,key:string){
 if(key==='keys'&&!p.syncIncludeKeys&&!await confirmAction('双方同意后可传输 API Key 及自定义请求头。确认信任此设备？'))return
 await s.run('options',{deviceId:p.deviceId,auto:p.autoSyncEnabled,prefs:p.syncIncludePrefs,keys:p.syncIncludeKeys,[key]:!({auto:p.autoSyncEnabled,prefs:p.syncIncludePrefs,keys:p.syncIncludeKeys} as Row)[key]})
}
async function perform(deviceId:string,mode:string){
 if(mode==='MERGE'||await confirmAction(mode==='PUSH'?'用本机资料覆盖对方，已备份对方资料吗？':'用对方资料覆盖本机，已备份本机资料吗？'))await s.run('sync',{deviceId,mode})
}
</script><template><div class="page stack"><header><div><div class="eyebrow">Private Network / Sync v1</div><h1>双端同 Wi-Fi 同步</h1></div><span class="pill">{{s.busy?'同步操作中…':l.p.syncServerEnabled?'服务已启用':'服务关闭'}}</span></header>
<div class="two"><Glass><h3>本机设备</h3><label class="check"><input type="checkbox" :checked="l.p.syncServerEnabled" @change="configure(!l.p.syncServerEnabled)">允许同 Wi-Fi 设备发现与同步</label>
<div class="row"><input v-model="name" placeholder="设备名"><input type="number" min="1024" max="65535" v-model.number="port" style="width:106px"><button @click="configure(l.p.syncServerEnabled)">保存</button></div>
<small>首次开启时请在 Windows Defender 防火墙中仅允许私有网络访问 UDP 47291 和 TCP {{port}}。打开本页期间会发送发现广播。</small>
<select v-if="local.length" v-model="address"><option value="">{{local[0]}}</option><option v-for="a in local.slice(1)">{{a}}</option></select><p v-else>暂无私有网卡地址</p>
<button @click="s.run('pin')" :disabled="!l.p.syncServerEnabled">展示配对码</button><div class="row" v-if="status.pin"><img v-if="qr" :src="qr" style="border-radius:10px;border:1px solid var(--line)"><div><h1>{{status.pin}}</h1><small>一次有效 · {{pinRemain==='已过期'?'已过期，请重新生成':pinRemain?'剩余 '+pinRemain:'5 分钟过期'}}</small></div></div></Glass>
<Glass><h3>发现附近设备</h3><button v-for="x in status.found" :key="x.deviceId" @click="ip=x.host+':'+x.httpPort">{{x.deviceName}} · {{x.host}}:{{x.httpPort}}</button><small v-if="!status.found?.length">等待广播。无法发现时可手动填写地址。</small>
<label>对方局域网地址<input v-model="ip" placeholder="192.168.1.2:47292"></label><label>对方配对码<input maxlength="6" inputmode="numeric" v-model="code" placeholder="6 位数字"></label><button class="primary" :disabled="s.busy||code.length!==6||!ip.trim()" @click="s.run('pair',{address:ip.trim(),pin:code}).then(()=>code='').catch(()=>{})">安全配对</button></Glass></div>
<h2>已配对设备</h2><Glass v-for="p in status.peers" :key="p.deviceId"><header><h3>{{p.deviceName}} · {{p.platform}}</h3><span class="pill">{{status.online?.includes(p.deviceId)?'● 实时在线':'已配对'}}</span></header><small>{{p.lastHost}}:{{p.lastPort}} · {{p.lastSyncAt?date(p.lastSyncAt):'尚未主动同步'}}</small>
<div class="row wrap"><button v-for="[k,label,field] in [['auto','实时自动增量同步','autoSyncEnabled'],['prefs','同步偏好与扩展','syncIncludePrefs'],['keys','同步密钥与请求头','syncIncludeKeys']]" :class="{active:p[field]}" @click="options(p,k)">{{p[field]?'✓ ':''}}{{label}}</button></div>
<footer><button @click="confirmAction('解除配对并删除本机密钥？').then(ok=>{if(ok)s.run('forget',p).catch(()=>{})})">解除配对</button><div class="grow"/><button v-for="[mode,title] in [['MERGE','智能双向合并'],['PUSH','推送到对方'],['PULL','从对方拉取']]" :class="{primary:mode==='MERGE'}" :disabled="s.busy" @click="perform(p.deviceId,mode)">{{title}}</button></footer></Glass>
<Glass><h3>最近同步日志与冲突报告</h3><p v-for="(x,i) in status.logs" :key="i">{{x}}</p><small v-if="!status.logs?.length">暂无同步记录</small></Glass></div></template>
