import {defineStore} from 'pinia'
import {ref} from 'vue'
import {call,toast,type Row} from '../api/tauri'
import {useLibrary} from './library'
import {useHost} from './extensionHost'
export const useGeneration=defineStore('generation',()=>{const l=useLibrary(),host=useHost(),current=ref(''),stream=ref<Row>({})
let audio:HTMLAudioElement|undefined
let speakSeq=0
async function speak(text?:string){
 const mySeq=++speakSeq
 audio?.pause();audio=undefined
 if(!text)return call('net.stop')
 const bytes=await call('net.tts',{text})
 if(mySeq!==speakSeq)return
 if(bytes){audio=new Audio('data:audio/mpeg;base64,'+bytes);await audio.play().catch(()=>{})}
}
async function start(id:string,action:string,args:Row={}){if(current.value)return
current.value=id;stream.value={};host.event('generation_started',{id})
try{const n=await call('gen.'+action,{...args,id});if(n?.cancelled)toast('生成已停止')
if(n?.content){host.event('message_received',{id:n.id});if(l.p.ttsConfig.enabled&&l.p.ttsConfig.autoSpeakAi)void speak(n.content)}
return n}finally{current.value='';stream.value={};host.event('generation_ended',{id});await l.load().catch(()=>{})}}
return {start,current,stream,speak}})
