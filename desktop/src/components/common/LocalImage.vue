<script setup lang="ts">import {ref,watch} from 'vue'
import {call} from '../../api/tauri'
const props=defineProps<{path?:string}>();const src=ref('')
watch(()=>props.path,async path=>{src.value='';if(path){const data=await call('lib.read',{path});if(path===props.path)src.value=data}},{immediate:true})
</script>
<template><img v-if="src" :src="src" alt=""></template>
