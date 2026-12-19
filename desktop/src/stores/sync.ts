import {ref} from 'vue'
import {defineStore} from 'pinia'
import {call,toast,type Row} from '../api/tauri'
import {useLibrary} from './library'
import {clearImageCache} from '../components/common/LocalImage.vue'
export const useSync=defineStore('sync',()=>{const status=ref<Row>({}),busy=ref(false),l=useLibrary();let activeOps=0
async function run(action='status',v:Row={}){if(busy.value&&action==='status')return
const isOp=action!=='status'
if(isOp){activeOps++;busy.value=true}
try{status.value=await call('sync.'+action,v);if(['sync','configure','options'].includes(action)){if(action==='sync')clearImageCache();await l.load()}if(action==='sync'&&status.value?.logs?.[0])toast(status.value.logs[0])}finally{if(isOp&&--activeOps<=0){activeOps=0;busy.value=false}}}
return {run,status,busy}})
