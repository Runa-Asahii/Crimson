<script setup lang="ts">
import {ref,computed,watch,onUnmounted} from 'vue'
import Fields from './Fields.vue'
import ConnectionEditorModal from './ConnectionEditorModal.vue'
import {useLibrary,titles} from '../../stores/library'
import {BUILTIN_DIRECTIVES,type BuiltinDirective} from '../../data/builtinDirectives'
import {call,toast,clone,confirmAction,type Row} from '../../api/tauri'
const props=defineProps<{kind:string;initial:Row}>()
const emit=defineEmits(['done'])
const l=useLibrary(),row=ref<Row>(clone(props.initial)),secret=ref<string>(),sample=ref(''),depth=ref(props.kind==='books'?1:0),preview=ref(''),previewErr=ref(''),drag=ref(-1),saving=ref(false)
const array=computed(()=>props.kind==='books'?'entries':'blocks')
const items=computed<Row[]>(()=>row.value[array.value]||[])
const snapshots=computed(()=>row.value.id?l.rows('snapshots').filter(x=>x.targetId===row.value.id):[])
let timer:number|undefined,seq=0
onUnmounted(()=>clearTimeout(timer))
watch([row,sample,depth],()=>{
 if(!['scripts','books'].includes(props.kind))return
 clearTimeout(timer)
 const mySeq=++seq
 if(!sample.value.trim()){preview.value='';previewErr.value='';return}
 timer=window.setTimeout(async()=>{
  try{
   const res=await call<any>(props.kind==='books'?'lib.lore':'lib.regex',{row:row.value,text:sample.value,depth:depth.value,turn:Math.max(1,depth.value)},true)
   if(mySeq!==seq)return
   previewErr.value=''
   preview.value=typeof res==='string'?res:res.map((v:Row)=>(v.comment||'条目#'+v.uid)+' · '+v.content).join('\n')||'未触发任何条目'
  }catch(err){
   if(mySeq!==seq)return
   preview.value=''
   previewErr.value=String(err)
  }
 },240)
},{deep:true})
function add(){const entry=props.kind==='books'?{...clone(l.defs.LoreEntry),uid:Math.max(0,...items.value.map(x=>x.uid))+1}:{...clone(l.defs.PromptBlock),identifier:crypto.randomUUID()};items.value.push(entry)}
function addDirective(d:BuiltinDirective){
 if(items.value.some(x=>x.identifier===d.id||x.name===d.label))return toast(`已存在「${d.label}」积木`)
 items.value.push({...clone(l.defs.PromptBlock),identifier:d.id,name:d.label,role:'SYSTEM',content:d.content,enabled:true,marker:'NONE',injectionPosition:'IN_CHAT_DEPTH',injectionDepth:0})
 toast(`已插入「${d.label}」（记得点击保存）`)
}
function move(i:number,n:number){if(i>=0&&n>=0&&i<items.value.length&&n<items.value.length&&i!==n)items.value.splice(n,0,...items.value.splice(i,1));drag.value=-1}
async function submit(){
 if(saving.value)return
 if(!String(row.value.name||row.value.scriptName||row.value.label||'').trim())return toast('请先填写名称')
 for(const k of ['extraBodyJson','rawExtensionsJson'])if(row.value[k])try{JSON.parse(row.value[k])}catch{return toast('JSON 格式有误')}
 saving.value=true
 try{const id=await l.save(props.kind,row.value,secret.value);toast('已保存');emit('done',id)}finally{saving.value=false}
}
async function rollback(id:string){if(await confirmAction('恢复此版本并保存当前快照？')){await l.exec('lib.rollback',{id});row.value=clone(l.get(props.kind,row.value.id));toast('已回滚')}}
</script><template><div class="stack">
<label v-if="['profiles','imageProfiles'].includes(kind)">API Key（留空保持原值）<div class="row"><input autocomplete="off" type="password" :value="secret" @input="e=>secret=(e.target as HTMLInputElement).value||undefined" :placeholder="row.encryptedApiKey?'已加密保存':'可选'"><button @click="secret=''">清除密钥</button></div><small v-if="secret===''" style="color:var(--primary)">保存后将清除已存密钥</small></label>
<Fields :row="row" :omit="['rawExtensionsJson']"/>
<ConnectionEditorModal v-if="kind==='profiles'" :row="row" :secret="secret"/>
<details v-if="row.generationSettings" :open="l.p.expert"><summary>生成配置与采样参数</summary><Fields :row="row.generationSettings"/></details>
<template v-if="row[array]"><header><h3>{{kind==='books'?'世界书条目':'提示词积木'}} · {{items.length}}</h3><button @click="add">＋ 新建</button></header>
<div v-if="kind==='presets'" class="row wrap"><small>常用约束模板（点击插入 @0）：</small><button v-for="d in BUILTIN_DIRECTIVES" :key="d.id" @click="addDirective(d)">{{items.some(x=>x.identifier===d.id||x.name===d.label)?'✓ '+d.label:'＋ '+d.label}}</button></div>
<details v-for="(entry,i) in items" :key="entry.uid??entry.identifier" @dragover.prevent @drop.prevent="move(drag,i)" @dragend="drag=-1"><summary draggable="true" @dragstart="drag=i"><span class="link">⠿　{{i+1}}</span> {{entry.name||entry.comment||'未命名'}} · {{entry.enabled?'启用':'停用'}}</summary><div class="stack"><Fields :row="entry"/><footer><button @click="move(i,i-1)">上移</button><button @click="move(i,i+1)">下移</button><button @click="items.splice(i,1)">移除</button></footer></div></details></template>
<section v-if="kind==='books'||kind==='scripts'" class="glass stack"><h3>实时测试</h3><textarea v-model="sample" rows="3" :placeholder="kind==='books'?'输入测试文本（每行代表一条历史消息）':'输入测试文本'"/><label>{{kind==='books'?'当前轮次':'消息深度'}}<input type="number" v-model.number="depth"></label><small v-if="previewErr" style="color:var(--primary)">{{previewErr}}</small><p v-else>{{preview}}</p></section>
<details v-if="row.rawExtensionsJson"><summary>原始扩展 JSON</summary><textarea v-model="row.rawExtensionsJson" rows="6"/></details>
<details v-if="snapshots.length"><summary>历史快照 ({{snapshots.length}})</summary><div class="stack"><button v-for="x in snapshots" :key="x.id" @click="rollback(x.id)">{{new Date(x.createdAt).toLocaleString()}} · {{x.summary}} · 回滚</button></div></details>
<footer style="position:sticky;bottom:0;background:var(--surface);padding:10px"><button class="primary" :disabled="saving" @click="submit">{{saving?'保存中…':'保存'+titles[kind]}}</button></footer></div></template>
