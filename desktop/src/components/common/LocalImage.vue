<script lang="ts">
import {call} from '../../api/tauri'
const MAX_CACHE=128
const cache=new Map<string,Promise<string>>()
export function clearImageCache(){cache.clear()}
function loadImage(path:string):Promise<string>{
 const hit=cache.get(path)
 if(hit){cache.delete(path);cache.set(path,hit);return hit}
 const p=call<string>('lib.read',{path},true).catch(err=>{cache.delete(path);throw err})
 cache.set(path,p)
 if(cache.size>MAX_CACHE){const oldest=cache.keys().next().value;if(oldest!==undefined)cache.delete(oldest)}
 return p
}
</script>
<script setup lang="ts">
import {ref,watch} from 'vue'
const props=defineProps<{path?:string}>();const src=ref('')
watch(()=>props.path,async (path,_,onCleanup)=>{let stale=false;onCleanup(()=>{stale=true});src.value='';if(path){try{const data=await loadImage(path);if(!stale&&path===props.path)src.value=data}catch{if(!stale&&path===props.path)src.value=''}}},{immediate:true})
</script>
<template><img v-if="src" :src="src" alt=""></template>
