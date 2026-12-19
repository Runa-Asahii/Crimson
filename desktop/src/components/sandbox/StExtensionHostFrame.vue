<script setup lang="ts">
import {computed,onMounted,onUnmounted,ref,watch} from 'vue'
import {useHost} from '../../stores/extensionHost'
import {useLibrary} from '../../stores/library'
import {call,toast,clone,confirmAction} from '../../api/tauri'
const props=defineProps<{slug?:string}>()
const l=useLibrary(),host=useHost(),frame=ref<HTMLIFrameElement>()
const extensions=computed(()=>l.rows('installedExtensions').filter(x=>props.slug?x.id===props.slug:x.enabled).sort((a,b)=>a.loadingOrder-b.loadingOrder))
const key=computed(()=>extensions.value.map(x=>x.id+x.updatedAt).join('|'))
function themePayload(){
 const appEl=document.querySelector('.app')
 const cs=appEl?getComputedStyle(appEl):null
 return {
  light:(l.p.theme||0)>=3,
  bg:cs?.getPropertyValue('--bg').trim()||'#17181A',
  surface:cs?.getPropertyValue('--surface').trim()||'#1E1F24',
  fg:cs?.getPropertyValue('--fg').trim()||'#f4edf0',
  line:cs?.getPropertyValue('--line').trim()||'#353740',
  primary:cs?.getPropertyValue('--primary').trim()||'#EE7596'
 }
}
watch(key,()=>{if(!props.slug){host.connect(null);host.commands=[];void call('ext.clear')}})
watch(()=>[host.ctx,l.p.theme],()=>{frame.value?.contentWindow?.postMessage({type:'context',value:clone({...host.ctx,theme:themePayload()})},'*')},{deep:true})
async function receive(e:MessageEvent){
 const w=frame.value?.contentWindow
 if(!w||e.source!==w||e.data?.source!=='ext')return
 const {type,value:v}=e.data
 switch(type){
  case 'init':w.postMessage({type,value:clone({...host.ctx,theme:themePayload(),extensions:extensions.value,settings:l.p.extensionSettingsJson,worlds:l.d.books||[]})},'*');break
  case 'ready':if(!props.slug)host.connect(w);break
  case 'loaded':host.logs=['✓ 已加载 '+String(v).slice(0,120),...host.logs].slice(0,80);break
  case 'failed':host.logs=['✕ 加载失败 '+String(v).slice(0,160),...host.logs].slice(0,80);break
  case 'warning':host.logs=['⚠ '+String(v||'扩展运行提示').slice(0,160),...host.logs].slice(0,80);break
  case 'toast':toast(String(v).slice(0,120));break
  case 'register':if(!props.slug&&typeof v==='string'&&!host.commands.includes(v))host.commands.push(v);break
  case 'settings':if(typeof v==='string')await l.exec('ext.settings',{settings:v});break
  case 'prompt':if(!props.slug&&typeof v?.key==='string')await call('ext.prompt',v);break
  case 'ask':{
   try{
    const prompt=typeof v?.text==='string'?v.text:String(v?.text?.quietPrompt??v?.text?.prompt??'')
    const preview=prompt.length>80?prompt.slice(0,80)+'…':prompt
    const ok=await confirmAction('扩展请求调用当前助手模型，确认发送？'+(preview?'\n\n预览：'+preview:''))
    const text=ok?await call<string>('ai.text',{idea:prompt}):''
    w.postMessage({type:'answer',value:{id:v.id,text}},'*')
   }catch(err){
    w.postMessage({type:'answer',value:{id:v?.id,text:'',error:String(err)}},'*')
   }
   break
  }
  case 'save':if(Array.isArray(v))for(const m of v){if(!m||typeof m!=='object')continue;const n=l.get('nodes',m.id);if(n.chatId===host.ctx.id&&typeof m.mes==='string'&&n.content!==m.mes)await l.save('nodes',{...n,content:m.mes})}break
  case 'add':if(host.ctx.id&&v?.mes)await l.exec('chat.append',{id:host.ctx.id,role:v.is_user?'USER':'ASSISTANT',text:v.mes});break
 }
}
onMounted(()=>window.addEventListener('message',receive));onUnmounted(()=>window.removeEventListener('message',receive))
</script><template><iframe v-if="extensions.length" ref="frame" :key="key" sandbox="allow-scripts allow-forms" allowtransparency="true" :style="slug?'height:65vh;background:transparent':'display:none'" :src="'http://barroute-ext.localhost/'+(slug?'__settings__/'+encodeURIComponent(slug)+'.html':'__host__.html')"/></template>
