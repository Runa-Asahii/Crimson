<script setup lang="ts">
import {Paintbrush,Images,Brain,GitBranch,SlidersHorizontal,ScanSearch} from 'lucide-vue-next'
const entries=[['美化',Paintbrush],['生图',Images],['记忆',Brain],['分支',GitBranch],['控制',SlidersHorizontal],['透视镜',ScanSearch]] as const
defineEmits(['open'])

</script><template><section class="dock"><button v-for="[text,icon] in entries" @click="$emit('open',text)" :title="text"><component :is="icon"/><small>{{text}}</small></button></section></template>
<style scoped>.dock{position:absolute;right:10px;top:17%;padding:7px;border:1px solid var(--line);border-radius:29px;background:color-mix(in srgb,var(--surface) 75%,transparent);box-shadow:0 6px 32px #0002;backdrop-filter:blur(18px)}button{display:flex;flex-direction:column;gap:2px;padding:7px 0;border:0;background:none;width:43px;border-radius:20px}button:hover{color:var(--primary);background:var(--tint)}small{font-size:10px}</style>
