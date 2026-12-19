<script setup lang="ts">
import {ref,watch} from 'vue'
import {useRouter} from 'vue-router'
import {useLibrary} from '../stores/library'
import {call,toast,clone,type Row} from '../api/tauri'
import Glass from '../components/common/GlassCard.vue'
import DoctorCard from '../components/studio/DoctorCard.vue'
const l=useLibrary(),router=useRouter()
const tool=ref('捏卡'),idea=ref(''),result=ref<Row>(),preset=ref(l.active('presets').id),waiting=ref(false),applying=ref(false)
watch([tool,preset],()=>result.value=undefined)
async function generate(){
 waiting.value=true
 try{
  const p=l.get('presets',preset.value)
  const g=p?.generationSettings||{}
  const blocks=Array.isArray(p?.blocks)?p.blocks:[]
  result.value=await call('ai.run',{tool:tool.value,idea:idea.value,old:{main:blocks.find((b:Row)=>b.marker==='MAIN')?.content,temperature:g.temperature,top_p:g.topP,min_p:g.minP,repetition_penalty:g.repetitionPenalty}})
 }finally{waiting.value=false}
}
async function apply(){
 const x=result.value?.result
 if(!x||applying.value)return
 applying.value=true
 try{
  if(tool.value==='捏卡'){const key=await l.exec('ai.card',{result:x});router.push('/card/'+key);return}
  const p=clone(l.get('presets',preset.value))
  if(!p?.id){toast('请先选择目标预设');return}
  for(const [k,m] of [['main','MAIN'],['post_history','POST_HISTORY']]){const block=(p.blocks||[]).find((v:Row)=>v.marker===m);if(block&&typeof x[k]==='string')block.content=x[k]}
  for(const [k,f] of [['temperature','temperature'],['top_p','topP'],['min_p','minP'],['repetition_penalty','repetitionPenalty']])if(typeof x[k]==='number')p.generationSettings[f]=x[k]
  await l.save('presets',p);toast('已保存调优结果与原预设快照');result.value=undefined
 }finally{applying.value=false}
}
</script><template><div class="page compact stack"><div class="eyebrow">Studio / Copilot</div><h1>AI 调校助手</h1><div class="row"><button v-for="x in ['捏卡','文风调优','错误分析']" :class="{active:tool===x}" @click="tool=x">{{x==='捏卡'?'一句话捏卡':x}}</button></div>
<DoctorCard v-if="tool==='错误分析'"/><Glass><select v-if="tool==='文风调优'" v-model="preset"><option v-for="x in l.d.presets" :value="x.id">{{x.name}}</option></select>
<textarea v-model="idea" rows="5" :placeholder="tool==='捏卡'?'例如，一位能听到旧物记忆的修表师':tool==='错误分析'?'填写错误类型，发送前会转为本地诊断摘要':'描述希望调整的叙事风格'"/>
<button class="primary" :disabled="waiting||!idea.trim()" @click="generate">{{waiting?'正在生成…':'使用助手连接生成'}}</button></Glass>
<Glass v-if="result"><h3>检查变更</h3><div v-for="(v,k) in result.diff"><b>{{k}}</b><p class="hint" v-if="v.before!=null">原值　{{v.before}}</p><p>{{v.after}}</p></div><button v-if="tool!=='错误分析'" class="primary" :disabled="applying" @click="apply">{{applying?'应用中…':'应用变更'}}</button></Glass></div></template>
