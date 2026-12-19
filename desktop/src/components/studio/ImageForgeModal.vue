<script setup lang="ts">
import {ref} from 'vue'
import {useLibrary} from '../../stores/library'
import {call,confirmAction,media,type Row} from '../../api/tauri'
import LocalImage from '../common/LocalImage.vue'
import Modal from '../common/Modal.vue'
const props=defineProps<{card?:Row;initialPrompt?:string;inChat?:boolean}>()
defineEmits(['close','pick'])
const l=useLibrary(),id=ref(l.active('imageProfiles').id||''),prompt=ref(props.initialPrompt||props.card?.description||''),style=ref(''),width=ref(1024),height=ref(1024),path=ref(''),busy=ref(false),drafting=ref(false)
const styles=[['','默认'],['anime painterly illustration, luminous lighting, detailed','日系厚涂'],['cyberpunk neon night, rain reflections, cinematic','赛博霓虹'],['traditional chinese ink wash painting, misty poetic','水墨古风'],['35mm film still, atmospheric bokeh, warm shadows','胶片电影'],['soft focus semi-realistic portrait, delicate lighting','柔焦写实']]
const ratios=[['1:1 方图',1024,1024],['3:4 竖版立绘',896,1152],['16:9 横版背景',1344,768]] as const
const covers=['暮色','夜航','松林','琥珀','远岚']
async function draftPrompt(){
 drafting.value=true
 try{prompt.value=await call<string>('ai.text',{idea:'请只输出一段高质量英文 AI 绘图提示词（逗号分隔，不要解释），描述以下角色或场景：'+(prompt.value||props.card?.name||'神秘旅人')})}finally{drafting.value=false}
}
async function pickLocal(){const p=await media(false);if(p)path.value=p}
function canReuseChat(chat:Row):boolean{
 if(!chat?.id)return false
 if(chat.providerType==='GEMINI')return true
 if(chat.providerType!=='OPENAI_COMPAT')return false
 try{
  const h=new URL(String(chat.baseUrl||'')).hostname.toLowerCase()
  return ['api.siliconflow.cn','api.siliconflow.com','api.openai.com','api.x.ai','api.together.xyz','api.together.ai','api.fireworks.ai','api.novita.ai'].some(d=>h===d||h.endsWith('.'+d))
 }catch{return false}
}
async function generate(){
 const p=l.get('imageProfiles',id.value)
 const chat=l.active('profiles')
 const usesPublic=p.type==='PUBLIC_FLUX'||(!p.id&&!canReuseChat(chat))
 const needConsent=usesPublic||p.type==='AUTO_REUSE_CHAT'||!p.id
 const consentMsg=!l.p.enablePublicFlux&&usesPublic
  ?'当前通道将使用公共 Flux 生图（目前处于关闭状态）。确认将自动开启「允许公共生图」，并通过外部服务 URL 提交提示词。继续吗？'
  :'自动通道在当前模型不支持生图时可能使用公共 Flux，提示词将通过外部服务 URL 提交。允许发送吗？'
 const consent=needConsent&&await confirmAction(consentMsg)
 if(usesPublic&&!consent)return
 if(consent&&!l.p.enablePublicFlux&&usesPublic){await l.patch({enablePublicFlux:true})}
 busy.value=true
 const fullPrompt=style.value?`${prompt.value}, ${style.value}`:prompt.value
 try{path.value=await call('net.image',{id:id.value,prompt:fullPrompt,width:width.value,height:height.value,consent})}finally{busy.value=false}
}
</script><template><Modal title="形象工坊" @close="$emit('close')">
<select v-model="id"><option value="">自动复用聊天连接 / 兜底通道</option><option v-for="p in l.p.imageProfiles" :value="p.id">{{p.name}}</option></select>
<textarea v-model="prompt" rows="3" placeholder="描述人物、场景、服装与光线"/>
<div class="row wrap"><button v-for="[val,label] in styles" :class="{active:style===val}" @click="style=val">{{label}}</button></div>
<div class="row wrap"><button v-for="[label,w,h] in ratios" :class="{active:width===w&&height===h}" @click="width=w;height=h">{{label}}</button><input type="number" v-model.number="width" style="width:82px">×<input type="number" v-model.number="height" style="width:82px"></div>
<div class="row wrap"><button :disabled="drafting" @click="draftPrompt">{{drafting?'写词中…':'大模型写词'}}</button><button @click="pickLocal">从本地选图</button><button class="primary" :disabled="busy||!prompt.trim()" @click="generate">{{busy?'绘制中…':'AI 生成图片'}}</button></div>
<details><summary>本地美学封面（离线免 Key）</summary><div class="row wrap"><button v-for="(name,i) in covers" @click="call<string>('lib.cover',{id:i}).then(t=>path=t)">{{name}}</button></div></details>
<LocalImage v-if="path" :path="path" style="max-height:360px;object-fit:contain;border-radius:12px"/>
<div v-if="path" class="row wrap">
<button v-if="inChat" class="primary" @click="$emit('pick',path,'chat')">发送到对话</button>
<button v-if="card" :class="{primary:!inChat}" @click="$emit('pick',path,'avatar')">设为角色立绘</button>
<button v-if="card" @click="$emit('pick',path,'bg')">设为聊天背景</button>
</div></Modal></template>
