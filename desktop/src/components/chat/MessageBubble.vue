<script setup lang="ts">
import {ref,watch,computed} from 'vue'
import {Pencil,Languages,RotateCcw,Ellipsis,ChevronLeft,ChevronRight,Copy} from 'lucide-vue-next'
import {useLibrary} from '../../stores/library'
import {useGeneration} from '../../stores/generation'
import {call,confirmAction,clone,toast,type Row} from '../../api/tauri'
import PortraitCover from '../common/PortraitCover.vue'
import LocalImage from '../common/LocalImage.vue'
import RichTextView from './RichTextView.vue'
import HeavyFrontendFrame from './HeavyFrontendFrame.vue'
import Modal from '../common/Modal.vue'
const props=defineProps<{node:Row;card:Row;chat:Row;depth:number;siblings?:Row[]}>()
const emit=defineEmits(['send','action','lens'])
const l=useLibrary(),gen=useGeneration(),view=ref<Row>({}),editing=ref<Row>(),more=ref(false)
const siblings=computed(()=>props.siblings??l.rows('nodes').filter(n=>n.chatId===props.chat.id&&n.parentId===props.node.parentId&&n.role===props.node.role&&!n.deletedAt).sort((a,b)=>a.siblingOrder-b.siblingOrder))
const idx=computed(()=>siblings.value.findIndex(x=>x.id===props.node.id))
const tr=computed(()=>props.chat.translations?.[props.node.id])
const scriptsSig=computed(()=>l.d.scripts.map((r:Row)=>r.id+r.findRegex+r.replaceString+r.disabled+(r.minDepth??'')+(r.maxDepth??'')).join())
const depthSensitive=computed(()=>l.d.scripts.some((r:Row)=>!r.disabled&&((r.minDepth!=null&&r.minDepth>0)||r.maxDepth!=null)))
function swipe(step:number){const n=siblings.value[(idx.value+siblings.value.length+step)%siblings.value.length];l.exec('chat.branch',{id:props.chat.id,node:n.id,latest:true})}
async function remove(after:boolean){if(await confirmAction(after?'删除这条消息之后的所有分支？':'删除这条消息？'))await l.exec('chat.remove',{id:props.chat.id,node:props.node.id,after})}
async function copyText(){try{await navigator.clipboard.writeText(props.node.content||'');toast('已复制消息内容')}catch{toast('复制失败')}}
watch(()=>[props.node.content,depthSensitive.value?props.depth:-1,scriptsSig.value],async (_,__,onCleanup)=>{let stale=false;onCleanup(()=>{stale=true});try{const next=await call('chat.render',{id:props.chat.id,text:props.node.content,role:props.node.role,depth:props.depth});if(!stale)view.value=next}catch{}},{immediate:true})
</script>
<template><article class="bubble stack" :class="{human:node.role==='USER',hiddenMsg:node.isHidden}">
<header><PortraitCover v-if="node.role!=='SYSTEM'" :row="node.role==='USER'?l.active('personas',chat.activePersonaId):card" mini/><div class="grow"><b>{{node.speakerName}}</b><small v-if="l.p.expert">{{node.tokenCount}} tokens · {{node.generationTimeMs||0}} ms · {{node.modelName}}</small></div><span v-if="node.isHidden" class="pill">不发往模型</span>
<div class="tools"><button title="复制" @click="copyText"><Copy/></button><button title="编辑" @click="editing=clone(node)"><Pencil/></button><button title="翻译" :disabled="!!gen.current" @click="gen.start(chat.id,'translate',{node:node.id,text:node.content})"><Languages/></button><button title="重新生成" :disabled="node.role!=='ASSISTANT'||!!gen.current" @click="gen.start(chat.id,'retry',{node:node.id})"><RotateCcw/></button><button title="更多" @click="more=!more"><Ellipsis/></button></div></header>
<footer v-if="more"><button v-if="!depth&&node.role==='ASSISTANT'" :disabled="!!gen.current" @click="emit('action','continue','');more=false">续写此条</button><button @click="gen.speak(node.content)">朗读</button><button @click="gen.speak()">停止</button><button @click="l.save('nodes',{...node,isHidden:!node.isHidden})">{{node.isHidden?'恢复上下文':'隐藏上下文'}}</button><button @click="$emit('lens',node)">透视镜</button><button @click="l.exec('chat.branch',{id:chat.id,node:node.id})">从此处分支</button><button @click="remove(false)">删除</button><button @click="remove(true)">删除后续</button></footer>
<details v-if="node.reasoningContent"><summary>思考过程 · {{node.reasoningDurationMs||0}} ms</summary><p>{{node.reasoningContent}}</p></details>
<LocalImage v-for="path in node.imagePaths" :path="path" style="max-height:380px;object-fit:contain"/>
<template v-if="!tr||l.p.translateConfig?.showBilingual"><template v-for="(part,i) in view.parts" :key="i"><HeavyFrontendFrame v-if="part.html" :part="part" :id="chat.id" :card="card" @action="(k,t)=>emit('action',k,t)"/><RichTextView v-else :text="part.text"/></template></template>
<blockquote v-if="tr">{{tr}}</blockquote>
<button v-for="prompt in view.draws" @click="emit('action','draw',prompt)">绘制 · {{prompt}}</button>
<div class="row" v-if="siblings.length>1"><button class="icon" @click="swipe(-1)"><ChevronLeft/></button>{{idx+1}} / {{siblings.length}}<button class="icon" @click="swipe(1)"><ChevronRight/></button></div>
<template v-if="!depth"><button v-for="(x,i) in view.options" :key="i" class="choice" :disabled="!!gen.current" @click="$emit('send',x)">{{Number(i)+1}}　{{x}}</button></template>
<Modal v-if="editing" title="编辑消息" @close="editing=undefined"><textarea v-model="editing.content" rows="10"/><button class="primary" @click="l.save('nodes',editing);editing=undefined">保存</button></Modal>
</article></template>
<style scoped>.bubble{gap:9px;padding:17px 21px;background:color-mix(in srgb,var(--surface) var(--opacity),transparent);border:1px solid var(--edge);border-radius:var(--radius);font-size:var(--size);line-height:var(--leading);overflow-wrap:anywhere}.bubble.human{margin-left:10%;background:color-mix(in srgb,var(--tint) var(--opacity),transparent)}.hiddenMsg{opacity:.7}.tools{display:flex;gap:5px}.tools button{border-radius:50%;padding:6px;min-height:32px}.tools svg{width:15px;height:15px}.choice{justify-content:start;text-align:left;color:var(--primary);background:var(--tint)}blockquote{border-left:2px solid var(--accent);margin:0;padding-left:14px;white-space:pre-wrap}</style>
