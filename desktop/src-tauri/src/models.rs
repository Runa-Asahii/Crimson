use serde::{Serialize,Deserialize};
use std::collections::BTreeMap;
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum ReadingMode{#[default]#[serde(rename="IMMERSIVE")]Immersive,#[serde(rename="THEATER")]Theater,#[serde(rename="CLASSIC_IM")]ClassicIm}
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum MessageRole{#[default]#[serde(rename="SYSTEM")]System,#[serde(rename="USER")]User,#[serde(rename="ASSISTANT")]Assistant}
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum ProviderType{#[default]#[serde(rename="OPENAI_COMPAT")]OpenaiCompat,#[serde(rename="CLAUDE")]Claude,#[serde(rename="GEMINI")]Gemini,#[serde(rename="OLLAMA")]Ollama,#[serde(rename="KOBOLD_CPP")]KoboldCpp,#[serde(rename="TEXT_GEN_WEBUI")]TextGenWebui}
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum CompletionMode{#[default]#[serde(rename="CHAT")]Chat,#[serde(rename="TEXT_INSTRUCT")]TextInstruct}
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum PromptPostProcessing{#[default]#[serde(rename="NONE")]None,#[serde(rename="MERGE_CONSECUTIVE")]MergeConsecutive,#[serde(rename="SEMI_STRICT")]SemiStrict,#[serde(rename="STRICT")]Strict,#[serde(rename="SINGLE_USER")]SingleUser}
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum PromptBlockMarker{#[default]#[serde(rename="NONE")]None,#[serde(rename="MAIN")]Main,#[serde(rename="WORLD_INFO_BEFORE")]WorldInfoBefore,#[serde(rename="PERSONA")]Persona,#[serde(rename="CHAR_DESCRIPTION")]CharDescription,#[serde(rename="CHAR_PERSONALITY")]CharPersonality,#[serde(rename="SCENARIO")]Scenario,#[serde(rename="WORLD_INFO_AFTER")]WorldInfoAfter,#[serde(rename="DIALOGUE_EXAMPLES")]DialogueExamples,#[serde(rename="CHAT_HISTORY")]ChatHistory,#[serde(rename="NSFW_AUXILIARY")]NsfwAuxiliary,#[serde(rename="POST_HISTORY")]PostHistory}
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum InjectionPosition{#[default]#[serde(rename="RELATIVE")]Relative,#[serde(rename="IN_CHAT_DEPTH")]InChatDepth}
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum SelectiveLogic{#[default]#[serde(rename="AND_ANY")]AndAny,#[serde(rename="NOT_ALL")]NotAll,#[serde(rename="NOT_ANY")]NotAny,#[serde(rename="AND_ALL")]AndAll}
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum LorePosition{#[default]#[serde(rename="BEFORE_CHAR")]BeforeChar,#[serde(rename="AFTER_CHAR")]AfterChar,#[serde(rename="BEFORE_AN")]BeforeAn,#[serde(rename="AFTER_AN")]AfterAn,#[serde(rename="AT_DEPTH")]AtDepth,#[serde(rename="BEFORE_EM")]BeforeEm,#[serde(rename="AFTER_EM")]AfterEm}
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum RegexPlacement{#[default]#[serde(rename="USER_INPUT")]UserInput,#[serde(rename="AI_OUTPUT")]AiOutput,#[serde(rename="WORLD_INFO")]WorldInfo,#[serde(rename="REASONING")]Reasoning}
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum ImageProviderType{#[default]#[serde(rename="AUTO_REUSE_CHAT")]AutoReuseChat,#[serde(rename="PUBLIC_FLUX")]PublicFlux,#[serde(rename="OPENAI_IMAGES")]OpenaiImages,#[serde(rename="SD_WEBUI")]SdWebui,#[serde(rename="COMFY_UI")]ComfyUi}
# [derive(Debug,Clone,Copy,Default,Serialize,Deserialize,PartialEq,Eq)]
#[serde(rename_all="SCREAMING_SNAKE_CASE")]
pub enum TtsEngineType{#[default]#[serde(rename="ANDROID_OFFLINE")]AndroidOffline,#[serde(rename="OPENAI_COMPAT")]OpenaiCompat}
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct CharacterCard{
# [serde(rename="id")] pub id:String,
# [serde(rename="specVersion")] pub spec_version:i32,
# [serde(rename="name")] pub name:String,
# [serde(rename="description")] pub description:String,
# [serde(rename="personality")] pub personality:String,
# [serde(rename="scenario")] pub scenario:String,
# [serde(rename="firstMessage")] pub first_message:String,
# [serde(rename="alternateGreetings")] pub alternate_greetings:Vec<String>,
# [serde(rename="greetingTitles")] pub greeting_titles:BTreeMap<String,String>,
# [serde(rename="mesExample")] pub mes_example:String,
# [serde(rename="systemPrompt")] pub system_prompt:String,
# [serde(rename="postHistoryInstructions")] pub post_history_instructions:String,
# [serde(rename="depthPrompt")] pub depth_prompt:String,
# [serde(rename="depthPromptDepth")] pub depth_prompt_depth:i32,
# [serde(rename="depthPromptRole")] pub depth_prompt_role:MessageRole,
# [serde(rename="creatorNotes")] pub creator_notes:String,
# [serde(rename="creator")] pub creator:String,
# [serde(rename="characterVersion")] pub character_version:String,
# [serde(rename="tags")] pub tags:Vec<String>,
# [serde(rename="groupOnlyGreetings")] pub group_only_greetings:Vec<String>,
# [serde(rename="avatarPath")] pub avatar_path:Option<String>,
# [serde(rename="chatBackgroundPath")] pub chat_background_path:Option<String>,
# [serde(rename="coverStyle")] pub cover_style:i32,
# [serde(rename="assets")] pub assets:Vec<CharacterAsset>,
# [serde(rename="embeddedLorebookId")] pub embedded_lorebook_id:Option<String>,
# [serde(rename="linkedLorebookIds")] pub linked_lorebook_ids:Vec<String>,
# [serde(rename="defaultReadingMode")] pub default_reading_mode:ReadingMode,
# [serde(rename="defaultConnectionId")] pub default_connection_id:Option<String>,
# [serde(rename="defaultPresetId")] pub default_preset_id:Option<String>,
# [serde(rename="defaultPersonaId")] pub default_persona_id:Option<String>,
# [serde(rename="isFavorite")] pub is_favorite:bool,
# [serde(rename="collectionIds")] pub collection_ids:Vec<String>,
# [serde(rename="rawExtensionsJson")] pub raw_extensions_json:String,
# [serde(rename="createdAt")] pub created_at:i64,
# [serde(rename="updatedAt")] pub updated_at:i64,
# [serde(rename="deletedAt")] pub deleted_at:Option<i64>,
}
impl Default for CharacterCard { fn default()->Self { Self{id:Default::default(),
spec_version:2,
name:Default::default(),
description:"".into(),
personality:"".into(),
scenario:"".into(),
first_message:"".into(),
alternate_greetings:Default::default(),
greeting_titles:Default::default(),
mes_example:"".into(),
system_prompt:"".into(),
post_history_instructions:"".into(),
depth_prompt:"".into(),
depth_prompt_depth:4,
depth_prompt_role:MessageRole::System,
creator_notes:"".into(),
creator:"".into(),
character_version:"1.0".into(),
tags:Default::default(),
group_only_greetings:Default::default(),
avatar_path:Default::default(),
chat_background_path:Default::default(),
cover_style:0,
assets:Default::default(),
embedded_lorebook_id:Default::default(),
linked_lorebook_ids:Default::default(),
default_reading_mode:ReadingMode::Immersive,
default_connection_id:Default::default(),
default_preset_id:Default::default(),
default_persona_id:Default::default(),
is_favorite:false,
collection_ids:Default::default(),
raw_extensions_json:"{}".into(),
created_at:Default::default(),
updated_at:Default::default(),
deleted_at:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct CharacterAsset{
# [serde(rename="type")] pub r#type:String,
# [serde(rename="name")] pub name:String,
# [serde(rename="ext")] pub ext:String,
# [serde(rename="localPath")] pub local_path:String,
}
impl Default for CharacterAsset { fn default()->Self { Self{r#type:Default::default(),
name:Default::default(),
ext:Default::default(),
local_path:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct MessageNode{
# [serde(rename="id")] pub id:String,
# [serde(rename="chatId")] pub chat_id:String,
# [serde(rename="parentId")] pub parent_id:Option<String>,
# [serde(rename="siblingOrder")] pub sibling_order:i32,
# [serde(rename="role")] pub role:MessageRole,
# [serde(rename="speakerName")] pub speaker_name:String,
# [serde(rename="speakerCharacterId")] pub speaker_character_id:Option<String>,
# [serde(rename="content")] pub content:String,
# [serde(rename="reasoningContent")] pub reasoning_content:Option<String>,
# [serde(rename="reasoningDurationMs")] pub reasoning_duration_ms:Option<i64>,
# [serde(rename="isHidden")] pub is_hidden:bool,
# [serde(rename="imagePaths")] pub image_paths:Vec<String>,
# [serde(rename="inspectionJson")] pub inspection_json:Option<String>,
# [serde(rename="rawLine")] pub raw_line:String,
# [serde(rename="tokenCount")] pub token_count:i32,
# [serde(rename="modelName")] pub model_name:Option<String>,
# [serde(rename="generationTimeMs")] pub generation_time_ms:Option<i64>,
# [serde(rename="createdAt")] pub created_at:i64,
# [serde(rename="updatedAt")] pub updated_at:i64,
# [serde(rename="deletedAt")] pub deleted_at:Option<i64>,
}
impl Default for MessageNode { fn default()->Self { Self{id:Default::default(),
chat_id:Default::default(),
parent_id:Default::default(),
sibling_order:0,
role:Default::default(),
speaker_name:Default::default(),
speaker_character_id:Default::default(),
content:Default::default(),
reasoning_content:Default::default(),
reasoning_duration_ms:Default::default(),
is_hidden:false,
image_paths:Default::default(),
inspection_json:Default::default(),
raw_line:"{}".into(),
token_count:0,
model_name:Default::default(),
generation_time_ms:Default::default(),
created_at:Default::default(),
updated_at:Default::default(),
deleted_at:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct ChatSession{
# [serde(rename="id")] pub id:String,
# [serde(rename="characterId")] pub character_id:String,
# [serde(rename="rawMetadata")] pub raw_metadata:String,
# [serde(rename="groupId")] pub group_id:Option<String>,
# [serde(rename="title")] pub title:String,
# [serde(rename="activeLeafNodeId")] pub active_leaf_node_id:Option<String>,
# [serde(rename="activePersonaId")] pub active_persona_id:Option<String>,
# [serde(rename="activePresetId")] pub active_preset_id:Option<String>,
# [serde(rename="activeConnectionId")] pub active_connection_id:Option<String>,
# [serde(rename="linkedLorebookIds")] pub linked_lorebook_ids:Vec<String>,
# [serde(rename="authorNote")] pub author_note:String,
# [serde(rename="authorNoteDepth")] pub author_note_depth:i32,
# [serde(rename="authorNoteFrequency")] pub author_note_frequency:i32,
# [serde(rename="authorNoteRole")] pub author_note_role:MessageRole,
# [serde(rename="loreState")] pub lore_state:BTreeMap<String,i32>,
# [serde(rename="draftText")] pub draft_text:String,
# [serde(rename="autoOptionsOverride")] pub auto_options_override:Option<bool>,
# [serde(rename="summaryText")] pub summary_text:String,
# [serde(rename="summaryUpToCount")] pub summary_up_to_count:i32,
# [serde(rename="translations")] pub translations:BTreeMap<String,String>,
# [serde(rename="vectorExtraDocs")] pub vector_extra_docs:Vec<String>,
# [serde(rename="isPinned")] pub is_pinned:bool,
# [serde(rename="createdAt")] pub created_at:i64,
# [serde(rename="updatedAt")] pub updated_at:i64,
# [serde(rename="deletedAt")] pub deleted_at:Option<i64>,
}
impl Default for ChatSession { fn default()->Self { Self{id:Default::default(),
character_id:Default::default(),
raw_metadata:"{}".into(),
group_id:Default::default(),
title:Default::default(),
active_leaf_node_id:Default::default(),
active_persona_id:Default::default(),
active_preset_id:Default::default(),
active_connection_id:Default::default(),
linked_lorebook_ids:Default::default(),
author_note:"".into(),
author_note_depth:4,
author_note_frequency:1,
author_note_role:MessageRole::System,
lore_state:Default::default(),
draft_text:"".into(),
auto_options_override:Default::default(),
summary_text:"".into(),
summary_up_to_count:0,
translations:Default::default(),
vector_extra_docs:Default::default(),
is_pinned:false,
created_at:Default::default(),
updated_at:Default::default(),
deleted_at:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct BranchBookmark{
# [serde(rename="id")] pub id:String,
# [serde(rename="chatId")] pub chat_id:String,
# [serde(rename="leafNodeId")] pub leaf_node_id:String,
# [serde(rename="title")] pub title:String,
# [serde(rename="createdAt")] pub created_at:i64,
}
impl Default for BranchBookmark { fn default()->Self { Self{id:Default::default(),
chat_id:Default::default(),
leaf_node_id:Default::default(),
title:Default::default(),
created_at:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct ConnectionProfile{
# [serde(rename="id")] pub id:String,
# [serde(rename="name")] pub name:String,
# [serde(rename="providerType")] pub provider_type:ProviderType,
# [serde(rename="baseUrl")] pub base_url:String,
# [serde(rename="encryptedApiKey")] pub encrypted_api_key:Option<String>,
# [serde(rename="modelId")] pub model_id:String,
# [serde(rename="completionMode")] pub completion_mode:CompletionMode,
# [serde(rename="instructTemplateId")] pub instruct_template_id:String,
# [serde(rename="allowInsecurePublicHttp")] pub allow_insecure_public_http:bool,
# [serde(rename="extraHeaders")] pub extra_headers:BTreeMap<String,String>,
# [serde(rename="extraBodyJson")] pub extra_body_json:String,
# [serde(rename="geminiSafetyOff")] pub gemini_safety_off:bool,
# [serde(rename="connectTimeoutSec")] pub connect_timeout_sec:i32,
# [serde(rename="firstTokenTimeoutSec")] pub first_token_timeout_sec:i32,
# [serde(rename="streamIdleTimeoutSec")] pub stream_idle_timeout_sec:i32,
# [serde(rename="lastLatencyMs")] pub last_latency_ms:Option<i32>,
# [serde(rename="isDefault")] pub is_default:bool,
# [serde(rename="disabledParameters")] pub disabled_parameters:Vec<String>,
# [serde(rename="localExtensions")] pub local_extensions:bool,
# [serde(rename="isCopilotDefault")] pub is_copilot_default:bool,
# [serde(rename="createdAt")] pub created_at:i64,
# [serde(rename="updatedAt")] pub updated_at:i64,
}
impl Default for ConnectionProfile { fn default()->Self { Self{id:Default::default(),
name:Default::default(),
provider_type:Default::default(),
base_url:Default::default(),
encrypted_api_key:Default::default(),
model_id:"".into(),
completion_mode:CompletionMode::Chat,
instruct_template_id:"chatml".into(),
allow_insecure_public_http:false,
extra_headers:Default::default(),
extra_body_json:"{}".into(),
gemini_safety_off:true,
connect_timeout_sec:8,
first_token_timeout_sec:120,
stream_idle_timeout_sec:60,
last_latency_ms:Default::default(),
is_default:false,
disabled_parameters:Default::default(),
local_extensions:false,
is_copilot_default:false,
created_at:Default::default(),
updated_at:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct GenerationSettings{
# [serde(rename="maxContextTokens")] pub max_context_tokens:i32,
# [serde(rename="maxResponseTokens")] pub max_response_tokens:i32,
# [serde(rename="temperature")] pub temperature:f64,
# [serde(rename="topP")] pub top_p:f64,
# [serde(rename="topK")] pub top_k:i32,
# [serde(rename="minP")] pub min_p:f64,
# [serde(rename="typicalP")] pub typical_p:f64,
# [serde(rename="tfsZ")] pub tfs_z:f64,
# [serde(rename="repetitionPenalty")] pub repetition_penalty:f64,
# [serde(rename="frequencyPenalty")] pub frequency_penalty:f64,
# [serde(rename="presencePenalty")] pub presence_penalty:f64,
# [serde(rename="dryMultiplier")] pub dry_multiplier:f64,
# [serde(rename="dryBase")] pub dry_base:f64,
# [serde(rename="dryAllowedLength")] pub dry_allowed_length:i32,
# [serde(rename="xtcProbability")] pub xtc_probability:f64,
# [serde(rename="xtcThreshold")] pub xtc_threshold:f64,
# [serde(rename="mirostatMode")] pub mirostat_mode:i32,
# [serde(rename="mirostatTau")] pub mirostat_tau:f64,
# [serde(rename="mirostatEta")] pub mirostat_eta:f64,
# [serde(rename="seed")] pub seed:i64,
# [serde(rename="stopStrings")] pub stop_strings:Vec<String>,
# [serde(rename="stream")] pub stream:bool,
# [serde(rename="assistantPrefill")] pub assistant_prefill:String,
# [serde(rename="enableThinking")] pub enable_thinking:bool,
# [serde(rename="thinkingBudgetTokens")] pub thinking_budget_tokens:i32,
# [serde(rename="postProcessing")] pub post_processing:PromptPostProcessing,
# [serde(rename="enableOptionsHintInjection")] pub enable_options_hint_injection:bool,
}
impl Default for GenerationSettings { fn default()->Self { Self{max_context_tokens:32768,
max_response_tokens:4096,
temperature:0.85,
top_p:0.92,
top_k:0,
min_p:0.05,
typical_p:1.0,
tfs_z:1.0,
repetition_penalty:1.08,
frequency_penalty:0.0,
presence_penalty:0.0,
dry_multiplier:0.0,
dry_base:1.75,
dry_allowed_length:2,
xtc_probability:0.0,
xtc_threshold:0.1,
mirostat_mode:0,
mirostat_tau:5.0,
mirostat_eta:0.1,
seed:-1,
stop_strings:Default::default(),
stream:true,
assistant_prefill:"".into(),
enable_thinking:false,
thinking_budget_tokens:2048,
post_processing:PromptPostProcessing::SemiStrict,
enable_options_hint_injection:false,
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct PromptBlock{
# [serde(rename="identifier")] pub identifier:String,
# [serde(rename="name")] pub name:String,
# [serde(rename="role")] pub role:MessageRole,
# [serde(rename="content")] pub content:String,
# [serde(rename="enabled")] pub enabled:bool,
# [serde(rename="marker")] pub marker:PromptBlockMarker,
# [serde(rename="injectionPosition")] pub injection_position:InjectionPosition,
# [serde(rename="injectionDepth")] pub injection_depth:i32,
# [serde(rename="forbidOverrides")] pub forbid_overrides:bool,
}
impl Default for PromptBlock { fn default()->Self { Self{identifier:Default::default(),
name:Default::default(),
role:MessageRole::System,
content:"".into(),
enabled:true,
marker:PromptBlockMarker::None,
injection_position:InjectionPosition::Relative,
injection_depth:4,
forbid_overrides:false,
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct PromptPreset{
# [serde(rename="id")] pub id:String,
# [serde(rename="name")] pub name:String,
# [serde(rename="blocks")] pub blocks:Vec<PromptBlock>,
# [serde(rename="generationSettings")] pub generation_settings:GenerationSettings,
# [serde(rename="rawExtensionsJson")] pub raw_extensions_json:String,
# [serde(rename="isDefault")] pub is_default:bool,
# [serde(rename="updatedAt")] pub updated_at:i64,
}
impl Default for PromptPreset { fn default()->Self { Self{id:Default::default(),
name:Default::default(),
blocks:Default::default(),
generation_settings:Default::default(),
raw_extensions_json:"{}".into(),
is_default:false,
updated_at:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct LoreEntry{
# [serde(rename="uid")] pub uid:i32,
# [serde(rename="keys")] pub keys:Vec<String>,
# [serde(rename="secondaryKeys")] pub secondary_keys:Vec<String>,
# [serde(rename="selective")] pub selective:bool,
# [serde(rename="selectiveLogic")] pub selective_logic:SelectiveLogic,
# [serde(rename="comment")] pub comment:String,
# [serde(rename="content")] pub content:String,
# [serde(rename="enabled")] pub enabled:bool,
# [serde(rename="constant")] pub constant:bool,
# [serde(rename="useRegex")] pub use_regex:bool,
# [serde(rename="caseSensitive")] pub case_sensitive:bool,
# [serde(rename="matchWholeWords")] pub match_whole_words:bool,
# [serde(rename="order")] pub order:i32,
# [serde(rename="position")] pub position:LorePosition,
# [serde(rename="depth")] pub depth:i32,
# [serde(rename="role")] pub role:MessageRole,
# [serde(rename="probability")] pub probability:i32,
# [serde(rename="scanDepth")] pub scan_depth:Option<i32>,
# [serde(rename="excludeRecursion")] pub exclude_recursion:bool,
# [serde(rename="preventRecursion")] pub prevent_recursion:bool,
# [serde(rename="sticky")] pub sticky:i32,
# [serde(rename="cooldown")] pub cooldown:i32,
# [serde(rename="delay")] pub delay:i32,
}
impl Default for LoreEntry { fn default()->Self { Self{uid:Default::default(),
keys:Default::default(),
secondary_keys:Default::default(),
selective:false,
selective_logic:SelectiveLogic::AndAny,
comment:"".into(),
content:"".into(),
enabled:true,
constant:false,
use_regex:false,
case_sensitive:false,
match_whole_words:false,
order:100,
position:LorePosition::BeforeChar,
depth:4,
role:MessageRole::System,
probability:100,
scan_depth:Default::default(),
exclude_recursion:false,
prevent_recursion:false,
sticky:0,
cooldown:0,
delay:0,
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct Lorebook{
# [serde(rename="id")] pub id:String,
# [serde(rename="name")] pub name:String,
# [serde(rename="description")] pub description:String,
# [serde(rename="scanDepth")] pub scan_depth:i32,
# [serde(rename="tokenBudget")] pub token_budget:i32,
# [serde(rename="recursiveScanning")] pub recursive_scanning:bool,
# [serde(rename="maxRecursionSteps")] pub max_recursion_steps:i32,
# [serde(rename="isGlobal")] pub is_global:bool,
# [serde(rename="entries")] pub entries:Vec<LoreEntry>,
# [serde(rename="rawExtensionsJson")] pub raw_extensions_json:String,
# [serde(rename="updatedAt")] pub updated_at:i64,
}
impl Default for Lorebook { fn default()->Self { Self{id:Default::default(),
name:Default::default(),
description:"".into(),
scan_depth:4,
token_budget:2048,
recursive_scanning:true,
max_recursion_steps:3,
is_global:false,
entries:Default::default(),
raw_extensions_json:"{}".into(),
updated_at:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct RegexScript{
# [serde(rename="id")] pub id:String,
# [serde(rename="scriptName")] pub script_name:String,
# [serde(rename="findRegex")] pub find_regex:String,
# [serde(rename="replaceString")] pub replace_string:String,
# [serde(rename="placement")] pub placement:Vec<RegexPlacement>,
# [serde(rename="disabled")] pub disabled:bool,
# [serde(rename="markdownOnly")] pub markdown_only:bool,
# [serde(rename="promptOnly")] pub prompt_only:bool,
# [serde(rename="minDepth")] pub min_depth:Option<i32>,
# [serde(rename="maxDepth")] pub max_depth:Option<i32>,
# [serde(rename="scopedCharacterId")] pub scoped_character_id:Option<String>,
# [serde(rename="order")] pub order:i32,
# [serde(rename="trimStrings")] pub trim_strings:Vec<String>,
# [serde(rename="substituteRegex")] pub substitute_regex:i32,
# [serde(rename="rawExtensionsJson")] pub raw_extensions_json:String,
}
impl Default for RegexScript { fn default()->Self { Self{id:Default::default(),
script_name:Default::default(),
find_regex:Default::default(),
replace_string:Default::default(),
placement:vec![RegexPlacement::AiOutput],
disabled:false,
markdown_only:true,
prompt_only:false,
min_depth:Default::default(),
max_depth:Default::default(),
scoped_character_id:Default::default(),
order:0,
trim_strings:Default::default(),
substitute_regex:0,
raw_extensions_json:"{}".into(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct Persona{
# [serde(rename="id")] pub id:String,
# [serde(rename="name")] pub name:String,
# [serde(rename="description")] pub description:String,
# [serde(rename="avatarPath")] pub avatar_path:Option<String>,
# [serde(rename="isDefault")] pub is_default:bool,
# [serde(rename="updatedAt")] pub updated_at:i64,
}
impl Default for Persona { fn default()->Self { Self{id:Default::default(),
name:Default::default(),
description:"".into(),
avatar_path:Default::default(),
is_default:false,
updated_at:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct QuickReply{
# [serde(rename="id")] pub id:String,
# [serde(rename="label")] pub label:String,
# [serde(rename="promptText")] pub prompt_text:String,
# [serde(rename="autoSend")] pub auto_send:bool,
# [serde(rename="order")] pub order:i32,
}
impl Default for QuickReply { fn default()->Self { Self{id:Default::default(),
label:Default::default(),
prompt_text:Default::default(),
auto_send:true,
order:0,
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct ConfigSnapshot{
# [serde(rename="id")] pub id:String,
# [serde(rename="targetType")] pub target_type:String,
# [serde(rename="targetId")] pub target_id:String,
# [serde(rename="summary")] pub summary:String,
# [serde(rename="payloadJson")] pub payload_json:String,
# [serde(rename="createdAt")] pub created_at:i64,
}
impl Default for ConfigSnapshot { fn default()->Self { Self{id:Default::default(),
target_type:Default::default(),
target_id:Default::default(),
summary:Default::default(),
payload_json:Default::default(),
created_at:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct ImageProviderProfile{
# [serde(rename="id")] pub id:String,
# [serde(rename="name")] pub name:String,
# [serde(rename="type")] pub r#type:ImageProviderType,
# [serde(rename="baseUrl")] pub base_url:String,
# [serde(rename="encryptedApiKey")] pub encrypted_api_key:Option<String>,
# [serde(rename="modelId")] pub model_id:String,
# [serde(rename="negativePrompt")] pub negative_prompt:String,
# [serde(rename="steps")] pub steps:i32,
# [serde(rename="cfgScale")] pub cfg_scale:f64,
# [serde(rename="comfyWorkflowJson")] pub comfy_workflow_json:String,
# [serde(rename="allowInsecurePublicHttp")] pub allow_insecure_public_http:bool,
# [serde(rename="isDefault")] pub is_default:bool,
}
impl Default for ImageProviderProfile { fn default()->Self { Self{id:Default::default(),
name:Default::default(),
r#type:Default::default(),
base_url:"".into(),
encrypted_api_key:Default::default(),
model_id:"".into(),
negative_prompt:"lowres, bad anatomy, bad hands, blurry, text, watermark, signature".into(),
steps:24,
cfg_scale:6.5,
comfy_workflow_json:"".into(),
allow_insecure_public_http:false,
is_default:false,
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct InstalledExtension{
# [serde(rename="id")] pub id:String,
# [serde(rename="displayName")] pub display_name:String,
# [serde(rename="sourceUrl")] pub source_url:String,
# [serde(rename="branch")] pub branch:String,
# [serde(rename="version")] pub version:String,
# [serde(rename="author")] pub author:String,
# [serde(rename="homePage")] pub home_page:String,
# [serde(rename="jsEntry")] pub js_entry:String,
# [serde(rename="cssEntry")] pub css_entry:String,
# [serde(rename="loadingOrder")] pub loading_order:i32,
# [serde(rename="enabled")] pub enabled:bool,
# [serde(rename="installForAll")] pub install_for_all:bool,
# [serde(rename="localDir")] pub local_dir:String,
# [serde(rename="settingsJson")] pub settings_json:String,
# [serde(rename="installedAt")] pub installed_at:i64,
# [serde(rename="updatedAt")] pub updated_at:i64,
}
impl Default for InstalledExtension { fn default()->Self { Self{id:Default::default(),
display_name:Default::default(),
source_url:"".into(),
branch:"".into(),
version:"".into(),
author:"".into(),
home_page:"".into(),
js_entry:"".into(),
css_entry:"".into(),
loading_order:100,
enabled:true,
install_for_all:true,
local_dir:"".into(),
settings_json:"{}".into(),
installed_at:0,
updated_at:0,
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct ExtensionPromptInjection{
# [serde(rename="key")] pub key:String,
# [serde(rename="value")] pub value:String,
# [serde(rename="position")] pub position:i32,
# [serde(rename="depth")] pub depth:i32,
# [serde(rename="role")] pub role:MessageRole,
}
impl Default for ExtensionPromptInjection { fn default()->Self { Self{key:Default::default(),
value:Default::default(),
position:1,
depth:4,
role:MessageRole::System,
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct SummarizeConfig{
# [serde(rename="enabled")] pub enabled:bool,
# [serde(rename="autoEveryTurns")] pub auto_every_turns:i32,
# [serde(rename="position")] pub position:i32,
# [serde(rename="depth")] pub depth:i32,
# [serde(rename="role")] pub role:MessageRole,
# [serde(rename="maxSummaryChars")] pub max_summary_chars:i32,
# [serde(rename="promptTemplate")] pub prompt_template:String,
# [serde(rename="injectionTemplate")] pub injection_template:String,
}
impl Default for SummarizeConfig { fn default()->Self { Self{enabled:true,
auto_every_turns:0,
position:1,
depth:4,
role:MessageRole::System,
max_summary_chars:500,
prompt_template:"请用简洁客观的中文总结以上剧情的关键进展、人物关系变化、重要承诺与当前所处场景（控制在 {{max}} 字以内），保留核心事实，不要虚构。".into(),
injection_template:"[前情剧情总结]\n{{summary}}".into(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct VectorStorageConfig{
# [serde(rename="enabled")] pub enabled:bool,
# [serde(rename="topK")] pub top_k:i32,
# [serde(rename="minScore")] pub min_score:f64,
# [serde(rename="protectRecentMessages")] pub protect_recent_messages:i32,
# [serde(rename="queryMessages")] pub query_messages:i32,
# [serde(rename="depth")] pub depth:i32,
# [serde(rename="role")] pub role:MessageRole,
# [serde(rename="injectionTemplate")] pub injection_template:String,
}
impl Default for VectorStorageConfig { fn default()->Self { Self{enabled:false,
top_k:3,
min_score:0.12,
protect_recent_messages:6,
query_messages:2,
depth:3,
role:MessageRole::System,
injection_template:"[相关历史记忆召回]\n{{text}}".into(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct TranslateConfig{
# [serde(rename="enabled")] pub enabled:bool,
# [serde(rename="autoTranslateIncoming")] pub auto_translate_incoming:bool,
# [serde(rename="autoTranslateOutgoing")] pub auto_translate_outgoing:bool,
# [serde(rename="targetLanguage")] pub target_language:String,
# [serde(rename="outgoingLanguage")] pub outgoing_language:String,
# [serde(rename="showBilingual")] pub show_bilingual:bool,
# [serde(rename="promptTemplate")] pub prompt_template:String,
}
impl Default for TranslateConfig { fn default()->Self { Self{enabled:false,
auto_translate_incoming:false,
auto_translate_outgoing:false,
target_language:"简体中文".into(),
outgoing_language:"English".into(),
show_bilingual:true,
prompt_template:"请将以下内容自然准确地翻译为{{lang}}，保留人物语气、动作描写格式与标点，只输出译文不要解释：\n{{text}}".into(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct ImageCaptionConfig{
# [serde(rename="enabled")] pub enabled:bool,
# [serde(rename="preferNativeVision")] pub prefer_native_vision:bool,
# [serde(rename="captionPrompt")] pub caption_prompt:String,
}
impl Default for ImageCaptionConfig { fn default()->Self { Self{enabled:true,
prefer_native_vision:true,
caption_prompt:"请用简洁的中文描述这张图片的画面内容、人物外观、表情、动作和环境氛围（120字以内）。".into(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct TtsConfig{
# [serde(rename="enabled")] pub enabled:bool,
# [serde(rename="engineType")] pub engine_type:TtsEngineType,
# [serde(rename="autoSpeakAi")] pub auto_speak_ai:bool,
# [serde(rename="dialogueOnly")] pub dialogue_only:bool,
# [serde(rename="speechRate")] pub speech_rate:f32,
# [serde(rename="pitch")] pub pitch:f32,
# [serde(rename="openAiBaseUrl")] pub open_ai_base_url:String,
# [serde(rename="encryptedApiKey")] pub encrypted_api_key:Option<String>,
# [serde(rename="openAiModel")] pub open_ai_model:String,
# [serde(rename="openAiVoice")] pub open_ai_voice:String,
}
impl Default for TtsConfig { fn default()->Self { Self{enabled:false,
engine_type:TtsEngineType::AndroidOffline,
auto_speak_ai:false,
dialogue_only:false,
speech_rate:1.0,
pitch:1.0,
open_ai_base_url:"https://api.openai.com/v1".into(),
encrypted_api_key:Default::default(),
open_ai_model:"tts-1".into(),
open_ai_voice:"alloy".into(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct MemoryEntry{
# [serde(rename="id")] pub id:String,
# [serde(rename="chatId")] pub chat_id:String,
# [serde(rename="text")] pub text:String,
}
impl Default for MemoryEntry { fn default()->Self { Self{id:Default::default(),
chat_id:Default::default(),
text:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct CharacterCollection{
# [serde(rename="id")] pub id:String,
# [serde(rename="name")] pub name:String,
# [serde(rename="sortOrder")] pub sort_order:i32,
}
impl Default for CharacterCollection { fn default()->Self { Self{id:Default::default(),
name:Default::default(),
sort_order:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct ChatVariable{
# [serde(rename="chatId")] pub chat_id:String,
# [serde(rename="key")] pub key:String,
# [serde(rename="value")] pub value:String,
}
impl Default for ChatVariable { fn default()->Self { Self{chat_id:Default::default(),
key:Default::default(),
value:Default::default(),
} } }
# [derive(Debug,Clone,Serialize,Deserialize)]
#[serde(default,rename_all="camelCase")]
pub struct PreferencesState{
# [serde(rename="ready")] pub ready:bool,
# [serde(rename="expert")] pub expert:bool,
# [serde(rename="theme")] pub theme:i32,
# [serde(rename="fontSize")] pub font_size:f32,
# [serde(rename="lineHeightMultiplier")] pub line_height_multiplier:f32,
# [serde(rename="paragraphCompact")] pub paragraph_compact:bool,
# [serde(rename="cardOpacity")] pub card_opacity:f32,
# [serde(rename="cardBorderVisible")] pub card_border_visible:bool,
# [serde(rename="cardRadiusDp")] pub card_radius_dp:i32,
# [serde(rename="bgDim")] pub bg_dim:f32,
# [serde(rename="bgBlurDp")] pub bg_blur_dp:i32,
# [serde(rename="useAvatarAsFallbackBg")] pub use_avatar_as_fallback_bg:bool,
# [serde(rename="globalBgPath")] pub global_bg_path:Option<String>,
# [serde(rename="defaultBgPreset")] pub default_bg_preset:i32,
# [serde(rename="autoOptionsEnabled")] pub auto_options_enabled:bool,
# [serde(rename="autoOptionsCount")] pub auto_options_count:i32,
#[serde(default="default_auto_options_style",rename="autoOptionsStyle")] pub auto_options_style:String,
#[serde(default,rename="autoOptionsCustomPrompt")] pub auto_options_custom_prompt:String,
#[serde(default="default_auto_options_max_chars",rename="autoOptionsMaxChars")] pub auto_options_max_chars:i32,
#[serde(default,rename="autoOptionsDirectiveIds")] pub auto_options_directive_ids:Vec<String>,
# [serde(rename="allowFrontendExternalCdn")] pub allow_frontend_external_cdn:bool,
# [serde(rename="fontPath")] pub font_path:Option<String>,
# [serde(rename="notificationAsked")] pub notification_asked:bool,
# [serde(rename="openingCurtain")] pub opening_curtain:bool,
# [serde(rename="rightDockExpanded")] pub right_dock_expanded:bool,
# [serde(rename="enablePublicFlux")] pub enable_public_flux:bool,
# [serde(rename="imageProfiles")] pub image_profiles:Vec<ImageProviderProfile>,
# [serde(rename="installedExtensions")] pub installed_extensions:Vec<InstalledExtension>,
# [serde(rename="extensionSettingsJson")] pub extension_settings_json:String,
# [serde(rename="summarizeConfig")] pub summarize_config:SummarizeConfig,
# [serde(rename="vectorConfig")] pub vector_config:VectorStorageConfig,
# [serde(rename="translateConfig")] pub translate_config:TranslateConfig,
# [serde(rename="captionConfig")] pub caption_config:ImageCaptionConfig,
# [serde(rename="ttsConfig")] pub tts_config:TtsConfig,
# [serde(rename="expressionsEnabled")] pub expressions_enabled:bool,
# [serde(rename="checkExtensionUpdates")] pub check_extension_updates:bool,
# [serde(rename="uiSchemaVersion")] pub ui_schema_version:i32,
# [serde(rename="syncDeviceId")] pub sync_device_id:String,
# [serde(rename="syncDeviceName")] pub sync_device_name:String,
# [serde(rename="syncServerEnabled")] pub sync_server_enabled:bool,
# [serde(rename="syncPort")] pub sync_port:i32,
 #[serde(default,rename="autoCheckAppUpdates")] pub auto_check_app_updates:bool,
 #[serde(default,rename="ignoredUpdateVersion")] pub ignored_update_version:String,
 #[serde(default,rename="lastUpdateCheckAt")] pub last_update_check_at:i64,
 #[serde(default,rename="lastNotifiedUpdateVersion")] pub last_notified_update_version:String,
 #[serde(default,rename="ctrlEnter")] pub ctrl_enter:bool,
}
impl Default for PreferencesState { fn default()->Self { Self{ready:false,
expert:false,
theme:0,
font_size:13.5,
line_height_multiplier:1.48,
paragraph_compact:true,
card_opacity:0.72,
card_border_visible:false,
card_radius_dp:10,
bg_dim:0.24,
bg_blur_dp:0,
use_avatar_as_fallback_bg:true,
global_bg_path:Default::default(),
default_bg_preset:1,
auto_options_enabled:true,
auto_options_count:3,
auto_options_style:default_auto_options_style(),
auto_options_custom_prompt:String::new(),
auto_options_max_chars:default_auto_options_max_chars(),
auto_options_directive_ids:Vec::new(),
allow_frontend_external_cdn:false,
font_path:Default::default(),
notification_asked:false,
opening_curtain:true,
right_dock_expanded:true,
enable_public_flux:true,
image_profiles:Default::default(),
installed_extensions:Default::default(),
extension_settings_json:"{}".into(),
summarize_config:Default::default(),
vector_config:Default::default(),
translate_config:Default::default(),
caption_config:Default::default(),
tts_config:Default::default(),
expressions_enabled:true,
check_extension_updates:false,
ui_schema_version:2,
sync_device_id:"".into(),
sync_device_name:"".into(),
sync_server_enabled:false,
sync_port:47292,
auto_check_app_updates:false,
ignored_update_version:String::new(),
last_update_check_at:0,
last_notified_update_version:String::new(),
ctrl_enter:false,
} } }
fn default_auto_options_style()->String{"balanced".into()}
fn default_auto_options_max_chars()->i32{14}
pub fn defaults()->serde_json::Value{serde_json::json!({"CharacterCard":CharacterCard::default(),"CharacterAsset":CharacterAsset::default(),"MessageNode":MessageNode::default(),"ChatSession":ChatSession::default(),"BranchBookmark":BranchBookmark::default(),"ConnectionProfile":ConnectionProfile::default(),"GenerationSettings":GenerationSettings::default(),"PromptBlock":PromptBlock::default(),"PromptPreset":PromptPreset::default(),"LoreEntry":LoreEntry::default(),"Lorebook":Lorebook::default(),"RegexScript":RegexScript::default(),"Persona":Persona::default(),"QuickReply":QuickReply::default(),"ConfigSnapshot":ConfigSnapshot::default(),"ImageProviderProfile":ImageProviderProfile::default(),"InstalledExtension":InstalledExtension::default(),"ExtensionPromptInjection":ExtensionPromptInjection::default(),"SummarizeConfig":SummarizeConfig::default(),"VectorStorageConfig":VectorStorageConfig::default(),"TranslateConfig":TranslateConfig::default(),"ImageCaptionConfig":ImageCaptionConfig::default(),"TtsConfig":TtsConfig::default(),"MemoryEntry":MemoryEntry::default(),"CharacterCollection":CharacterCollection::default(),"ChatVariable":ChatVariable::default(),"PreferencesState":PreferencesState::default()})}
