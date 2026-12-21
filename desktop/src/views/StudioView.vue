<script setup lang="ts">
import {computed,ref,watch,onMounted,onUnmounted,reactive} from "vue"
import {useRoute,useRouter} from "vue-router"
import {useLibrary,titles} from "../stores/library"
import {call,toast,date,media,download,clone,confirmAction,type Row} from "../api/tauri"
import Glass from "../components/common/GlassCard.vue"
import {updates,checkForUpdates} from '../stores/updates'
import Modal from "../components/common/Modal.vue"
import PortraitCover from "../components/common/PortraitCover.vue"
const l=useLibrary(),route=useRoute(),router=useRouter(),id=String(route.params.id||"")
import {Boxes,Server,Layers,BookOpen,Regex,Puzzle,UserRound,Zap,Images,Paintbrush,Archive,RefreshCw,Sparkles} from 'lucide-vue-next'
const more=ref(true)
const currentVer=ref('1.3.3')
onMounted(async()=>{if(updates.info?.currentVersion){currentVer.value=updates.info.currentVersion;return}try{const s=await call<Row>('update.status',{},true);if(s?.currentVersion)currentVer.value=String(s.currentVersion)}catch{}})
async function manualCheck(){const r=await checkForUpdates(true);if(r?.available)updates.open=true}
const groups=[['酒馆核心引擎',[['profiles','模型连接','配置接口、测试与诊断',Server],['presets','提示词预设','积木顺序和采样参数',Layers],['books','世界书','关键词、递归与预算',BookOpen],['scripts','正则脚本','转换输入与输出',Regex],['extensions','扩展中心','内置与第三方扩展',Puzzle]]],['角色与互动',[['personas','我的人设','对话中的身份',UserRound],['replies','快捷指令','快捷回复和斜杠命令',Zap],['imageProfiles','生图接口','本地和在线图像生成',Images]]],['界面美化与数据',[['appearance','界面美化','主题、壁纸与阅读排版',Paintbrush],['backup','备份与回收站','ZIP 导入导出 · 7 天保留',Archive],['sync','双端同 Wi-Fi 同步','Windows / Android',RefreshCw]]]] as const

</script><template><div class="page stack"><header><div><div class="eyebrow">Workbench / Settings</div><h1>工坊</h1></div><button @click="more=!more">{{more?'清爽视图':'详情展开'}}</button></header><router-link to="/copilot" class="hero"><h2><Sparkles/> AI 调校助手</h2><p>连线医生　 /　 一句话捏卡　 /　 文风调优　 →</p></router-link>
<Glass class="stack"><div class="row"><b class="grow">应用更新</b><small>当前版本 {{updates.info?.currentVersion||currentVer}}</small></div>
<p v-if="updates.info?.available"><b>发现新版本 {{updates.info.latestVersion}}</b><span v-if="updates.info.ignored">（已忽略）</span> <button @click="updates.open=true">查看更新</button></p>
<p v-else-if="updates.message"><small>{{updates.message}}</small></p>
<label class="check"><input type="checkbox" :checked="!!l.p.autoCheckAppUpdates" @change="l.patch({autoCheckAppUpdates:!l.p.autoCheckAppUpdates})">启动时自动检查更新</label>
<small>默认关闭。开启后，应用启动时最多每 24 小时通过 HTTPS 请求一次 GitHub Releases 接口（api.github.com）获取最新版本号，不会上传任何本地数据。</small>
<div class="row"><button :disabled="updates.checking" @click="manualCheck">{{updates.checking?'检查中…':'检查更新'}}</button></div></Glass>
<template v-for="[name,items] in groups"><h3>{{name}}</h3><div class="gridCards"><router-link class="panel row" :to="'/'+path" v-for="[path,title,hint,icon] in items"><component :is="icon" style="color:var(--primary)"/><div class="grow"><b>{{title}}</b><small v-if="more">{{hint}}</small></div>›</router-link></div></template>
<label class="check"><input type="checkbox" :checked="l.p.expert" @change="l.patch({expert:!l.p.expert})">默认展开高阶采样器与消息 Token 角标</label></div></template>
