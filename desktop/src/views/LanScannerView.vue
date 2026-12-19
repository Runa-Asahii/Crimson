<script setup lang="ts">
import {computed,ref,watch,onMounted,onUnmounted,reactive} from "vue"
import {useRoute,useRouter} from "vue-router"
import {useLibrary,titles} from "../stores/library"
import {call,toast,date,media,download,clone,confirmAction,type Row} from "../api/tauri"
import Glass from "../components/common/GlassCard.vue"
import Modal from "../components/common/Modal.vue"
import PortraitCover from "../components/common/PortraitCover.vue"
const l=useLibrary(),route=useRoute(),router=useRouter(),id=String(route.params.id||"")
const images=route.query.kind==='imageProfiles',lan=ref(false),ports=ref(''),results=ref<Row[]>([]),busy=ref(false),ran=ref(false)
async function scan(){busy.value=true;try{const parsedPorts=ports.value.split(',').map(s=>Number(s.trim())).filter(n=>Number.isInteger(n)&&n>=1&&n<=65535);results.value=await call('net.scan',{images,lan:lan.value,ports:parsedPorts});ran.value=true}finally{busy.value=false}}
async function use(x:Row){const k=images?'imageProfiles':'profiles';const row:Row={...l.fresh(k),...x,isDefault:true};if(images)row.type=x.providerType;await l.save(k,row);router.replace('/'+k)}

</script><template><div class="page compact stack"><header><h1>{{images?'生图服务':'模型'}}扫描</h1><button @click="router.back()">返回</button></header><Glass><p>默认查找运行在本机 127.0.0.1 上的服务。只在你有权管理的局域网中开启同网段发现。</p><label class="check"><input type="checkbox" v-model="lan">同时查找同一私有子网中的服务</label><input placeholder="附加端口，以英文逗号分隔" v-model="ports"><button class="primary" @click="scan" :disabled="busy">{{busy?'正在查找…':'开始扫描'}}</button></Glass>
<Glass v-for="x in results"><h3>{{x.name}} · {{x.modelId}}</h3><p>{{x.baseUrl}}</p><button @click="use(x)">添加并设为默认</button></Glass><p v-if="ran&&!results.length">没有发现匹配的服务</p></div></template>
