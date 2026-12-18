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
function mount(){
 const light=(l.p.theme||0)>=3
 frame.value?.contentWindow?.postMessage({type:'theme',light},'*')
 const cdn=l.p.allowFrontendExternalCdn?' https:':''
 const allowed='http://barroute-card.localhost data: blob:'+cdn
 const csp="default-src 'none';script-src 'unsafe-inline' 'unsafe-eval' "+allowed+";style-src 'unsafe-inline' "+allowed+";font-src "+allowed+";img-src "+allowed+";media-src data: blob: http://barroute-card.localhost;connect-src http://barroute-card.localhost"+cdn+";form-action 'none';base-uri http://barroute-card.localhost"
 const appEl=document.querySelector('.app')
 const fg=appEl?getComputedStyle(appEl).color:(light?'#25212c':'#f4edf0')
 const code='const state='+safe(host.ctx)+';'+bridge+';'+shim
 const head='<meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="'+csp+'"><base href="http://barroute-card.localhost/'+encodeURIComponent(props.card.id)+'/"><style>:root{color-scheme:'+(light?'light':'dark')+'}html,body{margin:0;padding:0;height:auto!important;min-height:0!important;background:transparent!important;color:'+fg+';font:14px/1.6 "Segoe UI","Microsoft YaHei UI",sans-serif;overflow-wrap:anywhere}#br-root{display:flow-root;width:100%}img{max-width:100%}</style><scr'+'ipt>'+code+'</scr'+'ipt>'
 const raw=String(props.part.html||'')
 let doc=''
 if(/<head[^>]*>/i.test(raw)){
  doc=(/^\s*<!doctype/i.test(raw)?'':'<!doctype html>')+raw.replace(/<head[^>]*>/i,m=>m+head)
 }else if(/<html[^>]*>/i.test(raw)){
  doc=(/^\s*<!doctype/i.test(raw)?'':'<!doctype html>')+raw.replace(/<html[^>]*>/i,m=>m+'<head>'+head+'</head>')
 }else{
  doc='<!doctype html><html><head>'+head+'</head><body><div id="br-root">'+raw+'</div></body></html>'
 }
 frame.value?.contentWindow?.postMessage({type:'doc',value:doc},'*')
}
watch(()=>[props.part.html,l.p.allowFrontendExternalCdn,l.p.theme],mount)
watch(()=>host.ctx,v=>frame.value?.contentWindow?.postMessage({type:'context',value:clone(v)},'*'),{deep:true})
function receive(e:MessageEvent){
 if(!frame.value||e.source!==frame.value.contentWindow)return
 const {type,value}=e.data||{}
 if(type==='ready')mount()
 if(type==='height'&&Number.isFinite(value))height.value=Math.min(3200,Math.max(1,value))
 if(type==='toast')toast(String(value).slice(0,120))
 if(['vars','replace'].includes(type)&&value&&typeof value==='object')void l.exec('chat.vars',{id:props.id,vars:value,replace:type==='replace'})
 if(['slash','send','input'].includes(type)&&typeof value==='string')emit('action',type,value)
}
function openStaticPreview(){
 const clean=purify.sanitize(String(props.part.html||''),{FORCE_BODY:true,FORBID_TAGS:['meta','form','iframe','base','a']})
 void call('io.preview',{html:clean})
}
onMounted(()=>window.addEventListener('message',receive));onUnmounted(()=>window.removeEventListener('message',receive))
</script>
<template><div class="cardBox" :class="{expanded:full}" :style="part.isInvisibleScriptOnly?'height:0;overflow:hidden':''">
<div v-if="!part.isInvisibleScriptOnly&&!l.p.allowFrontendExternalCdn&&hasExternalAsset" class="cdnBar"><button @click="l.patch({allowFrontendExternalCdn:true})" class="link">外部 HTTPS 资源已阻止 · 点击放行</button></div>
<div v-if="!part.isInvisibleScriptOnly" class="cardTools"><button class="icon" title="在系统浏览器打开静态预览" @click="openStaticPreview"><ExternalLink/></button><button class="icon" :class="{close:full}" :title="full?'退出全屏':'全屏查看'" @click="full=!full"><X v-if="full"/><Expand v-else/></button></div>
<iframe ref="frame" sandbox="allow-scripts allow-forms" allowtransparency="true" src="http://barroute-card.localhost/__card__.html" :style="{height:full?'calc(100vh - 56px)':height+'px'}"/></div></template>
<style scoped>.cardBox{position:relative;border-radius:10px;overflow:hidden}.cardTools{position:absolute;top:6px;right:6px;z-index:2;display:flex;gap:4px;opacity:.42;transition:opacity .15s;background:color-mix(in srgb,var(--surface) 82%,transparent);border:1px solid var(--line);border-radius:999px;padding:2px}.cardBox:hover .cardTools,.expanded .cardTools{opacity:1}.cardTools button{min-width:26px;min-height:26px;padding:4px}.cardTools svg{width:14px;height:14px}.cdnBar{padding:2px 6px;font-size:12px}.expanded{position:fixed;inset:0;z-index:32;padding:16px;background:var(--surface);border-radius:0}</style>
