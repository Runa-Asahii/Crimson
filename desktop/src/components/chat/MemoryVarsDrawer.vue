<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {useLibrary} from '../../stores/library'
import {useGeneration} from '../../stores/generation'
import {call,toast,type Row} from '../../api/tauri'
const props=defineProps<{chat:Row}>(),l=useLibrary(),gen=useGeneration()
const id=computed(()=>props.chat.id)
const summary=ref(props.chat.summaryText||''),docs=ref((props.chat.vectorExtraDocs||[]).join('\n')),memory=ref(''),varsErr=ref('')
const dirtySummary=ref(false),dirtyDocs=ref(false),dirtyVars=ref(false)
const ragQuery=ref(''),ragHits=ref<string[]>([])
const isHiddenKey=(k:string)=>k.startsWith('__br_')
const serializeVars=()=>JSON.stringify(Object.fromEntries(l.rows('variables').filter(x=>x.chatId===id.value&&!isHiddenKey(String(x.key||''))).map(x=>[x.key,x.value])),null,2)
const vars=ref(serializeVars())
watch(()=>props.chat.summaryText,v=>{if(!dirtySummary.value&&typeof v==='string')summary.value=v})
watch(()=>props.chat.vectorExtraDocs,v=>{if(!dirtyDocs.value&&Array.isArray(v))docs.value=v.join('\n')})
watch(()=>l.rows('variables').filter(x=>x.chatId===id.value&&!isHiddenKey(String(x.key||''))).map(x=>x.key+'='+x.value).join('|'),()=>{if(!dirtyVars.value)vars.value=serializeVars()})
async function save(){
 let obj:Row
 try{obj=JSON.parse(vars.value);if(!obj||typeof obj!=='object'||Array.isArray(obj))throw Error('需为 JSON 对象');varsErr.value=''}catch(e){varsErr.value='变量 JSON 格式有误：'+String(e);return}
 const hidden=Object.fromEntries(l.rows('variables').filter(x=>x.chatId===id.value&&isHiddenKey(String(x.key||''))).map(x=>[x.key,x.value]))
 await l.exec('chat.vars',{id:id.value,vars:{...hidden,...obj},replace:true})
 await l.save('chats',{...l.get('chats',id.value),summaryText:summary.value,vectorExtraDocs:docs.value.split('\n').filter(Boolean)})
 dirtySummary.value=false;dirtyDocs.value=false;dirtyVars.value=false
 toast('记忆与变量已保存')
}
async function testRag(){
 if(!ragQuery.value.trim()){ragHits.value=[];return}
 ragHits.value=await call<string[]>('chat.rag',{id:id.value,query:ragQuery.value})
}
async function toggleVector(){
 await l.patch({vectorConfig:{...l.p.vectorConfig,enabled:!l.p.vectorConfig?.enabled}})
}
async function updateMem(x:Row,text:string){if(text.trim()&&text!==x.text)await l.save('memories',{...x,text:text.trim()})}
async function addMemory(){if(!memory.value.trim())return;await l.save('memories',{text:memory.value.trim(),chatId:id.value});memory.value=''}
</script><template><div class="stack"><label>剧情总结<textarea v-model="summary" rows="6" @input="dirtySummary=true"/></label><div class="row"><button :disabled="!!gen.current" @click="gen.start(id,'summary').then(r=>{if(typeof r==='string'){summary=r;dirtySummary=false}}).catch(()=>{})">立即总结</button></div>
<label class="check"><input type="checkbox" :checked="l.p.vectorConfig?.enabled" @change="toggleVector">启用向量语义检索（RAG）</label>
<label>向量文档（每行一项）<textarea v-model="docs" @input="dirtyDocs=true"/></label>
<div class="row"><input v-model="ragQuery" placeholder="输入关键词测试 RAG 语义召回" @keydown.enter="e=>{if(!e.isComposing&&e.keyCode!==229)testRag()}"><button @click="testRag">测试召回</button></div>
<div v-if="ragHits.length" class="glass stack"><small>命中 {{ragHits.length}} 条：</small><p v-for="(h,i) in ragHits" :key="i">{{i+1}}. {{h}}</p></div>
<label>对话变量 JSON<textarea v-model="vars" rows="6" @input="dirtyVars=true"/></label><small v-if="varsErr" style="color:var(--primary)">{{varsErr}}</small>
<button class="primary" @click="save">保存记忆与变量</button>
<h3>常驻记忆条目</h3>
<div v-for="x in l.rows('memories').filter(x=>x.chatId===id)" :key="x.id" class="row"><input class="grow" :value="x.text" @change="e=>updateMem(x,(e.target as HTMLInputElement).value)"><button @click="l.remove('memories',x)">移除</button></div>
<div class="row"><input v-model="memory" placeholder="新增常驻记忆（始终注入上下文）" @keydown.enter="e=>{if(!e.isComposing&&e.keyCode!==229)addMemory()}"><button :disabled="!memory.trim()" @click="addMemory">添加</button></div></div></template>
