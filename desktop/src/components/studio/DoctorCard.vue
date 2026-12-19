<script setup lang="ts">
import {ref} from 'vue'
import {call} from '../../api/tauri'
const idea=ref(''),result=ref('')

</script><template><section class="glass stack"><h3>连线医生</h3><small>只在本机检查错误类型。请勿输入密钥或聊天记录。</small><input placeholder="例如 HTTP 404、timeout" v-model="idea"><button @click="call('ai.doctor',{idea}).then(r=>result=r).catch(()=>{})">本地诊断</button><p>{{result}}</p></section></template>
