import {ref} from 'vue'
import {defineStore} from 'pinia'
import type {Row} from '../api/tauri'
export const useHost=defineStore('host',()=>{const ctx=ref<Row>({chat:[],vars:{},user:'我',char:''}),logs=ref<string[]>([]),panel=ref(''),commands=ref<string[]>([])
let dest:Window|null=null
const queue:Row[]=[]
function send(type:string,value:any){if(dest)dest.postMessage({type,value},'*');else{queue.push({type,value});if(queue.length>64)queue.shift()}}
function connect(w:Window|null){dest=w;if(w)queue.splice(0).forEach(x=>send(x.type,x.value))}
function event(name:string,payload:any){send('event',{name,payload})}
return {ctx,logs,panel,commands,send,event,connect}})
