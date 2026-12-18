<script setup lang="ts">
import {computed,ref} from 'vue'
import {useLibrary} from '../../stores/library'
import {date,type Row} from '../../api/tauri'
const props=defineProps<{chat:Row;card:Row}>()
const l=useLibrary(),name=ref(''),id=props.chat.id
const routes=computed(()=>[props.card.firstMessage,...(props.card.alternateGreetings||[])])
const leaves=computed(()=>{const nodes=l.rows('nodes').filter(n=>n.chatId===id&&!n.deletedAt);const parents=new Set(nodes.map(n=>n.parentId));return nodes.filter(x=>!parents.has(x.id))})
</script><template><div class="stack"><h3>开场路线</h3><button v-for="(_,index) in routes" @click="l.exec('chat.greeting',{id,index})">{{card.greetingTitles?.[index]||'路线 '+(index+1)}}</button>
<h3>分支书签</h3><div class="row"><input v-model="name" placeholder="书签名"><button @click="l.exec('chat.bookmark',{id,text:name||'分支 '+date(Date.now())});name=''">收藏</button></div>
<div class="row" v-for="x in l.rows('bookmarks').filter(x=>x.chatId===id)"><button class="grow" @click="l.exec('chat.branch',{id,node:x.leafNodeId})">{{x.title}}</button><button @click="l.remove('bookmarks',x)">×</button></div>
<h3>所有分支</h3><button v-for="n in leaves" :class="{active:chat.activeLeafNodeId===n.id}" @click="l.exec('chat.branch',{id,node:n.id})">{{date(n.updatedAt)}} · {{n.content.slice(0,50)}}</button></div></template>
