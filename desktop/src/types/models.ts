export type ReadingMode="IMMERSIVE"|"THEATER"|"CLASSIC_IM"
export type MessageRole="SYSTEM"|"USER"|"ASSISTANT"
export type ProviderType="OPENAI_COMPAT"|"CLAUDE"|"GEMINI"|"OLLAMA"|"KOBOLD_CPP"|"TEXT_GEN_WEBUI"
export type CompletionMode="CHAT"|"TEXT_INSTRUCT"
export type PromptPostProcessing="NONE"|"MERGE_CONSECUTIVE"|"SEMI_STRICT"|"STRICT"|"SINGLE_USER"
export type PromptBlockMarker="NONE"|"MAIN"|"WORLD_INFO_BEFORE"|"PERSONA"|"CHAR_DESCRIPTION"|"CHAR_PERSONALITY"|"SCENARIO"|"WORLD_INFO_AFTER"|"DIALOGUE_EXAMPLES"|"CHAT_HISTORY"|"NSFW_AUXILIARY"|"POST_HISTORY"
export type InjectionPosition="RELATIVE"|"IN_CHAT_DEPTH"
export type SelectiveLogic="AND_ANY"|"NOT_ALL"|"NOT_ANY"|"AND_ALL"
export type LorePosition="BEFORE_CHAR"|"AFTER_CHAR"|"BEFORE_AN"|"AFTER_AN"|"AT_DEPTH"|"BEFORE_EM"|"AFTER_EM"
export type RegexPlacement="USER_INPUT"|"AI_OUTPUT"|"WORLD_INFO"|"REASONING"
export type ImageProviderType="AUTO_REUSE_CHAT"|"PUBLIC_FLUX"|"OPENAI_IMAGES"|"SD_WEBUI"|"COMFY_UI"
export type TtsEngineType="ANDROID_OFFLINE"|"OPENAI_COMPAT"
export interface CharacterCard {
id:string
specVersion:number
name:string
description:string
personality:string
scenario:string
firstMessage:string
alternateGreetings:Array<string>
greetingTitles:Record<string,string>
mesExample:string
systemPrompt:string
postHistoryInstructions:string
depthPrompt:string
depthPromptDepth:number
depthPromptRole:MessageRole
creatorNotes:string
creator:string
characterVersion:string
tags:Array<string>
groupOnlyGreetings:Array<string>
avatarPath:string|null
chatBackgroundPath:string|null
coverStyle:number
assets:Array<CharacterAsset>
embeddedLorebookId:string|null
linkedLorebookIds:Array<string>
defaultReadingMode:ReadingMode
defaultConnectionId:string|null
defaultPresetId:string|null
defaultPersonaId:string|null
isFavorite:boolean
collectionIds:Array<string>
rawExtensionsJson:string
createdAt:number
updatedAt:number
deletedAt:number|null
}
export interface CharacterAsset {
type:string
name:string
ext:string
localPath:string
}
export interface MessageNode {
id:string
chatId:string
parentId:string|null
siblingOrder:number
role:MessageRole
speakerName:string
speakerCharacterId:string|null
content:string
reasoningContent:string|null
reasoningDurationMs:number|null
isHidden:boolean
imagePaths:Array<string>
inspectionJson:string|null
rawLine:string
tokenCount:number
modelName:string|null
generationTimeMs:number|null
createdAt:number
updatedAt:number
deletedAt:number|null
}
export interface ChatSession {
id:string
characterId:string
rawMetadata:string
groupId:string|null
title:string
activeLeafNodeId:string|null
activePersonaId:string|null
activePresetId:string|null
activeConnectionId:string|null
linkedLorebookIds:Array<string>
authorNote:string
authorNoteDepth:number
authorNoteFrequency:number
authorNoteRole:MessageRole
loreState:Record<string,number>
draftText:string
autoOptionsOverride:boolean|null
summaryText:string
summaryUpToCount:number
translations:Record<string,string>
vectorExtraDocs:Array<string>
isPinned:boolean
createdAt:number
updatedAt:number
deletedAt:number|null
}
export interface BranchBookmark {
id:string
chatId:string
leafNodeId:string
title:string
createdAt:number
}
export interface ConnectionProfile {
id:string
name:string
providerType:ProviderType
baseUrl:string
encryptedApiKey:string|null
modelId:string
completionMode:CompletionMode
instructTemplateId:string
allowInsecurePublicHttp:boolean
extraHeaders:Record<string,string>
extraBodyJson:string
geminiSafetyOff:boolean
connectTimeoutSec:number
firstTokenTimeoutSec:number
streamIdleTimeoutSec:number
lastLatencyMs:number|null
isDefault:boolean
disabledParameters:Array<string>
localExtensions:boolean
isCopilotDefault:boolean
createdAt:number
updatedAt:number
}
export interface GenerationSettings {
maxContextTokens:number
maxResponseTokens:number
temperature:number
topP:number
topK:number
minP:number
typicalP:number
tfsZ:number
repetitionPenalty:number
frequencyPenalty:number
presencePenalty:number
dryMultiplier:number
dryBase:number
dryAllowedLength:number
xtcProbability:number
xtcThreshold:number
mirostatMode:number
mirostatTau:number
mirostatEta:number
seed:number
stopStrings:Array<string>
stream:boolean
assistantPrefill:string
enableThinking:boolean
thinkingBudgetTokens:number
postProcessing:PromptPostProcessing
enableOptionsHintInjection:boolean
}
export interface PromptBlock {
identifier:string
name:string
role:MessageRole
content:string
enabled:boolean
marker:PromptBlockMarker
injectionPosition:InjectionPosition
injectionDepth:number
forbidOverrides:boolean
}
export interface PromptPreset {
id:string
name:string
blocks:Array<PromptBlock>
generationSettings:GenerationSettings
rawExtensionsJson:string
isDefault:boolean
updatedAt:number
}
export interface LoreEntry {
uid:number
keys:Array<string>
secondaryKeys:Array<string>
selective:boolean
selectiveLogic:SelectiveLogic
comment:string
content:string
enabled:boolean
constant:boolean
useRegex:boolean
caseSensitive:boolean
matchWholeWords:boolean
order:number
position:LorePosition
depth:number
role:MessageRole
probability:number
scanDepth:number|null
excludeRecursion:boolean
preventRecursion:boolean
sticky:number
cooldown:number
delay:number
}
export interface Lorebook {
id:string
name:string
description:string
scanDepth:number
tokenBudget:number
recursiveScanning:boolean
maxRecursionSteps:number
isGlobal:boolean
entries:Array<LoreEntry>
rawExtensionsJson:string
updatedAt:number
}
export interface RegexScript {
id:string
scriptName:string
findRegex:string
replaceString:string
placement:Array<RegexPlacement>
disabled:boolean
markdownOnly:boolean
promptOnly:boolean
minDepth:number|null
maxDepth:number|null
scopedCharacterId:string|null
order:number
trimStrings:Array<string>
substituteRegex:number
rawExtensionsJson:string
}
export interface Persona {
id:string
name:string
description:string
avatarPath:string|null
isDefault:boolean
updatedAt:number
}
export interface QuickReply {
id:string
label:string
promptText:string
autoSend:boolean
order:number
}
export interface ConfigSnapshot {
id:string
targetType:string
targetId:string
summary:string
payloadJson:string
createdAt:number
}
export interface ImageProviderProfile {
id:string
name:string
type:ImageProviderType
baseUrl:string
encryptedApiKey:string|null
modelId:string
negativePrompt:string
steps:number
cfgScale:number
comfyWorkflowJson:string
allowInsecurePublicHttp:boolean
isDefault:boolean
}
export interface InstalledExtension {
id:string
displayName:string
sourceUrl:string
branch:string
version:string
author:string
homePage:string
jsEntry:string
cssEntry:string
loadingOrder:number
enabled:boolean
installForAll:boolean
localDir:string
settingsJson:string
installedAt:number
updatedAt:number
}
export interface ExtensionPromptInjection {
key:string
value:string
position:number
depth:number
role:MessageRole
}
export interface SummarizeConfig {
enabled:boolean
autoEveryTurns:number
position:number
depth:number
role:MessageRole
maxSummaryChars:number
promptTemplate:string
injectionTemplate:string
}
export interface VectorStorageConfig {
enabled:boolean
topK:number
minScore:number
protectRecentMessages:number
queryMessages:number
depth:number
role:MessageRole
injectionTemplate:string
}
export interface TranslateConfig {
enabled:boolean
autoTranslateIncoming:boolean
autoTranslateOutgoing:boolean
targetLanguage:string
outgoingLanguage:string
showBilingual:boolean
promptTemplate:string
}
export interface ImageCaptionConfig {
enabled:boolean
preferNativeVision:boolean
captionPrompt:string
}
export interface TtsConfig {
enabled:boolean
engineType:TtsEngineType
autoSpeakAi:boolean
dialogueOnly:boolean
speechRate:number
pitch:number
openAiBaseUrl:string
encryptedApiKey:string|null
openAiModel:string
openAiVoice:string
}
export interface MemoryEntry {
id:string
chatId:string
text:string
}
export interface CharacterCollection {
id:string
name:string
sortOrder:number
}
export interface ChatVariable {
chatId:string
key:string
value:string
}
export interface PreferencesState {
ready:boolean
expert:boolean
theme:number
fontSize:number
lineHeightMultiplier:number
paragraphCompact:boolean
cardOpacity:number
cardBorderVisible:boolean
cardRadiusDp:number
bgDim:number
bgBlurDp:number
useAvatarAsFallbackBg:boolean
globalBgPath:string|null
defaultBgPreset:number
autoOptionsEnabled:boolean
autoOptionsCount:number
autoOptionsStyle:string
autoOptionsCustomPrompt:string
autoOptionsMaxChars:number
autoOptionsDirectiveIds:string[]
allowFrontendExternalCdn:boolean
fontPath:string|null
notificationAsked:boolean
openingCurtain:boolean
rightDockExpanded:boolean
enablePublicFlux:boolean
imageProfiles:Array<ImageProviderProfile>
installedExtensions:Array<InstalledExtension>
extensionSettingsJson:string
summarizeConfig:SummarizeConfig
vectorConfig:VectorStorageConfig
translateConfig:TranslateConfig
captionConfig:ImageCaptionConfig
ttsConfig:TtsConfig
expressionsEnabled:boolean
checkExtensionUpdates:boolean
uiSchemaVersion:number
syncDeviceId:string
syncDeviceName:string
syncServerEnabled:boolean
syncPort:number
ctrlEnter:boolean
autoCheckAppUpdates:boolean
ignoredUpdateVersion:string
lastUpdateCheckAt:number
lastNotifiedUpdateVersion:string
}
export interface Library {
cards: CharacterCard[]
collections: CharacterCollection[]
chats: ChatSession[]
nodes: MessageNode[]
bookmarks: BranchBookmark[]
profiles: ConnectionProfile[]
presets: PromptPreset[]
books: Lorebook[]
scripts: RegexScript[]
personas: Persona[]
replies: QuickReply[]
variables: ChatVariable[]
memories: MemoryEntry[]
snapshots: ConfigSnapshot[]
}
