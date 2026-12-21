<script setup lang="ts">
import {computed,ref} from 'vue'
import {useRouter} from 'vue-router'
import {useLibrary,titles} from '../../stores/library'
import {BUILTIN_DIRECTIVES,type BuiltinDirective} from '../../data/builtinDirectives'
import {clone,download,toast,type Row} from '../../api/tauri'
import Modal from '../common/Modal.vue'
import Editor from './Editor.vue'
import ImageForgeModal from './ImageForgeModal.vue'
const props=defineProps<{kind:string}>()
const router=useRouter(),l=useLibrary(),editing=ref<Row>(),forge=ref(false),q=ref('')
const st=computed(()=>['books','scripts','presets'].includes(props.kind))
const filtered=computed(()=>{
 const needle=q.value.trim().toLowerCase()
 return l.rows(props.kind).filter(v=>!needle||[v.name,v.label,v.scriptName,v.modelId,v.description,v.findRegex].some(x=>String(x||'').toLowerCase().includes(needle)))
})
function edit(x?:Row){if(['books','presets'].includes(props.kind))router.push('/'+props.kind+'/edit/'+(x?.id||'new'));else editing.value=x||l.fresh(props.kind)}
async function duplicate(x:Row){
 const copy=clone(x)
 copy.id=''
 if('isDefault' in copy)copy.isDefault=false
 if(copy.name)copy.name+=' (副本)'
 else if(copy.scriptName)copy.scriptName+=' (副本)'
 await l.save(props.kind,copy)
 toast('已创建副本')
}
async function addReplyDirective(d:BuiltinDirective){
 if(l.rows('replies').some(x=>x.label===d.label))return toast(`已存在「${d.label}」快捷指令`)
 await l.save('replies',{...l.fresh('replies'),label:d.label,promptText:d.content,order:l.rows('replies').length,autoSend:false})
 toast(`已添加「${d.label}」`)
}
const templates=[['OpenAI','https://api.openai.com/v1','OPENAI_COMPAT'],['DeepSeek','https://api.deepseek.com/v1','OPENAI_COMPAT','deepseek-chat'],['Claude','https://api.anthropic.com','CLAUDE'],['Gemini','https://generativelanguage.googleapis.com','GEMINI'],['Ollama','http://127.0.0.1:11434','OLLAMA'],['KoboldCpp','http://127.0.0.1:5001','KOBOLD_CPP'],['llama.cpp','http://127.0.0.1:8080/v1','OPENAI_COMPAT'],['LM Studio','http://127.0.0.1:1234/v1','OPENAI_COMPAT'],['Text Generation WebUI','http://127.0.0.1:5000','TEXT_GEN_WEBUI'],['OpenRouter','https://openrouter.ai/api/v1','OPENAI_COMPAT']]
</script>
<template><div class="page stack"><router-link class="link" to="/studio">← 工坊</router-link><header><h1>{{titles[kind]}}</h1><footer><button v-if="st" @click="l.ingest(undefined,undefined,kind)">导入 JSON</button><router-link v-if="['profiles','imageProfiles'].includes(kind)" :to="'/scan?kind='+kind" class="btn">局域网扫描</router-link><button v-if="kind==='imageProfiles'" @click="forge=true">形象工坊</button><button class="primary" @click="edit()">＋ 新建</button></footer></header>
<details v-if="kind==='profiles'" open><summary>从连接模板开始</summary><div class="row wrap"><button v-for="[name,baseUrl,providerType,modelId] in templates" @click="edit({...l.fresh(kind),name,baseUrl,providerType,modelId:modelId||'',completionMode:providerType==='KOBOLD_CPP'?'TEXT_INSTRUCT':'CHAT'})">{{name}}</button></div></details>
<details v-if="kind==='replies'" open><summary>常用约束指令模板（默认填入输入框）</summary><div class="row wrap"><button v-for="d in BUILTIN_DIRECTIVES" :key="d.id" @click="addReplyDirective(d)">{{l.rows('replies').some(x=>x.label===d.label)?'✓ '+d.label:'＋ '+d.label}}</button></div></details>
<input v-model="q" placeholder="按名称、模型或规则筛选">
<div class="glass row" v-for="x in filtered" :key="x.id"><div class="grow"><h3>{{x.name||x.scriptName||x.label}} <span class="pill" v-if="x.isDefault">默认</span><span class="pill" v-if="kind==='books'&&x.isGlobal">全局生效</span><span class="pill" v-if="kind==='scripts'&&x.disabled">已停用</span></h3><small class="ellipsis">{{x.modelId||x.type||x.promptText||x.description||x.findRegex||x.providerType||''}} {{x.blocks?x.blocks.length+' 块积木':x.entries?x.entries.length+' 个条目':''}}</small></div>
<button v-if="kind==='books'" :class="{active:x.isGlobal}" @click="l.save(kind,{...x,isGlobal:!x.isGlobal})">{{x.isGlobal?'取消全局':'设为全局'}}</button>
<button v-if="kind==='scripts'" :class="{active:!x.disabled}" @click="l.save(kind,{...x,disabled:!x.disabled})">{{x.disabled?'启用':'停用'}}</button>
<button v-if="'isDefault' in x&&!x.isDefault" @click="l.save(kind,{...x,isDefault:true})">设为默认</button>
<button v-if="st" @click="duplicate(x)">复制</button>
<button v-if="st" @click="download(kind,x)">导出</button>
<button @click="edit(x)">编辑</button><button @click="l.remove(kind,x)">删除</button></div>
<div class="empty" v-if="!filtered.length">暂无匹配的{{titles[kind]}}，点击「新建」添加。</div>
<Modal v-if="editing" :title="titles[kind]" wide @close="editing=undefined"><Editor :kind="kind" :initial="editing" @done="editing=undefined"/></Modal>
<ImageForgeModal v-if="forge" @close="forge=false" @pick="forge=false"/></div></template>
