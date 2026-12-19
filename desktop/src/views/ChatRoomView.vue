<script setup lang="ts">
import {computed,ref,watch,onMounted,onUnmounted} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {useLibrary} from '../stores/library'
import {useHost} from '../stores/extensionHost'
import {useGeneration} from '../stores/generation'
import {call,toast,parse,type Row} from '../api/tauri'
import {ChevronLeft,PanelRightOpen,X,Puzzle} from 'lucide-vue-next'
import Glass from '../components/common/GlassCard.vue'
import BackdropCanvas from '../components/common/BackdropCanvas.vue'
import ImageForgeModal from '../components/studio/ImageForgeModal.vue'
import BranchesDrawer from '../components/chat/BranchesDrawer.vue'
import ControlsDrawer from '../components/chat/ControlsDrawer.vue'
import MemoryVarsDrawer from '../components/chat/MemoryVarsDrawer.vue'
import BeautifyDrawer from '../components/chat/BeautifyDrawer.vue'
import PromptLensModal from '../components/chat/PromptLensModal.vue'
import RoomRightDock from '../components/chat/RoomRightDock.vue'
import RoomBottomBar from '../components/chat/RoomBottomBar.vue'
import MessageBubble from '../components/chat/MessageBubble.vue'
import OpeningCurtain from '../components/chat/OpeningCurtain.vue'
const l=useLibrary(),route=useRoute(),router=useRouter(),id=String(route.params.id||'')
const h=useHost(),g=useGeneration(),c=computed(()=>l.get('chats',id)),card=computed(()=>l.get('cards',c.value.characterId))
const bar=ref<InstanceType<typeof RoomBottomBar>>(),scroll=ref<HTMLElement>(),dock=ref(l.p.rightDockExpanded),drawer=ref(''),lens=ref<Row>({}),forge=ref(false),forgePrompt=ref(''),hints=ref<string[]>([]),curtain=ref(!!route.query.opening&&l.p.openingCurtain)
const modeClass=computed(()=>String(card.value.defaultReadingMode||'IMMERSIVE').toLowerCase())
const visibleLimit=ref(100)
const chain=computed(()=>{const rows=new Map(l.rows('nodes').filter(n=>n.chatId===id).map(n=>[n.id,n]));const out:Row[]=[];let key=c.value.activeLeafNodeId;while(rows.has(key)){const n=rows.get(key)!;rows.delete(key);if(!n.deletedAt)out.unshift(n);key=n.parentId}return out})
const visibleChain=computed(()=>chain.value.length>visibleLimit.value?chain.value.slice(chain.value.length-visibleLimit.value):chain.value)
const hiddenCount=computed(()=>Math.max(0,chain.value.length-visibleChain.value.length))
const siblingsMap=computed(()=>{const m=new Map<string,Row[]>();for(const n of l.rows('nodes')){if(n.chatId!==id||n.deletedAt)continue;const k=`${n.parentId||''}\0${n.role}`;let arr=m.get(k);if(!arr){arr=[];m.set(k,arr)}arr.push(n)}for(const arr of m.values())arr.sort((a,b)=>(a.siblingOrder||0)-(b.siblingOrder||0));return m})
function siblingsOf(n:Row){return siblingsMap.value.get(`${n.parentId||''}\0${n.role}`)||[]}
const chatVars=computed(()=>Object.fromEntries(l.rows('variables').filter(v=>v.chatId===id).map(v=>[v.key,parse(v.value,v.value)])))
watch([chain,chatVars],([nodes,vars])=>{h.ctx={id,user:l.active('personas',c.value.activePersonaId).name,char:card.value.name,chat:nodes.map(x=>({id:x.id,name:x.speakerName,mes:x.content,is_user:x.role==='USER',is_system:x.role==='SYSTEM',message:x.content,role:x.role.toLowerCase()})),vars}},{immediate:true})
onMounted(()=>{h.event('chat_changed',{id});bottom()})
onUnmounted(()=>{h.ctx={user:'我',char:'',chat:[],vars:{}}})
function bottom(){requestAnimationFrame(()=>{if(scroll.value)scroll.value.scrollTop=scroll.value.scrollHeight})}
watch(()=>[chain.value.at(-1)?.id,g.stream.text],bottom)
async function open(name:string,n?:Row){
 if(name==='生图'){forgePrompt.value='';forge.value=true;return}
 if(name==='透视镜')lens.value=n?.inspectionJson?parse(n.inspectionJson):await call('chat.inspect',{id})
 drawer.value=name
}
async function send(text:string,images:string[]=[],mode='send'){
 if(g.current)return
 hints.value=[]
 if(text.trim().startsWith('/')){
  const r=await l.exec('chat.slash',{id,text})
  if(r.draft)bar.value?.set(r.draft)
  for(const a of r.actions||[])if(a.command&&!['hide','unhide'].includes(a.command))h.send('slash',{name:String(a.command).replace(/^\//,''),args:a.value})
  if(r.result&&!(r.send||[]).length)toast(r.result)
  if(!r.trigger)return
  mode='trigger'
 }
 if(['append','system'].includes(mode)){await l.exec('chat.append',{id,text,images,role:mode==='system'?'SYSTEM':'USER'});return}
 if(!l.active('profiles',c.value.activeConnectionId||card.value.defaultConnectionId).id){bar.value?.restore(text,images);toast('请先在工坊添加模型连接');drawer.value='控制';return}
 try{
  const n=await g.start(id,mode,{text,images})
  if(n?.draft)bar.value?.set(n.draft)
  if(Array.isArray(n?.hints))hints.value=n.hints
 }catch{
  if(chain.value.at(-1)?.content!==text)bar.value?.restore(text,images)
 }
}
async function action(kind:string,value:string){
 if(kind==='input')bar.value?.set(value)
 else if(kind==='draw'){forgePrompt.value=value||'';forge.value=true}
 else if(kind==='inspire')await send('',[],'impersonate')
 else if(kind==='hints')await send('',[],'hints')
 else if(kind==='polish'){if(!value.trim()){toast('请先输入要润色的草稿');return}await send(value,[],'polish')}
 else if(kind==='continue')await send('',[],'continue')
 else if(kind==='slash'||kind==='send')await send(value)
}
async function onForgePick(path:string,target='chat'){
 if(target==='avatar'){await l.save('cards',{...card.value,avatarPath:path});toast('已更新角色立绘')}
 else if(target==='bg'){await l.save('cards',{...card.value,chatBackgroundPath:path});toast('已设为角色专属背景')}
 else{await l.exec('chat.append',{id,images:[path],role:'ASSISTANT',text:''});toast('已插入图片到对话')}
 forge.value=false;forgePrompt.value=''
}
</script><template><div class="room" v-if="c.id"><div class="stage grow"><BackdropCanvas :card="card"/>
<header class="top"><button class="icon" @click="router.push('/card/'+card.id)"><ChevronLeft/></button><div class="grow"><h3>{{card.name}}　·　{{c.title}}</h3><small>{{l.active('profiles',c.activeConnectionId||card.defaultConnectionId).modelId||'尚未选择模型'}}　 /　{{chain.length}} 条消息</small></div><router-link to="/extensions" title="酒馆扩展中心"><Puzzle/></router-link><button class="icon" @click="dock=!dock"><PanelRightOpen/></button></header>
<section ref="scroll" class="messages grow" :class="[modeClass,{padded:dock}]" :style="{fontFamily:l.p.fontPath?'RouteReader, sans-serif':''}"><div class="stack feed">
<button v-if="hiddenCount>0" class="pill" style="align-self:center" @click="visibleLimit+=200">加载更早消息（剩余 {{hiddenCount}} 条）</button>
<MessageBubble v-for="(n,i) in visibleChain" :key="n.id" :node="n" :card="card" :chat="c" :siblings="siblingsOf(n)" :depth="visibleChain.length-i-1" @send="send" @action="action" @lens="n=>open('透视镜',n)"/>
<div v-if="hints.length" class="row wrap"><button v-for="x in hints" class="pill" @click="bar?.set(x);hints=[]">💡 {{x}}</button></div>
<Glass v-if="g.current===id"><small>{{g.stream.reasoning?'正在思考…':'正在生成…'}}</small><details v-if="g.stream.reasoning"><summary>思考过程 · {{String(g.stream.reasoning).length}} 字</summary><p>{{g.stream.reasoning}}</p></details><p>{{g.stream.text}}</p></Glass></div></section>
<RoomRightDock v-if="dock" @open="open"/><RoomBottomBar ref="bar" :chat="c" @send="send" @open="open" @action="action"/>
</div>
<aside v-if="drawer" class="drawer stack"><header><h2>{{drawer}}</h2><button class="close icon" @click="drawer=''"><X/></button></header>
<BranchesDrawer v-if="drawer==='分支'" :key="c.id" :card="card" :chat="c"/><ControlsDrawer v-if="drawer==='控制'" :key="c.id" :chat="c"/><MemoryVarsDrawer v-if="drawer==='记忆'" :key="c.id" :chat="c"/><BeautifyDrawer v-if="drawer==='美化'" :card="card"/><PromptLensModal v-if="drawer==='透视镜'" :data="lens"/></aside>
<ImageForgeModal v-if="forge" :card="card" :initial-prompt="forgePrompt" in-chat @close="forge=false;forgePrompt=''" @pick="onForgePick"/>
<OpeningCurtain v-if="curtain" :card="card" :chat="c" :text="chain[0]?.content||''" @close="curtain=false;router.replace('/chat/'+id)"/>
</div><div v-else class="page center stack"><h2>未找到此对话</h2><router-link class="btn primary" to="/chats">返回最近对话</router-link></div></template>
<style scoped>.stage{position:relative;display:flex;flex-direction:column}.top{position:relative;padding:12px 19px;background:color-mix(in srgb,var(--surface) 86%,transparent)}.messages{position:relative;overflow:auto;padding:22px}.feed{max-width:900px;margin:auto}.theater .feed{max-width:740px}.classic_im .feed{max-width:820px;gap:10px}.padded{padding-right:80px}.drawer{flex:0 0 380px;padding:20px;background:var(--surface);border-left:1px solid var(--line);overflow:auto}@media(max-width:1200px){.drawer{position:absolute;right:0;top:0;bottom:0;width:380px;box-shadow:-20px 0 60px #0003;z-index:3}}</style>
