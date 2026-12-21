<script setup lang="ts">
import {computed,ref} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {MessagesSquare,LibraryBig,SlidersHorizontal,Puzzle,Sparkles,RefreshCw,Search,Palette,PanelLeftClose,PanelLeftOpen} from 'lucide-vue-next'
import {useSync} from '../../stores/sync'
import {useLibrary} from '../../stores/library'
import {date} from '../../api/tauri'
import PortraitCover from '../common/PortraitCover.vue'
import Modal from '../common/Modal.vue'
import UpdateDialog from '../UpdateDialog.vue'
import {updates,hasUpdate,checkForUpdates} from '../../stores/updates'
import {onMounted} from 'vue'
import logo from '../../../mark.svg'
const nav=[['chats','对话',MessagesSquare],['cards','角色库',LibraryBig],['studio','工坊',SlidersHorizontal],['extensions','扩展中心',Puzzle],['copilot','AI 调校助手',Sparkles],['sync','双端同步',RefreshCw]] as const
const l=useLibrary(),sync=useSync(),route=useRoute(),router=useRouter(),query=ref(''),filter=ref('')
const chat=computed(()=>route.path.startsWith('/chat'))
const rooms=computed(()=>l.rows('chats').filter(x=>!x.deletedAt&&!l.get('cards',x.characterId).deletedAt).sort((a,b)=>Number(b.isPinned)-Number(a.isPinned)||b.updatedAt-a.updatedAt))
const groups=computed(()=>{const m:Record<string,typeof rooms.value>={};const needle=filter.value.toLowerCase();for(const c of rooms.value){const name=l.get('cards',c.characterId).name||'';if(!((name+' '+(c.title||'')).toLowerCase().includes(needle)))continue;(m[c.isPinned?'置顶':name]??=[]).push(c)}return m})
const results=computed(()=>[...l.rows('cards').filter(x=>!x.deletedAt),...rooms.value].filter(x=>(x.title||x.name||'').toLowerCase().includes(query.value.toLowerCase())).slice(0,60))
async function notifyUpdate(version:string){try{const n=await import('@tauri-apps/plugin-notification');let ok=await n.isPermissionGranted();if(!ok)ok=(await n.requestPermission())==='granted';if(ok)n.sendNotification({title:'Crimson 有新版本 '+version,body:'打开「工坊 → 应用更新」查看更新日志并下载安装'})}catch{}}
onMounted(async()=>{try{if(!l.p.autoCheckAppUpdates)return;const r=await checkForUpdates(false);if(r?.prompt){updates.open=true;if(l.p.lastNotifiedUpdateVersion!==r.latestVersion){await notifyUpdate(r.latestVersion);await l.patch({lastNotifiedUpdateVersion:r.latestVersion})}}}catch{}})
async function importTo(id:string){const files=l.pending;l.pending=[];const chat=await l.ingest(files,id);if(chat)router.push('/chat/'+chat)}

</script>
<template><div class="shell"><nav v-if="route.name!=='Onboarding'">
<img :src="logo" width="40" class="brand"><button @click="l.search=true" title="搜索 · Ctrl+K"><Search/></button><hr>
<router-link v-for="[path,title,icon] in nav" :key="path" :class="{active:chat&&path==='chats'}" :to="'/'+path" :title="title"><component :is="icon" :class="{spin:sync.busy&&path==='sync'}"/><i v-if="path==='sync'&&sync.status.online?.length" class="dot"/><i v-if="path==='studio'&&hasUpdate()" class="dot update-dot"/></router-link>
<div class="grow"/><router-link to="/appearance" title="界面美化"><Palette/></router-link>
<button v-if="chat" @click="l.collapsed=!l.collapsed" title="折叠或展开存档"><PanelLeftOpen v-if="l.collapsed"/><PanelLeftClose v-else/></button>
</nav>
<aside v-if="chat&&!l.collapsed" class="archives"><header><h2>故事存档</h2><router-link to="/cards" class="link">新对话 ＋</router-link></header><input class="archives-search" placeholder="搜索标题或角色" v-model="filter">
<div v-for="(items,key) in groups" :key="key"><h5>{{key}}</h5>
<router-link v-for="c in items" :key="c.id" :to="'/chat/'+c.id" class="item"><PortraitCover :row="l.get('cards',c.characterId)" mini/><div class="grow ellipsis"><b>{{c.title}}</b><small>{{date(c.updatedAt)}}</small></div></router-link></div>
<div v-if="!rooms.length" class="archives-empty"><p>还没有故事存档</p><router-link to="/cards" class="link">从角色库开启第一段故事 →</router-link></div>
<p v-else-if="!Object.keys(groups).length" class="archives-empty muted">没有匹配的存档</p></aside>
<main><slot/></main>
<Modal v-if="l.search" title="搜索角色与对话" @close="l.search=false"><input autofocus v-model="query" placeholder="输入名称或标题"><button v-for="x in results" :key="x.id" @click="l.search=false;router.push((x.characterId?'/chat/':'/card/')+x.id)">{{x.name||x.title}} · {{x.characterId?'存档':'角色'}}</button></Modal>
<Modal v-if="l.pending.length" title="为导入的对话选择角色" @close="l.pending=[]"><button v-for="x in l.rows('cards').filter(c=>!c.deletedAt)" :key="x.id" @click="importTo(x.id)">{{x.name}}</button></Modal>
<UpdateDialog v-if="updates.open" @close="updates.open=false"/>
</div></template>
<style scoped>.update-dot{background:#e5484d}.archives-search{margin-bottom:6px}.archives-empty{margin-top:24px;padding:24px 14px;border:1px dashed var(--line);border-radius:14px;background:color-mix(in srgb,var(--surface) 55%,transparent);text-align:center;display:flex;flex-direction:column;align-items:center;gap:8px;color:var(--muted);font-size:13px}.archives-empty.muted{border:0;background:none}</style>
