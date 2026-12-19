<script setup lang="ts">
import {computed,ref,watch,reactive} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {useLibrary,titles} from '../stores/library'
import {call,date,download,toast,type Row} from '../api/tauri'
import Glass from '../components/common/GlassCard.vue'
import Modal from '../components/common/Modal.vue'
import PortraitCover from '../components/common/PortraitCover.vue'
import RichTextView from '../components/chat/RichTextView.vue'
import ImageForgeModal from '../components/studio/ImageForgeModal.vue'
const l=useLibrary(),route=useRoute(),router=useRouter(),id=String(route.params.id||'')
const c=computed(()=>l.get('cards',id)),index=ref(0),preview=ref(''),forge=ref(false),large=ref(false),config=reactive<Row>({})
const routes=computed(()=>c.value.id?[c.value.firstMessage,...(c.value.alternateGreetings||[])]:[])
watch([index,routes],async (_,__,onCleanup)=>{let stale=false;onCleanup(()=>{stale=true});const txt=routes.value[index.value];if(!c.value.id||txt===undefined){preview.value='';return}try{const v=await call<Row>('chat.render',{card:id,text:txt});const next=await call<string>('lib.preview',{text:v.text});if(!stale)preview.value=next}catch{}},{immediate:true})
async function begin(){const chat=await l.exec('chat.begin',{id,index:index.value,config});router.push('/chat/'+chat+'?opening=1')}
async function onPick(path:string,target='avatar'){
 await l.save('cards',{...c.value,[target==='bg'?'chatBackgroundPath':'avatarPath']:path})
 toast(target==='bg'?'已设为角色专属背景':'已设为角色立绘')
 forge.value=false
}
</script><template><div class="page stack" v-if="c.id"><header><router-link to="/cards" class="link">← 全部角色</router-link><footer><button @click="l.ingest(undefined,id,'chats')">导入 JSONL</button><button v-for="fmt in ['png','json','charx']" @click="download('cards',c,fmt)">导出 {{fmt.toUpperCase()}}</button><router-link :to="'/cards/edit/'+id" class="btn">编辑角色</router-link></footer></header>
<div class="row" style="align-items:start;gap:28px"><div class="stack" style="width:28%"><div @click="large=true" class="tile"><PortraitCover :row="c"/></div><button @click="forge=true">形象工坊</button><button class="link" @click="l.remove('cards',c).then(()=>{if(c.deletedAt)router.push('/cards')})">移入回收站</button></div>
<div class="grow stack"><div><div class="eyebrow">Character / V{{c.specVersion}} · {{c.creator||'本地创作'}}</div><h1>{{c.name}}</h1></div><div class="row wrap"><span class="pill" v-for="t in c.tags">{{t}}</span></div>
<p>{{c.description}}</p><Glass><h3>开场路线</h3><div class="row wrap"><button v-for="(_,i) in routes" @click="index=i" :class="{active:i===index}">{{c.greetingTitles?.[i]||'路线 '+(i+1)}}</button></div><RichTextView :text="preview"/>
<div class="row"><select v-for="[k,f] in [['profiles','activeConnectionId'],['presets','activePresetId'],['personas','activePersonaId']]" v-model="config[f]"><option :value="undefined">默认{{titles[k]}}</option><option v-for="r in l.rows(k)" :value="r.id">{{r.name}}</option></select></div>
<button class="primary" @click="begin">开始这段路线 →</button></Glass>
<details><summary>世界书与正则绑定</summary><p v-for="x in l.d.books.filter((x:Row)=>c.embeddedLorebookId===x.id||(c.linkedLorebookIds||[]).includes(x.id))">{{x.name}}</p><p v-for="x in l.d.scripts.filter((x:Row)=>x.scopedCharacterId===id)">{{x.scriptName}}</p><button @click="l.ingest(undefined,id,'scripts')">导入角色正则</button></details>
<h3>历史存档</h3><router-link v-for="x in l.d.chats.filter((x:Row)=>x.characterId===id&&!x.deletedAt)" :to="'/chat/'+x.id" class="item">{{x.title}} · {{date(x.updatedAt)}}</router-link></div></div>
<ImageForgeModal v-if="forge" :card="c" @close="forge=false" @pick="onPick"/>
<Modal v-if="large" :title="c.name" @close="large=false"><PortraitCover :row="c"/></Modal></div></template>
