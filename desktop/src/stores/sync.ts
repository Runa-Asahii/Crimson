import {ref} from 'vue'
import {defineStore} from 'pinia'
import {call,toast,type Row} from '../api/tauri'
import {useLibrary} from './library'
export const useSync=defineStore('sync',()=>{const status=ref<Row>({}),busy=ref(false),l=useLibrary()
async function run(action='status',v:Row={}){if(busy.value&&action==='status')return
if(action!=='status')busy.value=true
try{status.value=await call('sync.'+action,v);if(['sync','configure','options'].includes(action))await l.load();if(action==='sync')toast(status.value.logs[0])}finally{busy.value=false}}
return {run,status,busy}})
