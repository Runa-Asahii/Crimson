<script setup lang="ts">
import {computed,ref,watch,onMounted,onUnmounted,reactive} from "vue"
import {useRoute,useRouter} from "vue-router"
import {useLibrary,titles} from "../stores/library"
import {call,toast,date,media,download,clone,confirmAction,type Row} from "../api/tauri"
import Glass from "../components/common/GlassCard.vue"
import Modal from "../components/common/Modal.vue"
import PortraitCover from "../components/common/PortraitCover.vue"
const l=useLibrary(),route=useRoute(),router=useRouter(),id=String(route.params.id||"")
import BackdropCanvas from '../components/common/BackdropCanvas.vue'
import logo from '../../mark.svg'
const busy=ref(false)
async function enter(demo:boolean){if(busy.value)return;busy.value=true;try{if(demo){const id=await l.exec('lib.demo');router.replace('/card/'+id)}else{await l.patch({ready:true});router.replace('/cards')}}finally{busy.value=false}}

</script><template><div class="full center"><BackdropCanvas/><section class="welcome stack"><img :src="logo" width="62"><div class="eyebrow">Crimson　 /　01</div><h1>今晚，故事从哪里开始？</h1><p>把角色、世界和每一条分支留在本机。<br>先来夜航酒吧坐坐，或从自己的角色卡开始。</p><button class="primary" :disabled="busy" @click="enter(true)">{{busy?'准备中…':'导入凌夜演示卡'}}</button><button :disabled="busy" @click="enter(false)">进入角色库</button><small>模型连接与双端同步均可在工坊中自行配置</small></section></div></template>
<style scoped>.welcome{width:445px;position:relative;padding:42px;text-align:left;border:1px solid var(--line);border-radius:26px;backdrop-filter:blur(22px);background:color-mix(in srgb,var(--bg) 85%,transparent);box-shadow:0 30px 90px #0005}.welcome h1{font-family:serif}.welcome button{min-height:47px}</style>
