<script setup lang="ts">
import {onMounted,onUnmounted,ref,watch} from 'vue'
import {useRouter,useRoute} from 'vue-router'
import {useLibrary} from './stores/library'
import {usePrefs} from './stores/prefs'
import {useSync} from './stores/sync'
import {useHost} from './stores/extensionHost'
import {useGeneration} from './stores/generation'
import {getCurrentWebview} from '@tauri-apps/api/webview'
import {call,listenEvent,dialog} from './api/tauri'
import {clearImageCache} from './components/common/LocalImage.vue'
import AppShell from './components/layout/AppShell.vue'
import ConfirmModal from './components/common/ConfirmModal.vue'
import ToastHost from './components/common/ToastHost.vue'
import StExtensionHostFrame from './components/sandbox/StExtensionHostFrame.vue'
import StExtensionSettingsModal from './components/sandbox/StExtensionSettingsModal.vue'
const l=useLibrary(),prefs=usePrefs(),router=useRouter(),route=useRoute(),sync=useSync(),host=useHost(),gen=useGeneration()
const ready=ref(false),failed=ref(false)
const off:Array<()=>void>=[]
function keys(e:KeyboardEvent){
 if(e.ctrlKey&&e.key.toLowerCase()==='k'){e.preventDefault();l.search=true}
 if(e.ctrlKey&&e.key===','){e.preventDefault();router.push('/studio')}
 if(e.key==='Escape'){if(dialog.value)dialog.value.resolve(false);else if(l.search)l.search=false;else if(host.panel)host.panel='';else (document.querySelector('.modal .close,.drawer .close') as HTMLElement)?.click()}
}
let activeFont:FontFace|null=null
watch(()=>l.p.fontPath,async (path,_,onCleanup)=>{
 let stale=false;onCleanup(()=>{stale=true})
 if(activeFont){document.fonts.delete(activeFont);activeFont=null}
 if(path){try{const data=await call('lib.read',{path},true);if(stale)return;const font=new FontFace('RouteReader','url("'+data+'")');const loaded=await font.load();if(stale)return;activeFont=loaded;document.fonts.add(loaded)}catch{}}
})
onMounted(async()=>{try{await l.init();if(!l.p.ready)await router.replace('/welcome');ready.value=true}catch{failed.value=true;return}
window.addEventListener('keydown',keys)
off.push(await listenEvent('mutation',()=>{clearImageCache();if(!gen.current)void l.load()}),await listenEvent('generation',e=>{if(e.type==='token')gen.stream=e;else{host.event(e.type,e);void l.load()}}))
off.push(await getCurrentWebview().onDragDropEvent(e=>{if(e.payload.type==='drop')void l.ingest(e.payload.paths,route.name==='CharacterDetail'?String(route.params.id):undefined)}))
await sync.run();const timer=setInterval(()=>{if(route.path==='/sync'||l.p.syncServerEnabled)void sync.run()},3000);off.push(()=>clearInterval(timer))
})
onUnmounted(()=>{off.forEach(fn=>fn());window.removeEventListener('keydown',keys)})

</script>
<template><div class="app" :data-theme="l.p.theme||0" :style="prefs.css">
<AppShell v-if="ready"><router-view :key="route.path"/></AppShell>
<div v-else class="center full"><h1>Crimson</h1><p>{{failed?'无法读取资料库，请确认文件访问权限。':'正在打开资料库…'}}</p></div>
<StExtensionHostFrame v-if="ready"/><StExtensionSettingsModal v-if="host.panel"/><ConfirmModal/><ToastHost/>
</div></template>
