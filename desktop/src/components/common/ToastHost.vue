<script setup lang="ts">import {notice} from '../../api/tauri'
</script><template><div class="toast" v-if="notice" role="status">{{notice}}</div></template>
