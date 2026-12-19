import {invoke} from '@tauri-apps/api/core'
import {listen} from '@tauri-apps/api/event'
import {open,save} from '@tauri-apps/plugin-dialog'
import {ref} from 'vue'
import type {Library,PreferencesState} from '../types/models'
export type Row=Record<string,any>
export type State=Library & {prefs:PreferencesState} & Row
export const notice=ref('')
let timer:number
export function toast(text:string){notice.value=text;clearTimeout(timer);timer=window.setTimeout(()=>notice.value='',3900)}
export async function call<T=any>(op:string,args:Row={},silent=false):Promise<T>{
 try{return await invoke<T>('dispatch',{op,args})}catch(e){if(!silent)toast(typeof e==='string'?e:'操作未完成');throw e}
}
export const state=()=>call<State>('lib.state')
export const listenEvent=<T=Row>(event:string,handler:(v:T)=>void)=>listen<T>(event,e=>handler(e.payload))
export const clone=<T>(v:T):T=>JSON.parse(JSON.stringify(v))
export const date=(v:number)=>new Date(v).toLocaleString('zh-CN',{hour12:false,month:'short',day:'numeric',hour:'2-digit',minute:'2-digit'})
export async function media(font=false){const path=await open({filters:[{name:font?'字体':'图像',extensions:font?['ttf','otf']:['png','jpg','jpeg','webp','gif']}]});if(path)return call<string>('lib.media',{path,kind:font?'font':'image'})}
export async function output(name:string,ext:string){return save({defaultPath:name.replace(/[\\/:*?"<>|]/g,'_')+'.'+ext,filters:[{name:ext.toUpperCase(),extensions:[ext]}]})}
export async function download(kind:string,row:Row,format='json'){const path=await output(row.name||row.scriptName||row.title||'Crimson',format);if(path){await call('io.export',{path,format,id:row.id,kind});toast('导出完成')}}
export const dialog=ref<{text:string,resolve:(yes:boolean)=>void}>()
const dialogQueue:Array<{text:string,resolve:(yes:boolean)=>void}>=[]
function showNextDialog(){dialog.value=dialogQueue.shift()}
export function confirmAction(text:string):Promise<boolean>{
 return new Promise(resolve=>{
  const item={text,resolve:(yes:boolean)=>{resolve(yes);showNextDialog()}}
  if(!dialog.value)dialog.value=item;else dialogQueue.push(item)
 })
}
export function parse(raw:string,def:any={}){try{return JSON.parse(raw)}catch{return def}}
