import rawDirectives from './builtinDirectives.json'

export interface BuiltinDirective {
  id: string
  label: string
  content: string
}

export const BUILTIN_DIRECTIVES: BuiltinDirective[] = rawDirectives

export const EXTRA_PRESET_KEY = '__br_extra_preset__'

export interface OptionsStylePreset {
  id: string
  label: string
  hint: string
}

export const OPTIONS_STYLE_PRESETS: OptionsStylePreset[] = [
  { id: 'balanced', label: '均衡剧情', hint: '兼顾推进、互动、试探与观察等多元方向（默认）' },
  { id: 'tension', label: '情感张力', hint: '侧重情绪拉扯、微妙试探、眼神与关系升温（非露骨）' },
  { id: 'bold', label: '大胆冒险', hint: '偏好果断决策、主动破局与推进冲突升级' },
  { id: 'subtle', label: '细腻博弈', hint: '侧重观察线索、套话试探、留白与心理博弈' },
  { id: 'light', label: '轻松幽默', hint: '氛围轻松活泼，带机智吐槽或日常暖意' },
  { id: 'custom', label: '自定义倾向', hint: '按你在下方输入的自定义提示词控制选项风格' },
]

export const OPTIONS_LENGTH_PRESETS: Array<[number, string]> = [
  [14, '简短 (≤14字)'],
  [28, '适中 (≤28字)'],
  [48, '详细 (≤48字)'],
]
