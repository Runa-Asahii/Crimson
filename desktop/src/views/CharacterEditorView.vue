<script setup lang="ts">
import Editor from '../components/studio/Editor.vue'
import {useRoute,useRouter} from 'vue-router'
import {useLibrary,titles} from '../stores/library'
const l=useLibrary(),router=useRouter(),id=String(useRoute().params.id),kind='cards'

</script><template><div class="page compact stack"><header><h1>编辑{{titles[kind]}}</h1><button @click="router.back()">取消</button></header><div class="glass"><Editor :initial="id==='new'?l.fresh(kind):l.get(kind,id)" :kind="kind" @done="key=>router.replace('/card/'+key)"/></div></div></template>
