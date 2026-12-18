<script setup lang="ts">
import {ref,watchEffect} from 'vue'
import {useLibrary} from '../../stores/library'
import type {Row} from '../../api/tauri'
import LocalImage from './LocalImage.vue'
const l=useLibrary(),props=defineProps<{card?:Row}>(),canvas=ref<HTMLCanvasElement>()
watchEffect(()=>{const ctx=canvas.value?.getContext('2d');if(!ctx)return
const theme=l.p.defaultBgPreset%5;const [a,b,c]=[['#393341','#804863','#e19279'],['#16152f','#4a395c','#d48384'],['#092631','#136063','#9aaf8b'],['#211b26','#5b3b3a','#dfac6e'],['#1d2637','#4e6880','#af9ba5']][theme]||['#18171a','#252532','#85586b']
const g=ctx.createLinearGradient(0,0,120,870);g.addColorStop(0,a);g.addColorStop(.68,b);g.addColorStop(1,c);ctx.fillStyle=g;ctx.fillRect(0,0,1600,960)
ctx.fillStyle='#ffdfaf';ctx.shadowColor=c;ctx.shadowBlur=65;ctx.beginPath();ctx.arc(1160,270,105,0,Math.PI*2);ctx.fill();ctx.shadowBlur=0
for(let i=0;i<250;i++){ctx.fillStyle='#ffedcc8a';ctx.fillRect(i*467%1600,i*i*79%630,2,2)}
for(let j=0;j<4;j++){ctx.fillStyle=a+'8c';ctx.beginPath();ctx.moveTo(0,960);for(let x=0;x<1610;x+=8){ctx.lineTo(x,576+j*110+Math.sin(x/150+j*7)*70+Math.sin(x/50)*16+Math.cos(x/10)*5)}ctx.lineTo(1610,960);ctx.fill()}
})

</script><template><div class="backdrop"><canvas ref="canvas" width="1600" height="960"/><LocalImage :path="props.card?.chatBackgroundPath||l.p.globalBgPath||(l.p.useAvatarAsFallbackBg?card?.avatarPath:'')"/></div></template>
