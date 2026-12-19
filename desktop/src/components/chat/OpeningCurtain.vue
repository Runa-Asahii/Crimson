<script setup lang="ts">
import {ref,onMounted} from 'vue'
import {call,type Row} from '../../api/tauri'
const props=defineProps<{card:Row;chat:Row;text:string}>()
defineEmits(['close'])
const preview=ref('')
onMounted(async()=>{try{preview.value=await call('lib.preview',{text:props.text},true)}catch{preview.value=props.text}})

</script><template><div class="overlay"><div class="stack curtain"><span class="eyebrow">Prologue / {{card.name}}</span><h1>{{chat.title}}</h1><p>{{preview}}</p><button class="primary" @click="$emit('close')">进入故事</button><button class="link" @click="$emit('close')">跳过</button></div></div></template>
<style scoped>.curtain{width:550px;max-height:88vh;overflow:auto;gap:22px;color:#fff;font:18px/2 Georgia,serif;animation:open .5s ease-out}@keyframes open{from{opacity:0;transform:translateY(26px)}}</style>
