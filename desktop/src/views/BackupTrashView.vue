<script setup lang="ts">
import {computed,ref,watch,onMounted,onUnmounted,reactive} from "vue"
import {useRoute,useRouter} from "vue-router"
import {useLibrary,titles} from "../stores/library"
import {call,toast,date,media,download,clone,confirmAction,type Row} from "../api/tauri"
import Glass from "../components/common/GlassCard.vue"
import Modal from "../components/common/Modal.vue"
import PortraitCover from "../components/common/PortraitCover.vue"
const l=useLibrary(),route=useRoute(),router=useRouter(),id=String(route.params.id||"")
import {output} from '../api/tauri'
import {useGeneration} from '../stores/generation'
const gen=useGeneration(),keys=ref(false)
async function backup(){if(keys.value&&!await confirmAction('此文件将包含明文密钥及自定义请求头。确认导出并妥善保管？'))return;const path=await output('BarRoute-'+new Date().toISOString().slice(0,10),'zip');if(path){await call('backup.export',{path,keys:keys.value});toast('备份完成')}}

</script><template><div class="page compact stack"><router-link class="link" to="/studio">← 工坊</router-link><h1>备份与回收站</h1><Glass><h3>完整 ZIP 备份</h3><p>包含对话、角色、图片、字体、设置及已安装扩展。备份文件未加密。</p><label class="check"><input type="checkbox" v-model="keys">包含明文密钥和自定义请求头</label><button class="primary" @click="backup">导出到文件</button><button :disabled="!!gen.current" @click="l.ingest(undefined,undefined,'backup')">恢复可信 ZIP 备份</button></Glass>
<h2>回收站 · 保留 7 天</h2><template v-for="kind in ['cards','chats','nodes']"><div v-for="x in l.rows(kind).filter(x=>x.deletedAt)" class="row glass"><div class="grow ellipsis">{{x.name||x.title||x.content}}<small>{{date(x.deletedAt)}}</small></div><button @click="l.exec('lib.restore',{kind,id:x.id})">恢复</button><button @click="l.remove(kind,x,true)">彻底清除</button></div></template></div></template>
