<script setup lang="ts">import {dialog} from '../../api/tauri';import Modal from './Modal.vue'
</script><template><Modal v-if="dialog" title="请确认" @close="dialog.resolve(false)"><p>{{dialog.text}}</p><footer><button @click="dialog.resolve(false)">取消</button><button class="primary" @click="dialog.resolve(true)">确认</button></footer></Modal></template>
