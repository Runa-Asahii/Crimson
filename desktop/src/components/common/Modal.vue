<script setup lang="ts">import {X} from 'lucide-vue-next'
defineProps<{title:string;wide?:boolean}>();defineEmits(['close'])
</script>
<template><div class="overlay" @click.self="$emit('close')"><section class="modal stack" :class="{wide}"><header><h2>{{title}}</h2><button class="close icon" @click="$emit('close')" aria-label="关闭"><X/></button></header><slot/></section></div></template>
