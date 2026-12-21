<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import Fields from '../studio/Fields.vue'
import {useLibrary} from '../../stores/library'
import {clone,toast,type Row,download} from '../../api/tauri'
import {BUILTIN_DIRECTIVES,EXTRA_PRESET_KEY,OPTIONS_LENGTH_PRESETS,OPTIONS_STYLE_PRESETS} from '../../data/builtinDirectives'
const props=defineProps<{chat:Row}>(),l=useLibrary(),initialChat=clone(props.chat),c=ref<Row>(clone(props.chat))
const preset=ref<Row>(clone(l.active('presets',c.value.activePresetId)))
const currentExtra=()=>String(l.rows('variables').find(x=>x.chatId===props.chat.id&&x.key===EXTRA_PRESET_KEY)?.value||'').trim()
const extraPresetId=ref(currentExtra())
const optCount=ref(Math.min(5,Math.max(2,Number(l.p.autoOptionsCount||3))))
const optStyle=ref(String(l.p.autoOptionsStyle||'balanced'))
const optMaxChars=ref(Number(l.p.autoOptionsMaxChars||14))
const optCustom=ref(String(l.p.autoOptionsCustomPrompt||''))
const optDirectiveIds=ref<string[]>(Array.isArray(l.p.autoOptionsDirectiveIds)?[...l.p.autoOptionsDirectiveIds]:[])
function toggleOptDirective(id:string){
 const i=optDirectiveIds.value.indexOf(id)
 if(i>=0)optDirectiveIds.value.splice(i,1)
 else optDirectiveIds.value.push(id)
}
const replyDirectives=computed(()=>l.rows('replies').filter(x=>x.id&&String(x.promptText||'').trim()))
const otherPresets=computed(()=>l.rows('presets').filter(x=>!x.deletedAt&&x.id!==preset.value?.id))
const optsEnabled=computed(()=>c.value.autoOptionsOverride??(l.p.autoOptionsEnabled||preset.value?.generationSettings?.enableOptionsHintInjection))
const activeStyleHint=computed(()=>OPTIONS_STYLE_PRESETS.find(x=>x.id===optStyle.value)?.hint||'')
watch(()=>c.value.activePresetId,id=>{preset.value=clone(l.active('presets',id));if(extraPresetId.value===id)extraPresetId.value=''})
const keys=['title','activeConnectionId','activePresetId','activePersonaId','autoOptionsOverride','authorNote','authorNoteDepth','authorNoteFrequency','authorNoteRole','linkedLorebookIds']
const basicSamplers=['maxContextTokens','maxResponseTokens','temperature','topP','stream','enableThinking','thinkingBudgetTokens','postProcessing','assistantPrefill','stopStrings','enableOptionsHintInjection']
const advSamplers=['topK','minP','typicalP','tfsZ','repetitionPenalty','frequencyPenalty','presencePenalty','dryMultiplier','dryBase','dryAllowedLength','xtcProbability','xtcThreshold','mirostatMode','mirostatTau','mirostatEta','seed']
async function save(){
 const patch=Object.fromEntries(keys.filter(k=>JSON.stringify(c.value[k])!==JSON.stringify(initialChat[k])).map(k=>[k,c.value[k]]))
 if(Object.keys(patch).length){await l.save('chats',{...l.get('chats',props.chat.id),...patch});Object.assign(initialChat,clone(patch))}
 if(extraPresetId.value!==currentExtra()){
  await l.exec('chat.vars',{id:props.chat.id,vars:{[EXTRA_PRESET_KEY]:extraPresetId.value},replace:false})
 }
 await l.patch({
  autoOptionsCount:optCount.value,
  autoOptionsStyle:optStyle.value,
  autoOptionsMaxChars:optMaxChars.value,
  autoOptionsCustomPrompt:optCustom.value.trim(),
  autoOptionsDirectiveIds:[...optDirectiveIds.value],
 })
 if(preset.value?.id){
  const latest=l.get('presets',preset.value.id)
  if(latest.id)await l.save('presets',{...latest,generationSettings:preset.value.generationSettings})
 }
 toast('设置已保存')
}
</script><template><div class="stack"><Fields :row="c" :only="keys"/>
<label v-if="otherPresets.length"><span>叠加副预设（可选 · 仅叠加正文规则，采样以主预设为准）</span><select v-model="extraPresetId"><option value="">无叠加</option><option v-for="p in otherPresets" :key="p.id" :value="p.id">{{p.name}}</option></select></label>
<details v-if="optsEnabled" class="stack" open><summary>行动选项倾向（全局同步）</summary>
<div class="stack">
<div class="row wrap"><small>数量</small><button v-for="n in [2,3,4,5]" :key="n" :class="{active:optCount===n}" @click="optCount=n">{{n}} 项</button></div>
<div class="row wrap"><small>长度</small><button v-for="[len,label] in OPTIONS_LENGTH_PRESETS" :key="len" :class="{active:optMaxChars===len}" @click="optMaxChars=len">{{label}}</button></div>
<div class="row wrap"><button v-for="s in OPTIONS_STYLE_PRESETS" :key="s.id" :class="{active:optStyle===s.id}" @click="optStyle=s.id" :title="s.hint">{{s.label}}</button></div>
<small v-if="activeStyleHint">{{activeStyleHint}}</small>
<textarea v-if="optStyle==='custom'" v-model="optCustom" rows="3" placeholder="描述你希望选项呈现的语气、视角或剧情推进倾向（例：优先给出有悬念的调查行动、简短口语化动作）"/>
<small>叠加「指令」中的约束（可多选，与上方倾向叠加生效）</small>
<div class="row wrap">
<button v-for="d in BUILTIN_DIRECTIVES" :key="d.id" :class="{active:optDirectiveIds.includes(d.id)}" @click="toggleOptDirective(d.id)" :title="d.content">{{d.label}}</button>
<button v-for="q in replyDirectives" :key="'qr:'+q.id" :class="{active:optDirectiveIds.includes('qr:'+q.id)}" @click="toggleOptDirective('qr:'+q.id)" :title="q.promptText">{{q.label}}</button>
</div>
<small v-if="optDirectiveIds.length">提示：所选指令原文会一并传给选项生成；若选中含长篇字数要求的指令，建议搭配较长选项或自定义要求。</small>
</div></details>
<details v-if="preset.generationSettings" open><summary>基础生成参数 · {{preset.name}}</summary><Fields :row="preset.generationSettings" :only="basicSamplers"/></details>
<details v-if="preset.generationSettings" :open="l.p.expert"><summary>高级采样参数（{{advSamplers.length}} 项）</summary><Fields :row="preset.generationSettings" :only="advSamplers"/></details>
<button class="primary" @click="save">保存对话配置与采样参数</button>
<div class="row wrap"><button @click="download('chats',chat,'jsonl')">导出 JSONL</button><router-link v-if="preset.id" :to="'/presets/edit/'+preset.id" class="link">编辑完整预设 →</router-link><router-link to="/copilot" class="link">AI 调校助手 →</router-link><router-link to="/profiles" class="link">管理模型连接 →</router-link></div></div></template>
