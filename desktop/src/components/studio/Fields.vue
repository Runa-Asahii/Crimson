<script setup lang="ts">
import {computed} from 'vue'
import {useLibrary} from '../../stores/library'
import {media,toast,type Row} from '../../api/tauri'
const props=defineProps<{row:Row;only?:string[];omit?:string[]}>()
const l=useLibrary()
const labels:Row={
 name:'名称',specVersion:'卡片版本',description:'描述',personality:'性格',scenario:'情境',firstMessage:'第一条开场白',alternateGreetings:'备选开场白',greetingTitles:'各路线标题（序号从 0 开始）',mesExample:'对话示例',systemPrompt:'系统提示词',postHistoryInstructions:'历史后指令',depthPrompt:'深度注释',depthPromptDepth:'注释深度',depthPromptRole:'注释角色',creatorNotes:'创作说明',creator:'作者',characterVersion:'角色版本',tags:'标签',groupOnlyGreetings:'群聊开场白',avatarPath:'头像',chatBackgroundPath:'专属背景',coverStyle:'封面风格',assets:'资产清单',embeddedLorebookId:'内嵌世界书',linkedLorebookIds:'绑定世界书',defaultReadingMode:'阅读模式',defaultConnectionId:'默认连接',defaultPresetId:'默认预设',defaultPersonaId:'默认人设',isFavorite:'收藏',collectionIds:'所属合集',rawExtensionsJson:'原始扩展 JSON',
 providerType:'协议',baseUrl:'服务地址',modelId:'模型 ID',completionMode:'补全方式',instructTemplateId:'Instruct 模板',allowInsecurePublicHttp:'允许不安全的公网 HTTP',extraHeaders:'自定义请求头',extraBodyJson:'额外请求体 JSON',geminiSafetyOff:'Gemini BLOCK_NONE',connectTimeoutSec:'连接超时（秒）',firstTokenTimeoutSec:'首字超时（秒）',streamIdleTimeoutSec:'流空闲超时（秒）',isDefault:'设为默认',disabledParameters:'服务拒绝的参数',localExtensions:'启用本地扩展采样器',isCopilotDefault:'设为调校助手默认连接',
 maxContextTokens:'上下文长度',maxResponseTokens:'最大回复长度',temperature:'温度 (Temperature)',topP:'核采样 (Top-P)',topK:'Top-K（0 关闭）',minP:'Min-P（0 关闭）',typicalP:'Typical-P（1 关闭）',tfsZ:'TFS-Z（1 关闭）',repetitionPenalty:'重复惩罚 (Repetition)',frequencyPenalty:'频率惩罚 (Frequency)',presencePenalty:'存在惩罚 (Presence)',dryMultiplier:'DRY 乘数（0 关闭）',dryBase:'DRY 基数',dryAllowedLength:'DRY 允许长度',xtcProbability:'XTC 概率（0 关闭）',xtcThreshold:'XTC 阈值',mirostatMode:'Mirostat 模式（0/1/2）',mirostatTau:'Mirostat Tau',mirostatEta:'Mirostat Eta',stream:'流式输出',seed:'随机种子（-1 随机）',stopStrings:'停止序列',assistantPrefill:'助手预填',enableThinking:'启用思考',thinkingBudgetTokens:'思考预算',postProcessing:'后处理',enableOptionsHintInjection:'附加行动选项提示',
 identifier:'标识符',role:'角色',content:'内容',enabled:'启用',marker:'积木类型',injectionPosition:'插入位置',injectionDepth:'插入深度',forbidOverrides:'禁止覆盖',
 scanDepth:'扫描深度',tokenBudget:'Token 预算',recursiveScanning:'递归扫描',maxRecursionSteps:'最大递归次数',isGlobal:'全局生效',keys:'关键词',secondaryKeys:'次级关键词',selective:'选择性触发',selectiveLogic:'次级逻辑',comment:'条目标题',constant:'常驻',useRegex:'关键词使用正则',caseSensitive:'区分大小写',matchWholeWords:'全词匹配',order:'顺序',position:'位置',depth:'深度',probability:'概率 %',excludeRecursion:'排除递归',preventRecursion:'阻止继续递归',sticky:'持续轮数',cooldown:'冷却轮数',delay:'延迟轮数',
 scriptName:'脚本名称',findRegex:'查找正则',replaceString:'替换内容',placement:'作用域',disabled:'停用',markdownOnly:'仅显示侧',promptOnly:'仅提示词侧',minDepth:'最小深度',maxDepth:'最大深度',scopedCharacterId:'绑定角色',trimStrings:'去除字符串',substituteRegex:'宏替换模式',
 label:'按钮文字',promptText:'指令内容',autoSend:'自动发送',negativePrompt:'负面提示词',steps:'步数',type:'通道',cfgScale:'引导强度',comfyWorkflowJson:'ComfyUI 工作流 JSON',
 autoEveryTurns:'自动总结间隔',maxSummaryChars:'最多字数',promptTemplate:'提示词模板',injectionTemplate:'注入模板',minScore:'相似度下限',protectRecentMessages:'保护近期消息数',queryMessages:'查询消息数',autoTranslateIncoming:'自动翻译收到的消息',autoTranslateOutgoing:'自动翻译发出的消息',targetLanguage:'译文语言',outgoingLanguage:'发送语言',showBilingual:'双语显示',preferNativeVision:'优先原生视觉',captionPrompt:'图片描述提示词',engineType:'语音引擎',autoSpeakAi:'自动朗读回复',dialogueOnly:'只朗读对白',speechRate:'语速',pitch:'音调',openAiBaseUrl:'语音服务地址',openAiModel:'语音模型',openAiVoice:'音色',authorNote:'作者注释',authorNoteDepth:'注释深度',authorNoteFrequency:'注释频率（0 关闭）',authorNoteRole:'注释角色',activePresetId:'预设',activeConnectionId:'连接',activePersonaId:'我的人设',autoOptionsOverride:'行动选项',title:'标题',expressionsEnabled:'启用角色立绘表情切换',autoOptionsEnabled:'启用自动行动选项',autoOptionsCount:'行动选项数量',autoOptionsStyle:'选项生成倾向',autoOptionsCustomPrompt:'自定义选项倾向指令',autoOptionsMaxChars:'单条选项字数上限',enablePublicFlux:'允许公共 Flux 免 Key 生图'
}
const roles=['SYSTEM','USER','ASSISTANT']
const enums:Row={specVersion:[1,2,3],defaultReadingMode:['IMMERSIVE','THEATER','CLASSIC_IM'],providerType:['OPENAI_COMPAT','CLAUDE','GEMINI','OLLAMA','KOBOLD_CPP','TEXT_GEN_WEBUI'],completionMode:['CHAT','TEXT_INSTRUCT'],instructTemplateId:['chatml','llama-3','mistral','alpaca','gemma','raw'],postProcessing:['NONE','MERGE_CONSECUTIVE','SEMI_STRICT','STRICT','SINGLE_USER'],marker:['NONE','MAIN','WORLD_INFO_BEFORE','PERSONA','CHAR_DESCRIPTION','CHAR_PERSONALITY','SCENARIO','WORLD_INFO_AFTER','DIALOGUE_EXAMPLES','CHAT_HISTORY','NSFW_AUXILIARY','POST_HISTORY'],injectionPosition:['RELATIVE','IN_CHAT_DEPTH'],role:roles,depthPromptRole:roles,authorNoteRole:roles,selectiveLogic:['AND_ANY','NOT_ALL','NOT_ANY','AND_ALL'],position:['BEFORE_CHAR','AFTER_CHAR','BEFORE_AN','AFTER_AN','AT_DEPTH','BEFORE_EM','AFTER_EM'],substituteRegex:[0,1,2],type:['AUTO_REUSE_CHAT','PUBLIC_FLUX','OPENAI_IMAGES','SD_WEBUI','COMFY_UI'],engineType:['ANDROID_OFFLINE','OPENAI_COMPAT'],autoOptionsOverride:[null,true,false],autoOptionsStyle:['balanced','tension','bold','subtle','light','custom']}
const links:Row={defaultConnectionId:'profiles',defaultPresetId:'presets',defaultPersonaId:'personas',activeConnectionId:'profiles',activePresetId:'presets',activePersonaId:'personas',scopedCharacterId:'cards',embeddedLorebookId:'books',linkedLorebookIds:'books',collectionIds:'collections'}
const nullableNums=new Set(['minDepth','maxDepth','scanDepth'])
const enumNames:Row={
 ANDROID_OFFLINE:'系统离线语音（Windows SAPI）',OPENAI_COMPAT:'OpenAI 兼容',CLAUDE:'Anthropic Claude',GEMINI:'Google Gemini',OLLAMA:'Ollama 本地',KOBOLD_CPP:'KoboldCpp 本地',TEXT_GEN_WEBUI:'Text Generation WebUI',
 CHAT:'对话补全 (Chat)',TEXT_INSTRUCT:'文本续写 (Text / Instruct)',
 IMMERSIVE:'沉浸剧场',THEATER:'文学窄栏剧场',CLASSIC_IM:'经典对话气泡',
 NONE:'不处理 / 普通积木',MERGE_CONSECUTIVE:'合并连续同角色',SEMI_STRICT:'半严格交替',STRICT:'严格交替',SINGLE_USER:'单用户合并',
 MAIN:'主系统提示词',WORLD_INFO_BEFORE:'世界书（前）',PERSONA:'我的人设',CHAR_DESCRIPTION:'角色描述',CHAR_PERSONALITY:'角色性格',SCENARIO:'场景设定',WORLD_INFO_AFTER:'世界书（后）',DIALOGUE_EXAMPLES:'对话示例',CHAT_HISTORY:'聊天历史',NSFW_AUXILIARY:'辅助提示词',POST_HISTORY:'历史后指令',
 RELATIVE:'相对积木顺序',IN_CHAT_DEPTH:'按深度插入对话',
 SYSTEM:'系统 (SYSTEM)',USER:'用户 (USER)',ASSISTANT:'助手 (ASSISTANT)',
 AND_ANY:'包含任意次级词',NOT_ALL:'不全含次级词',NOT_ANY:'不含任何次级词',AND_ALL:'包含全部次级词',
 BEFORE_CHAR:'角色设定前',AFTER_CHAR:'角色设定后',BEFORE_AN:'作者注释前',AFTER_AN:'作者注释后',AT_DEPTH:'按对话深度',BEFORE_EM:'示例对话前',AFTER_EM:'示例对话后',
 USER_INPUT:'用户输入',AI_OUTPUT:'AI 输出',WORLD_INFO:'世界书',REASONING:'思考内容',
 AUTO_REUSE_CHAT:'自动复用聊天连接',PUBLIC_FLUX:'公共 Flux（免 Key）',OPENAI_IMAGES:'OpenAI / 硅基流动生图',SD_WEBUI:'SD WebUI (A1111/Forge)',COMFY_UI:'ComfyUI 本地工作流',
 balanced:'均衡剧情',tension:'情感张力',bold:'大胆冒险',subtle:'细腻博弈',light:'轻松幽默',custom:'自定义倾向'
}
const fields=computed(()=> (props.only||Object.keys(props.row)).filter(k=>!['id','createdAt','updatedAt','deletedAt','encryptedApiKey','lastLatencyMs','entries','blocks','generationSettings'].includes(k)&&!props.omit?.includes(k)))
function enumLabel(k:string,v:any){
 if(k==='substituteRegex')return v===0?'0 · 不替换宏':v===1?'1 · 原始替换宏':'2 · 正则转义替换宏'
 if(v===null)return '跟随全局'
 if(v===true)return '开启'
 if(v===false)return '关闭'
 return enumNames[String(v)]||v
}
function linkRows(k:string){return l.rows(links[k]).filter(x=>!x.deletedAt)}
function updateJson(k:string,e:Event){const value=(e.target as HTMLInputElement).value
 try{const next=JSON.parse(value);if(!next||typeof next!=='object'||Array.isArray(next))throw Error();props.row[k]=next}catch{toast('请检查 JSON 格式')}}
