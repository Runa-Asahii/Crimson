import {ref,computed} from 'vue'
import {defineStore} from 'pinia'
import {open} from '@tauri-apps/plugin-dialog'
import {call,state,toast,clone,confirmAction,type Row} from '../api/tauri'
import {clearImageCache} from '../components/common/LocalImage.vue'
export const kinds:Record<string,string>={cards:"CharacterCard",collections:"CharacterCollection",chats:"ChatSession",nodes:"MessageNode",bookmarks:"BranchBookmark",profiles:"ConnectionProfile",presets:"PromptPreset",books:"Lorebook",scripts:"RegexScript",personas:"Persona",replies:"QuickReply",variables:"ChatVariable",memories:"MemoryEntry",snapshots:"ConfigSnapshot",imageProfiles:'ImageProviderProfile'}
export const titles:Record<string,string>={cards:'角色卡',chats:'对话存档',profiles:'模型连接',presets:'提示词预设',books:'世界书',scripts:'正则脚本',personas:'我的人设',replies:'快捷指令',imageProfiles:'生图接口',collections:'合集',extension:'第三方扩展',backup:'完整备份'}
export const useLibrary=defineStore('library',()=>{
 const d=ref<Row>({}),defs=ref<Row>({}),search=ref(false),collapsed=ref(false),pending=ref<string[]>([]),busy=ref(false)
 const p=computed<Row>(()=>d.value.prefs||{})
 let seq=0
 async function load(){const n=++seq;const data=await state();if(n===seq)d.value=data}
 async function init(){defs.value=await call('lib.defaults');await load()}
 const rows=(k:string):Row[]=>d.value[k]||p.value[k]||[]
 const get=(k:string,id?:string):Row=>rows(k).find(x=>x.id===id)||{}
 const active=(k:string,id?:string):Row=>rows(k).find(x=>x.id===id)||rows(k).find(x=>x.isDefault)||rows(k)[0]||{}
 function fresh(k:string):Row{const v=clone(defs.value[kinds[k]]);v.id='';if('isDefault' in v)v.isDefault=false;return v}
 async function exec(op:string,args:Row={}){const r=await call(op,args);if(op==='backup.restore'||op==='io.import')clearImageCache();await load();return r}
 const save=(kind:string,row:Row,key?:string)=>exec('lib.save',{kind,row,key})
 const patch=(patch:Row,key?:string)=>exec('lib.prefs',{patch,key})
 async function remove(kind:string,row:Row,hard=false){
 if(!await confirmAction(hard?'彻底删除后无法恢复，继续吗？':'确认删除「'+(row.name||row.title||row.scriptName||row.label||'此项')+'」？'))return
 await exec('lib.delete',{kind,id:row.id,hard})}
 async function ingest(paths?:string[],id?:string,expected?:string){
 const chosen=paths||await open({multiple:true,filters:[{name:'Crimson',extensions:['png','charx','jsonl','json','zip']}]})
 if(!chosen?.length)return
 let last
 for(const path of chosen){
 const kind=await call<string>('io.detect',{path})
 if(expected&&expected!==kind){toast('文件与当前导入类型不匹配');continue}
 if(kind==='chats'&&!id){pending.value=[...pending.value,path];continue}
 if(!await confirmAction('导入'+titles[kind]+'「'+path.split(/[\\/]/).pop()+'」？'+(kind==='backup'?'这会替换本机资料库和设置，请先备份。':'')))continue
 busy.value=true
 try{last=await exec('io.import',{path,id:kind==='chats'||kind==='scripts'?id:undefined});toast(titles[kind]+'已导入')}finally{busy.value=false}
 }return last}
 return {d,p,defs,load,init,rows,get,active,fresh,exec,save,patch,remove,ingest,pending,search,collapsed,busy}
})
