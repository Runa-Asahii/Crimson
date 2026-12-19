<script setup lang="ts">
import {computed,onMounted,onUnmounted} from 'vue'
import Modal from './common/Modal.vue'
import {listenEvent} from '../api/tauri'
import {updates,downloadAndInstall,ignoreVersion} from '../stores/updates'
const emit=defineEmits(['close'])
const info=computed(()=>updates.info)
const notes=computed(()=>(info.value?.notes||'').trim()||'本次发布未提供更新日志。')
const mb=(n:number)=>n>0?(n/1048576).toFixed(1)+' MB':'未知大小'
const phaseText=computed(()=>{switch(updates.phase){case 'downloading':return '正在下载更新包…';case 'verifying':return '正在校验 SHA-256…';case 'verified':return 'SHA-256 校验通过，正在启动安装…';case 'launched':return updates.info?.portable?'已在文件夹中定位已校验的便携版压缩包，请解压后用其中的 crimson.exe 覆盖旧文件，并保留 portable.flag 与 data/。':'已启动安装向导，请按向导完成覆盖安装。';case 'failed':return '下载或校验失败：'+updates.error;default:return ''}})
let unlisten:(()=>void)|undefined
let disposed=false
onMounted(async()=>{
 const fn=await listenEvent<any>('update-progress',p=>{updates.progress=Number(p.percent||0);updates.received=Number(p.received||0);if(updates.busy&&p.phase)updates.phase=p.phase})
 if(disposed)fn();else unlisten=fn
})
onUnmounted(()=>{disposed=true;unlisten?.()})
async function ignore(){await ignoreVersion();emit('close')}
</script>
<template><Modal :title="'发现新版本 '+(info?.latestVersion||'')" @close="!updates.busy&&$emit('close')">
<p><small>当前版本 {{info?.currentVersion}} → 最新版本 <b>{{info?.latestVersion}}</b> · {{info?.portable?'Windows 便携版':'Windows 安装版'}} · {{info?.assetName||'未找到匹配的安装包'}}（{{mb(info?.assetSize||0)}}）</small></p>
<pre class="update-notes">{{notes}}</pre>
<div v-if="updates.phase!=='idle'" class="stack">
<div class="update-bar"><i :style="{width:updates.progress+'%'}"/></div>
<small>{{phaseText}} <template v-if="updates.phase==='downloading'">{{updates.progress}}%</template></small>
</div>
<small>下载全程仅通过 HTTPS 访问 GitHub 官方发布地址，并在安装前强制校验 SHA-256；校验失败会立即删除下载文件。</small>
<div class="row">
<button class="primary" :disabled="updates.busy||!info?.assetName||!info?.hasChecksums" @click="downloadAndInstall">{{updates.phase==='launched'?'重新下载并安装':'下载并安装'}}</button>
<button :disabled="updates.busy" @click="ignore">忽略此版本</button>
<button :disabled="updates.busy" @click="$emit('close')">稍后</button>
</div>
<small v-if="info&&!info.hasChecksums">该 Release 缺少 SHA256SUMS.txt，无法安全校验，已禁止内置安装。</small>
</Modal></template>
<style scoped>
.update-notes{white-space:pre-wrap;max-height:260px;overflow:auto;padding:10px;border-radius:10px;background:var(--bg);border:1px solid var(--line);font:inherit;font-size:13px}
.update-bar{height:6px;border-radius:3px;background:var(--line);overflow:hidden}
.update-bar i{display:block;height:100%;background:var(--primary);transition:width .2s}
</style>