function updateNum(k:string,e:Event){
 const raw=(e.target as HTMLInputElement).value.trim()
 if(raw===''){if(nullableNums.has(k))props.row[k]=null;return}
 const n=Number(raw)
 if(Number.isFinite(n))props.row[k]=n
}
function toggleCheck(k:string,e:Event){
 const checked=(e.target as HTMLInputElement).checked
 props.row[k]=checked
 if(checked&&k==='markdownOnly'&&'promptOnly' in props.row)props.row.promptOnly=false
 if(checked&&k==='promptOnly'&&'markdownOnly' in props.row)props.row.markdownOnly=false
}
async function pick(k:string){const path=await media();if(path)props.row[k]=path}
</script>
<template><div class="fields">
<label v-for="k in fields" :key="k" :class="{check:typeof row[k]==='boolean'&&k!=='autoOptionsOverride',span:typeof row[k]==='object'&&row[k]!==null||/content|description|Message|Template$|Json|Prompt|scenario|personality|Example|Text|Notes|Instructions|replaceString|authorNote$/.test(k)}">
<span>{{labels[k]||k}}</span>
<select v-if="enums[k]&&!(k==='position'&&typeof row[k]==='number')" v-model="row[k]"><option v-for="x in enums[k]" :value="x">{{enumLabel(k,x)}}</option></select>
<div v-else-if="k==='placement'||Array.isArray(row[k])&&links[k]" class="row wrap"><label class="check" v-for="x in k==='placement'?['USER_INPUT','AI_OUTPUT','WORLD_INFO','REASONING'].map(id=>({name:enumNames[id]||id,id})):linkRows(k)"><input v-model="row[k]" type="checkbox" :value="x.id">{{x.name}}</label></div>
<select v-else-if="links[k]" v-model="row[k]"><option :value="null">无指定</option><option v-for="x in linkRows(k)" :value="x.id">{{x.name}}</option></select>
<div v-else-if="k.endsWith('Path')" class="row"><button @click="pick(k)">{{row[k]?'更换图片':'选择图片'}}</button><button v-if="row[k]" @click="row[k]=null">移除</button></div>
<input v-else-if="typeof row[k]==='boolean'" type="checkbox" :checked="row[k]" @change="toggleCheck(k,$event)">
<input v-else-if="typeof row[k]==='number'||nullableNums.has(k)" type="number" step="any" :value="row[k]??''" :placeholder="nullableNums.has(k)?'留空表示不限':''" @input="updateNum(k,$event)">
<div v-else-if="['alternateGreetings','groupOnlyGreetings'].includes(k)" class="stack"><div class="row" v-for="(_,i) in row[k]"><textarea v-model="row[k][i]"/><button @click="row[k].splice(i,1)">移除</button></div><button @click="row[k].push('')">＋ 开场白</button></div>
<textarea v-else-if="Array.isArray(row[k])&&k!=='assets'" :value="row[k].join('\n')" placeholder="每行一项" @change="e=>row[k]=(e.target as HTMLTextAreaElement).value.split('\n').filter(Boolean)"/>
<textarea v-else-if="row[k]&&typeof row[k]==='object'" :value="JSON.stringify(row[k],null,2)" @change="updateJson(k,$event)"/>
<textarea rows="3" v-else-if="/content|description|Message|Template$|Json|Prompt|scenario|personality|Example|Text|Notes|Instructions|replaceString|authorNote$/.test(k)" v-model="row[k]"/>
<input v-else v-model="row[k]">
</label></div></template>
<style scoped>.fields{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(230px,100%),1fr));gap:13px}.span{grid-column:1/-1}label{min-width:0}label>span{color:var(--muted)}</style>
