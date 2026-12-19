<script setup lang="ts">
import {computed,ref,watch,onMounted,onUnmounted,reactive} from "vue"
import {useRoute,useRouter} from "vue-router"
import {useLibrary,titles} from "../stores/library"
import {call,toast,date,media,download,clone,confirmAction,type Row} from "../api/tauri"
import Glass from "../components/common/GlassCard.vue"
import Modal from "../components/common/Modal.vue"
import PortraitCover from "../components/common/PortraitCover.vue"
const l=useLibrary(),route=useRoute(),router=useRouter(),id=String(route.params.id||"")
import {Heart,Plus,Import,Star} from 'lucide-vue-next'
const section=ref(''),tag=ref(''),q=ref(''),name=ref(''),modal=ref(false)
const cards=computed(()=>l.rows('cards').filter(c=>!c.deletedAt).sort((a,b)=>b.updatedAt-a.updatedAt))
const tags=computed(()=>[...new Set(cards.value.flatMap(c=>c.tags))])
const filtered=computed(()=>cards.value.filter(c=>(!section.value||(section.value==='fav'?c.isFavorite:c.collectionIds.includes(section.value)))&&(!tag.value||c.tags.includes(tag.value))&&(c.name+c.description+c.tags).toLowerCase().includes(q.value.toLowerCase())))

</script><template><div class="page stack"><header><div><div class="eyebrow">Library / Characters</div><h1>角色库 <small class="inline">{{cards.length}} 位</small></h1></div><div class="row"><router-link to="/copilot" class="btn"><Star/> AI 捏卡</router-link><button @click="l.ingest(undefined,undefined,'cards')"><Import/> 批量导入</button><router-link class="btn primary" to="/cards/edit/new"><Plus/>新建角色</router-link></div></header>
<div class="row"><input v-model="q" placeholder="搜索名称、描述或标签"><select v-model="tag" style="width:170px"><option value="">全部标签</option><option v-for="t in tags">{{t}}</option></select></div>
<div class="row wrap"><button v-for="x in [{id:'',name:'全部'},{id:'fav',name:'收藏'},...l.d.collections]" :class="{active:section===x.id}" @click="section=x.id">{{x.name}}</button><button class="link" @click="modal=true">＋ 管理合集</button></div>
<div class="wall"><router-link v-for="c in filtered" class="tile" :key="c.id" :to="'/card/'+c.id"><PortraitCover :row="c"/><section><h2>{{c.name}}</h2><small class="ellipsis">{{c.tags.join(' · ')||c.creator||'未分类'}}</small></section><button class="icon" style="position:absolute;right:10px;top:10px;background:#14101880;color:white" @click.prevent="l.save('cards',{...c,isFavorite:!c.isFavorite})"><Heart :fill="c.isFavorite?'#ed7295':'none'"/></button></router-link></div>
<div v-if="!filtered.length" class="empty stack">还没有匹配的角色。将 PNG、JSON 或 CHARX 拖到窗口即可导入。<button class="link" @click="l.exec('lib.demo')">导入凌夜演示卡</button></div>
<Modal v-if="modal" title="角色合集" @close="modal=false"><div class="row" v-for="x in l.d.collections" :key="x.id"><b class="grow">{{x.name}}</b><button @click="l.remove('collections',x);section=''">删除</button></div><input v-model="name" placeholder="合集名称"><button :disabled="!name.trim()" @click="l.save('collections',{name:name.trim(),sortOrder:l.d.collections.length});name=''">新建合集</button></Modal></div></template>
