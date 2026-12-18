<script setup lang="ts">import type {Row} from '../../api/tauri'
defineProps<{data:Row}>()
</script><template><div class="stack"><h3>提示词透视镜</h3><details v-for="(x,i) in data.blocks" :key="i"><summary>{{x.source}} · {{x.tokens}} tokens {{x.cropped?'已裁剪':''}}</summary><p>{{x.message.content}}</p></details><h3>最终消息</h3><pre>{{data.rawTextPrompt||JSON.stringify(data.messages,null,2)}}</pre><details v-if="data.payload"><summary>最终 API 请求体 JSON</summary><pre>{{data.payload}}</pre></details></div></template>
