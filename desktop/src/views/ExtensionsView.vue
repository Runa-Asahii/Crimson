<script setup lang="ts">
import {computed,nextTick,onMounted,ref,watch} from 'vue'
import {useLibrary} from '../stores/library'
import {call,toast,clone,confirmAction,type Row} from '../api/tauri'
import Glass from '../components/common/GlassCard.vue'
import Fields from '../components/studio/Fields.vue'
import {useHost} from '../stores/extensionHost'
import {useGeneration} from '../stores/generation'
const l=useLibrary(),h=useHost(),gen=useGeneration()
const url=ref(''),branch=ref(''),secret=ref<string>(),busy=ref(false),savingKey=ref(''),p=ref<Row>(clone(l.p)),injections=ref<Row[]>([])
const dirtyKeys=new Set<string>()
let syncing=false
const groups=[['summarizeConfig','剧情总结'],['vectorConfig','向量存储'],['translateConfig','聊天翻译'],['captionConfig','图片描述'],['ttsConfig','语音朗读'],['expressionsEnabled','角色表情'],['autoOptionsEnabled','行动选项'],['enablePublicFlux','图像生成']]
watch(()=>l.p,v=>{
 syncing=true
 for(const [k] of groups)if(!dirtyKeys.has(k))p.value[k]=clone(v[k])
 void nextTick(()=>{syncing=false})
},{deep:true})
watch(p,v=>{
 if(syncing)return
 for(const [k] of groups){
  if(JSON.stringify(v[k])!==JSON.stringify(l.p[k]))dirtyKeys.add(k)
  else dirtyKeys.delete(k)
 }
},{deep:true})
const installed=computed<Row[]>(()=>l.p.installedExtensions||[])
async function refreshInjections(){injections.value=await call<Row[]>('ext.injections')}
onMounted(()=>{refreshInjections().catch(()=>{})})
async function install(row?:Row){
 if(!await confirmAction('扩展包含可执行脚本，启用后可读取对话。仅安装可信来源。'))return
 busy.value=true
 try{
  await l.exec('ext.git',{id:row?.id,url:row?.sourceUrl||url.value.trim(),branch:row?.branch||branch.value.trim()})
  url.value='';branch.value='';toast('安装完成')
 }finally{busy.value=false}
}
async function saveGroup(key:string){
 if(savingKey.value)return
 savingKey.value=key
 try{
  const keyArg=key==='ttsConfig'?secret.value:undefined
  await l.patch({[key]:p.value[key]},keyArg)
  if(key==='ttsConfig')secret.value=undefined
  dirtyKeys.delete(key)
  toast('已保存')
 }finally{savingKey.value=''}
}
</script><template><div class="page compact stack"><header><h1>酒馆扩展中心</h1><router-link to="/studio" class="link">工坊</router-link></header>
<Glass><h3>安装扩展 (Git URL / ZIP)</h3>
<div class="row"><input v-model="url" placeholder="GitHub / GitLab / Gitee / GitCode 仓库或 .zip 链接"><input v-model="branch" placeholder="分支（可选，默认 main）" style="width:180px"><button class="primary" :disabled="busy||!url.trim()" @click="install()">{{busy?'安装中…':'安装'}}</button><button @click="l.ingest(undefined,undefined,'extension')">本地 ZIP</button></div>
<div class="row wrap"><small>快速填入常用扩展：</small><button class="link" @click="url='https://github.com/n0vi028/JS-Slash-Runner'">JS-Slash-Runner (GitHub)</button><button class="link" @click="url='https://gitlab.com/novi028/JS-Slash-Runner'">JS-Slash-Runner (GitLab)</button></div>
<div class="row wrap"><label class="check"><input type="checkbox" :checked="l.p.checkExtensionUpdates" @change="l.patch({checkExtensionUpdates:!l.p.checkExtensionUpdates})">检查扩展更新提示</label><label class="check"><input type="checkbox" :checked="l.p.allowFrontendExternalCdn" @change="l.patch({allowFrontendExternalCdn:!l.p.allowFrontendExternalCdn})">允许卡片重前端加载外部 HTTPS CDN</label></div>
<small>新安装的扩展会自动启用。可随时停用、打开设置面板或彻底卸载。</small></Glass>
<Glass v-for="x in installed" :key="x.id"><header><h3>{{x.displayName}} · {{x.version||'local'}}</h3><small>{{x.author||x.id}} {{x.branch?'· '+x.branch:''}}</small></header><footer><button :class="{active:x.enabled}" @click="l.save('installedExtensions',{...x,enabled:!x.enabled}).catch(()=>{})">{{x.enabled?'已启用（点击停用）':'已停用（点击启用）'}}</button><button @click="h.panel=x.id">打开扩展设置面板</button><button v-if="x.sourceUrl" :disabled="busy" @click="install(x)">更新</button><button @click="confirmAction('将移除本机扩展文件，继续吗？').then(ok=>{if(ok)l.exec('ext.remove',{id:x.id}).catch(()=>{})})">卸载</button></footer></Glass>
<details><summary>扩展运行日志 ({{h.logs.length}}) · 活跃提示词注入 ({{injections.length}})</summary>
<div class="stack">
<div class="row wrap"><button @click="refreshInjections().catch(()=>{})">刷新注入清单</button><button @click="call('ext.clear').then(refreshInjections).catch(()=>{})">清空活跃注入</button><button @click="h.logs=[]">清空日志</button></div>
<div v-if="injections.length" class="glass stack"><small>活跃 Prompt 注入：</small><p v-for="inj in injections" :key="inj.key">[{{inj.role}} @ pos {{inj.position}} / depth {{inj.depth}}] {{inj.key}}: {{String(inj.value||'').slice(0,120)}}</p></div>
<p v-for="(x,i) in h.logs" :key="i">{{x}}</p><small v-if="!h.logs.length">暂无运行日志</small>
</div></details>
<h2>内置扩展</h2><details v-for="[key,title] in groups" :key="key"><summary>{{title}}</summary><div class="stack"><Fields v-if="typeof p[key]==='object'&&p[key]" :row="p[key]"/><Fields v-else :row="p" :only="[key]"/>
<div v-if="key==='ttsConfig'" class="stack"><div class="row"><input type="password" :value="secret" @input="e=>secret=(e.target as HTMLInputElement).value||undefined" :placeholder="p.ttsConfig?.encryptedApiKey?'在线语音 API Key（已加密保存，留空沿用）':'在线语音 API Key（可选）'"><button @click="secret=''">清除密钥</button><button @click="gen.speak('你好，欢迎回到 Crimson。')">测试朗读</button><button @click="gen.speak()">停止</button></div><small v-if="secret===''" style="color:var(--primary)">保存后将清除已存密钥</small></div>
<router-link v-if="key==='enablePublicFlux'" class="link" to="/imageProfiles">生图接口与形象工坊 →</router-link>
<button class="primary" :disabled="!!savingKey" @click="saveGroup(key).catch(()=>{})">{{savingKey===key?'保存中…':'保存'+title}}</button></div></details>
</div></template>
