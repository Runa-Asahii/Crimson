<script setup lang="ts">
import {useLibrary} from '../stores/library'
import Glass from '../components/common/GlassCard.vue'
import BeautifyDrawer from '../components/chat/BeautifyDrawer.vue'
import BackdropCanvas from '../components/common/BackdropCanvas.vue'
const l=useLibrary()
</script><template><div class="page stack"><header><h1>界面美化</h1><router-link to="/studio" class="link">返回工坊</router-link></header><div class="two"><Glass><BeautifyDrawer/></Glass><section class="center" style="position:sticky;top:18px;height:560px;isolation:isolate;overflow:hidden;border-radius:18px"><BackdropCanvas/><div :style="{fontFamily:l.p.fontPath?'RouteReader, sans-serif':''}" style="position:relative;max-width:85%;text-align:left;padding:20px;border:1px solid var(--edge);font-size:var(--size);line-height:var(--leading);background:color-mix(in srgb,var(--surface) var(--opacity),transparent);border-radius:var(--radius)"><h3>凌夜</h3><p style="margin:var(--gap) 0;color:var(--thought)">窗外的雨停了，唱针轻轻落下。</p><p style="color:var(--dialogue)">“今晚最后一首。你听过这张唱片吗？”</p></div></section></div></div></template>
