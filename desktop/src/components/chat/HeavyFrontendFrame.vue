<script setup lang="ts">
import {computed,ref,onMounted,onUnmounted,watch} from 'vue'
import {Expand,ExternalLink,X} from 'lucide-vue-next'
import {useHost} from '../../stores/extensionHost'
import {useLibrary} from '../../stores/library'
import {call,clone,toast,type Row} from '../../api/tauri'
import shim from '../../card-shim.js.txt?raw'
import bridge from './card-bridge.js.txt?raw'
import purify from 'dompurify'
const props=defineProps<{part:Row;card:Row;id:string}>()
const emit=defineEmits(['action'])
const l=useLibrary(),host=useHost(),frame=ref<HTMLIFrameElement>(),height=ref(80),full=ref(false)
const safe=(x:any)=>JSON.stringify(x).replaceAll('<','\\u003c')
const hasExternalAsset=computed(()=>/(?:src|href)\s*=\s*["']https?:|url\(\s*["']?https?:/i.test(String(props.part.html||'')))
let lastInteractMs=0,lastActionMs=0
const SKIP_CONTAINERS=new Set(['script','style','title','textarea','xmp','noscript','iframe','template','svg','math'])
const SELF_CLOSE_OK=new Set(['svg','math'])
function scanTagEnd(html:string,start:number):number{
 let i=start+1,quote='',sawEq=false
 while(i<html.length){
  const ch=html[i]
  if(quote){if(ch===quote)quote=''}
  else if(sawEq&&(ch==='"'||ch==="'")){quote=ch;sawEq=false}
  else if(ch==='=')sawEq=true
  else if(ch==='>')return i+1
  else if(!/\s/.test(ch))sawEq=false
  i++
 }
 return -1
}
function skipContainer(html:string,name:string,from:number):number{
 let i=from,depth=1
 while(i<html.length){
  const lt=html.indexOf('<',i);if(lt<0)return html.length
  if(html.startsWith('<!--',lt)){const e=html.indexOf('-->',lt+4);i=e<0?html.length:e+3;continue}
  const hm=/^<(\/?)([a-zA-Z][a-zA-Z0-9-]*)(?=[\s/>])/.exec(html.slice(lt))
  if(!hm){i=lt+1;continue}
  const end=scanTagEnd(html,lt);if(end<0)return html.length
  const tname=hm[2].toLowerCase(),isClose=hm[1]==='/'
  if(tname===name){
   if(isClose){if(--depth===0)return end}
   else if(name==='template'||name==='svg'||name==='math'){
    const selfClose=SELF_CLOSE_OK.has(name)&&/\/\s*>$/.test(html.slice(lt,end))
    if(!selfClose)depth++
   }
  }
  i=end
 }
 return html.length
}
function findRealOpenTag(html:string,tag:string):[number,number]|null{
 const target=tag.toLowerCase();let i=0
 while(i<html.length){
  const lt=html.indexOf('<',i);if(lt<0)return null
  if(html.startsWith('<!--',lt)){const end=html.indexOf('-->',lt+4);i=end<0?html.length:end+3;continue}
  if(html.startsWith('<!',lt)||html.startsWith('<?',lt)){const end=html.indexOf('>',lt+2);i=end<0?html.length:end+1;continue}
  const hm=/^<([a-zA-Z][a-zA-Z0-9-]*)(?=[\s/>])/.exec(html.slice(lt))
  if(!hm){i=lt+1;continue}
  const end=scanTagEnd(html,lt);if(end<0)return null
  const name=hm[1].toLowerCase(),rawTag=html.slice(lt,end)
  if(target==='head'&&name==='body')return null
  if(name===target)return [lt,end]
  const selfClose=SELF_CLOSE_OK.has(name)&&/\/\s*>$/.test(rawTag)
  if(SKIP_CONTAINERS.has(name)&&!selfClose){i=skipContainer(html,name,end);continue}
  i=end
 }
 return null
}
function injectHead(raw:string,head:string):string{
 const doctype=/^\s*<!doctype[^>]*>/i.test(raw)?'':'<!doctype html>'
 const headHit=findRealOpenTag(raw,'head')
 if(headHit)return doctype+raw.slice(0,headHit[1])+head+raw.slice(headHit[1])
 const htmlHit=findRealOpenTag(raw,'html')
 if(htmlHit)return doctype+raw.slice(0,htmlHit[1])+'<head>'+head+'</head>'+raw.slice(htmlHit[1])
 return '<!doctype html><html><head>'+head+'</head><body><div id="br-root">'+raw+'</div></body></html>'
}
function onWinBlur(){if(frame.value&&document.activeElement===frame.value)lastInteractMs=Date.now()}
function mount(){
 const light=(l.p.theme||0)>=3
 frame.value?.contentWindow?.postMessage({type:'theme',light},'*')
 const cdn=l.p.allowFrontendExternalCdn?' https:':''
 const allowed='http://barroute-card.localhost data: blob:'+cdn
 const csp="default-src 'none';script-src 'unsafe-inline' 'unsafe-eval' "+allowed+";style-src 'unsafe-inline' "+allowed+";font-src "+allowed+";img-src "+allowed+";media-src data: blob: http://barroute-card.localhost;connect-src http://barroute-card.localhost;form-action 'none';base-uri http://barroute-card.localhost;frame-src 'none'"
 const appEl=document.querySelector('.app')
 const fg=appEl?getComputedStyle(appEl).color:(light?'#25212c':'#f4edf0')
 const code='const state='+safe(host.ctx)+';'+bridge+';'+shim
 const head='<meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="'+csp+'"><base href="http://barroute-card.localhost/'+encodeURIComponent(props.card.id)+'/"><style>:root{color-scheme:'+(light?'light':'dark')+'}html,body{margin:0;padding:0;height:auto!important;min-height:0!important;background:transparent!important;color:'+fg+';font:14px/1.6 "Segoe UI","Microsoft YaHei UI",sans-serif;overflow-wrap:anywhere}#br-root{display:flow-root;width:100%}img{max-width:100%}</style><scr'+'ipt>'+code+'</scr'+'ipt>'
 const raw=String(props.part.html||'')
 const doc=injectHead(raw,head)
 frame.value?.contentWindow?.postMessage({type:'doc',value:doc},'*')
}
watch(()=>[props.part.html,l.p.allowFrontendExternalCdn,l.p.theme],mount)
let ctxTimer:number|undefined
watch(()=>host.ctx,v=>{clearTimeout(ctxTimer);ctxTimer=window.setTimeout(()=>{frame.value?.contentWindow?.postMessage({type:'context',value:clone(v)},'*')},120)},{deep:true})
function receive(e:MessageEvent){
 if(!frame.value||e.source!==frame.value.contentWindow)return
 const {type,value}=e.data||{}
 if(type==='ready')mount()
 if(type==='height'&&Number.isFinite(value))height.value=Math.min(3200,Math.max(1,value))
 if(type==='toast')toast(String(value).slice(0,120))
 if(['vars','replace'].includes(type)&&value&&typeof value==='object'&&!Array.isArray(value))void l.exec('chat.vars',{id:props.id,vars:value,replace:type==='replace'})
 if(type==='input'&&typeof value==='string')emit('action','input',value)
 if(['slash','send'].includes(type)&&typeof value==='string'){
  const nowMs=Date.now()
  const userActive=lastInteractMs>0&&nowMs-lastInteractMs<2500
  if(!userActive||nowMs-lastActionMs<1500){
   if(type==='send'){emit('action','input',value);toast('已阻止卡片自动发送，内容已填入输入框')}
   else toast('已阻止卡片未交互自动执行指令')
   return
  }
  lastInteractMs=0;lastActionMs=nowMs;frame.value?.blur();window.focus();emit('action',type,value)
 }
}
function openStaticPreview(){
 const clean=purify.sanitize(String(props.part.html||''),{FORCE_BODY:true,FORBID_TAGS:['meta','form','iframe','base','a']})
 void call('io.preview',{html:clean})
}
onMounted(()=>{window.addEventListener('message',receive);window.addEventListener('blur',onWinBlur)})
onUnmounted(()=>{clearTimeout(ctxTimer);window.removeEventListener('message',receive);window.removeEventListener('blur',onWinBlur)})
</script>
<template><div class="cardBox" :class="{expanded:full}" :style="part.isInvisibleScriptOnly?'height:0;overflow:hidden':''">
<div v-if="!part.isInvisibleScriptOnly&&!l.p.allowFrontendExternalCdn&&hasExternalAsset" class="cdnBar"><button @click="l.patch({allowFrontendExternalCdn:true})" class="link">外部 HTTPS 资源已阻止 · 点击放行</button></div>
<div v-if="!part.isInvisibleScriptOnly" class="cardTools"><button class="icon" title="在系统浏览器打开静态预览" @click="openStaticPreview"><ExternalLink/></button><button class="icon" :class="{close:full}" :title="full?'退出全屏':'全屏查看'" @click="full=!full"><X v-if="full"/><Expand v-else/></button></div>
<iframe ref="frame" sandbox="allow-scripts allow-forms" allowtransparency="true" src="http://barroute-card.localhost/__card__.html" :style="{height:full?'calc(100vh - 56px)':height+'px'}"/></div></template>
<style scoped>.cardBox{position:relative;border-radius:10px;overflow:hidden}.cardTools{position:absolute;top:6px;right:6px;z-index:2;display:flex;gap:4px;opacity:.42;transition:opacity .15s;background:color-mix(in srgb,var(--surface) 82%,transparent);border:1px solid var(--line);border-radius:999px;padding:2px}.cardBox:hover .cardTools,.expanded .cardTools{opacity:1}.cardTools button{min-width:26px;min-height:26px;padding:4px}.cardTools svg{width:14px;height:14px}.cdnBar{padding:2px 6px;font-size:12px}.expanded{position:fixed;inset:0;z-index:32;padding:16px;background:var(--surface);border-radius:0}</style>
