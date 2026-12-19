<script setup lang="ts">import type {Row} from '../../api/tauri'
import LocalImage from './LocalImage.vue'
defineProps<{row:Row;mini?:boolean}>()
</script>
<template><div class="cover" :class="{mini}" :style="{'--tone':(row.coverStyle||0)*57+'deg'}"><span>{{Array.from(String(row.name||'').trim())[0]||''}}</span><LocalImage :path="row.avatarPath"/></div></template>
