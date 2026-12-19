<script setup lang="ts">
import {ref,watch} from 'vue'
import Fields from '../studio/Fields.vue'
import {useLibrary} from '../../stores/library'
import {clone,toast,type Row,download} from '../../api/tauri'
const props=defineProps<{chat:Row}>(),l=useLibrary(),initialChat=clone(props.chat),c=ref<Row>(clone(props.chat))
const preset=ref<Row>(clone(l.active('presets',c.value.activePresetId)))
watch(()=>c.value.activePresetId,id=>{preset.value=clone(l.active('presets',id))})
const keys=['title','activeConnectionId','activePresetId','activePersonaId','autoOptionsOverride','authorNote','authorNoteDepth','authorNoteFrequency','authorNoteRole','linkedLorebookIds']
const basicSamplers=['maxContextTokens','maxResponseTokens','temperature','topP','stream','enableThinking','thinkingBudgetTokens','postProcessing','assistantPrefill','stopStrings','enableOptionsHintInjection']
const advSamplers=['topK','minP','typicalP','tfsZ','repetitionPenalty','frequencyPenalty','presencePenalty','dryMultiplier','dryBase','dryAllowedLength','xtcProbability','xtcThreshold','mirostatMode','mirostatTau','mirostatEta','seed']
async function save(){
 const patch=Object.fromEntries(keys.filter(k=>JSON.stringify(c.value[k])!==JSON.stringify(initialChat[k])).map(k=>[k,c.value[k]]))
 if(Object.keys(patch).length){await l.save('chats',{...l.get('chats',props.chat.id),...patch});Object.assign(initialChat,clone(patch))}
 if(preset.value?.id){
  const latest=l.get('presets',preset.value.id)
  if(latest.id)await l.save('presets',{...latest,generationSettings:preset.value.generationSettings})
 }
 toast('设置已保存')
}
</script><template><div class="stack"><Fields :row="c" :only="keys"/>
<details v-if="preset.generationSettings" open><summary>基础生成参数 · {{preset.name}}</summary><Fields :row="preset.generationSettings" :only="basicSamplers"/></details>
<details v-if="preset.generationSettings" :open="l.p.expert"><summary>高级采样参数（{{advSamplers.length}} 项）</summary><Fields :row="preset.generationSettings" :only="advSamplers"/></details>
<button class="primary" @click="save">保存对话配置与采样参数</button>
<div class="row wrap"><button @click="download('chats',chat,'jsonl')">导出 JSONL</button><router-link v-if="preset.id" :to="'/presets/edit/'+preset.id" class="link">编辑完整预设 →</router-link><router-link to="/copilot" class="link">AI 调校助手 →</router-link><router-link to="/profiles" class="link">管理模型连接 →</router-link></div></div></template>
