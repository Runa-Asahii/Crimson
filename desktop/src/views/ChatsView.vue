<script setup lang="ts">
import {computed,ref,watch,onMounted,onUnmounted,reactive} from "vue"
import {useRoute,useRouter} from "vue-router"
import {useLibrary,titles} from "../stores/library"
import {call,toast,date,media,download,clone,confirmAction,type Row} from "../api/tauri"
import Glass from "../components/common/GlassCard.vue"
import Modal from "../components/common/Modal.vue"
import PortraitCover from "../components/common/PortraitCover.vue"
const l=useLibrary(),route=useRoute(),router=useRouter(),id=String(route.params.id||"")
import {Pin,Trash2,Pencil} from 'lucide-vue-next'
const q=ref(''),editing=ref<Row>()
const rooms=computed(()=>{const needle=q.value.toLowerCase();return l.rows('chats').filter(c=>!c.deletedAt&&!l.get('cards',c.characterId).deletedAt&&((c.title||'')+' '+(l.get('cards',c.characterId).name||'')).toLowerCase().includes(needle)).sort((a,b)=>b.updatedAt-a.updatedAt)})

</script><template><div class="page stack"><header><div><div class="eyebrow">Library / Conversations</div><h1>最近对话</h1></div><router-link class="btn primary" to="/cards">＋ 新对话</router-link></header><input v-model="q" placeholder="搜索角色或对话">
<template v-for="pin in [true,false]"><h3 v-if="rooms.some(c=>c.isPinned===pin)">{{pin?'置顶':'最近更新'}}</h3>
<div v-for="c in rooms.filter(x=>x.isPinned===pin)" class="glass row" :key="c.id"><PortraitCover :row="l.get('cards',c.characterId)" mini/><router-link class="grow" :to="'/chat/'+c.id"><h3>{{c.title}}</h3><small>{{l.get('cards',c.characterId).name}} · {{date(c.updatedAt)}}</small></router-link><button title="置顶" @click="l.save('chats',{...c,isPinned:!c.isPinned})"><Pin/></button><button title="重命名" @click="editing=clone(c)"><Pencil/></button><button title="移入回收站" @click="l.remove('chats',c)"><Trash2/></button></div></template>
<div v-if="!rooms.length" class="empty stack"><h2>还没有匹配的故事</h2><router-link to="/cards" class="link">前往角色库 →</router-link></div>
<Modal v-if="editing" title="重命名" @close="editing=undefined"><input v-model="editing.title"><button :disabled="!String(editing.title||'').trim()" @click="l.save('chats',{...editing,title:String(editing.title).trim()});editing=undefined">保存</button></Modal></div></template>
