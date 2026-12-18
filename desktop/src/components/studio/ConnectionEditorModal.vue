<script setup lang="ts">
import {ref} from 'vue'
import {call,toast,type Row} from '../../api/tauri'
import DoctorCard from './DoctorCard.vue'
const props=defineProps<{row:Row;secret?:string}>()
const result=ref<Row>(),busy=ref(false)
async function test(){busy.value=true;try{result.value=await call('net.models',{row:props.row,key:props.secret});toast('连接正常')}finally{busy.value=false}}

</script><template><div class="stack"><div class="row"><button :disabled="busy" @click="test">测试连接并拉取模型</button><button @click="row.disabledParameters=[]">恢复停用参数</button><small v-if="result">{{result.latency}} ms</small></div><select v-if="result?.models.length" v-model="row.modelId"><option v-for="x in result.models">{{x}}</option></select><DoctorCard/></div></template>
