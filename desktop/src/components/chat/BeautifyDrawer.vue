<script setup lang="ts">
import {themes} from '../../stores/prefs'
import {useLibrary} from '../../stores/library'
import {media,toast,confirmAction,type Row} from '../../api/tauri'
const props=defineProps<{card?:Row}>()
const l=useLibrary()
const sliders=[['fontSize','字号',10,32,.5],['lineHeightMultiplier','行距',1,2.5,.01],['cardOpacity','卡片透明度',.15,1,.01],['cardRadiusDp','圆角',0,32,1],['bgDim','背景遮罩',0,1,.01],['bgBlurDp','背景模糊',0,28,1],['autoOptionsCount','行动选项数量',2,5,1]] as const
const toggles=[['paragraphCompact','紧凑段落'],['cardBorderVisible','卡片边框'],['useAvatarAsFallbackBg','使用立绘作为备用背景'],['openingCurtain','开场剧场幕布'],['rightDockExpanded','默认展开右侧工具'],['autoOptionsEnabled','自动行动选项'],['ctrlEnter','Ctrl+Enter 发送'],['allowFrontendExternalCdn','允许重前端加载外部 HTTPS 资源'],['enablePublicFlux','允许公共 Flux 生图']]
async function pick(font:boolean){const path=await media(font);if(path)await l.patch({[font?'fontPath':'globalBgPath']:path})}
async function pickCardBg(){if(!props.card?.id)return;const path=await media(false);if(path){await l.save('cards',{...props.card,chatBackgroundPath:path});toast('已设置角色专属背景')}}
async function resetDefaults(){if(!await confirmAction('确认恢复默认配置？（将重置主题、排版、默认背景图/字体、开场幕布与工具栏显示偏好）'))return;await l.exec('lib.reset');toast('已恢复默认配置')}
</script>
<template><div class="stack"><div class="row wrap"><button v-for="(name,i) in themes" :class="{active:i===l.p.theme}" @click="l.patch({theme:i})">{{name}}</button></div>
<label v-for="[k,name,min,max,step] in sliders">{{name}}　{{l.p[k]}}<input type="range" :min="min" :max="max" :step="step" :value="l.p[k]" @input="e=>l.p[k]=+(e.target as HTMLInputElement).value" @change="l.patch({[k]:l.p[k]})"></label>
<select :value="l.p.defaultBgPreset" @change="e=>l.patch({defaultBgPreset:+(e.target as HTMLSelectElement).value})"><option v-for="(x,i) in ['暮色','夜航','松林','琥珀','远岚']" :value="i">{{x}}</option></select>
<div class="row wrap"><button @click="pick(false)">全局背景图</button><button v-if="card?.id" @click="pickCardBg">角色专属背景</button><button v-if="card?.chatBackgroundPath" @click="l.save('cards',{...card,chatBackgroundPath:null})">清除角色背景</button><button @click="pick(true)">导入字体</button><button @click="l.patch({globalBgPath:null,fontPath:null})">移除全局自定义</button></div>
<label v-for="[k,name] in toggles" class="check"><input type="checkbox" :checked="l.p[k]" @change="l.patch({[k]:!l.p[k]})">{{name}}</label>
<button @click="resetDefaults">一键恢复默认配置</button></div></template>
