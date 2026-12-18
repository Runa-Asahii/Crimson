import {defineStore} from 'pinia'
import {computed} from 'vue'
import {useLibrary} from './library'
export const themes=['魅夜炭黑','午夜微醺','绯夜纯黑','晨间清露','羊皮剧场']
export const usePrefs=defineStore('prefs',()=>{const l=useLibrary()
const css=computed(()=>({'--size':l.p.fontSize+'px','--leading':l.p.lineHeightMultiplier,'--opacity':l.p.cardOpacity*100+'%','--radius':l.p.cardRadiusDp+'px','--blur':l.p.bgBlurDp+'px','--dim':l.p.bgDim,'--gap':l.p.paragraphCompact?'.36em':'1em','--edge':l.p.cardBorderVisible?'var(--line)':'transparent'}))
return {css}})
