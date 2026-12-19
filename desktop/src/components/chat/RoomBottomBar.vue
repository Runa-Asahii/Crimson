<script setup lang="ts">
import {ref,onUnmounted} from 'vue'
import {Paperclip,SendHorizontal,Square,SlidersHorizontal,Lightbulb,Brain,Sparkles} from 'lucide-vue-next'
import {useGeneration} from '../../stores/generation'
import {useLibrary} from '../../stores/library'
import {media,call,type Row} from '../../api/tauri'
const props=defineProps<{chat:Row}>()
const emit=defineEmits(['send','open','action'])
const l=useLibrary(),gen=useGeneration(),draft=ref(props.chat.draftText||''),images=ref<string[]>([]),mode=ref('send')
function submit(){if(gen.current)return
 if(!draft.value.trim()&&!images.value.length&&mode.value==='send')return
 const text=draft.value,imgs=[...images.value],m=mode.value
 draft.value='';images.value=[]
 emit('send',text,imgs,m)}
function key(e:KeyboardEvent){if(e.key==='Enter'&&!e.shiftKey&&!e.isComposing&&e.keyCode!==229&&(!l.p.ctrlEnter||e.ctrlKey)){e.preventDefault();submit()}}
function set(text:string){draft.value=text}
function restore(text:string,imgs:string[]=[]){draft.value=text;if(imgs.length)images.value=imgs}
async function attach(){const path=await media();if(path)images.value.push(path)}
defineExpose({set,restore})
onUnmounted(()=>{const c=l.get('chats',props.chat.id);if(c.id&&draft.value!==c.draftText)void l.save('chats',{...c,draftText:draft.value})})
</script><template><section class="composer stack"><div class="row" style="overflow:auto"><button v-for="x in l.d.replies" :key="x.id||x.label" :disabled="x.autoSend&&!!gen.current" @click="x.autoSend?emit('send',x.promptText):set(x.promptText)">{{x.label}}</button><button @click="attach" title="添加图片"><Paperclip/></button><button v-for="(_,i) in images" @click="images.splice(i,1)">附件 {{i+1}} ×</button><div class="grow"/><button @click="emit('open','控制')"><SlidersHorizontal/>{{l.active('profiles',chat.activeConnectionId).name||'选择模型'}}</button><button :disabled="!!gen.current||!draft.trim()" @click="emit('action','polish',draft)" title="AI 润色输入"><Sparkles/>润色</button><button :disabled="!!gen.current" @click="emit('action','hints','')" title="生成 3 条行动灵感"><Lightbulb/>灵感</button><button @click="emit('open','记忆')"><Brain/></button></div>
<div class="row"><textarea v-model="draft" rows="2" @keydown="key" :placeholder="l.p.ctrlEnter?'写下回应 · Ctrl+Enter 发送':'写下回应 · Shift+Enter 换行'"/>
<select v-model="mode" style="width:105px"><option value="send">发送</option><option value="append">仅记录</option><option value="system">旁白</option><option value="trigger">继续生成</option><option value="continue">续写回复</option><option value="impersonate">代写</option></select>
<button v-if="gen.current" @click="call('gen.stop')" title="停止生成"><Square/></button><button v-else class="primary" @click="submit" title="发送"><SendHorizontal/></button></div></section></template>
<style scoped>.composer{padding:10px 16px 14px;background:var(--surface);gap:8px;position:relative}.composer button{white-space:nowrap;min-height:28px;padding:5px 10px;font-size:12px}.composer .primary{height:42px;width:48px}textarea{flex:1;resize:none}</style>
