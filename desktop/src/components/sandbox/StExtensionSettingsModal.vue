<script setup lang="ts">
import {computed,ref} from 'vue'
import Modal from '../common/Modal.vue'
import {useHost} from '../../stores/extensionHost'
import {useLibrary} from '../../stores/library'
import StExtensionHostFrame from './StExtensionHostFrame.vue'
const h=useHost(),l=useLibrary(),rev=ref(0)
const info=computed(()=>l.rows('installedExtensions').find(x=>x.id===h.panel))
</script><template><Modal wide :title="(info?.displayName||h.panel)+' · 扩展设置面板'" @close="h.panel=''"><div class="row" style="justify-content:flex-end;margin-bottom:8px"><button @click="rev++">重载面板</button></div><StExtensionHostFrame :key="rev" :slug="h.panel"/></Modal></template>
