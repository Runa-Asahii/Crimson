const h = window.__ST_HOST__;
export const eventSource = h.eventSource;
export const event_types = h.eventTypes;
export const extension_prompt_types = { NONE: -1, IN_PROMPT: 0, IN_CHAT: 1, BEFORE_PROMPT: 2 };
export const extension_prompt_roles = { SYSTEM: 0, USER: 1, ASSISTANT: 2 };
export function saveSettingsDebounced() { h.saveSettings(); }
export function substituteParams(s) { return h.substituteParams(s); }
export function substituteParamsExtended(s) { return h.substituteParams(s); }
export function setExtensionPrompt(k, v, pos = 1, depth = 4, scan = false, role = 0) {
  h.setExtensionPrompt(k, v, pos, depth, scan, role);
}
export const chat = h.chat;
export const characters = [];
export const this_chid = 0;
export let name1 = h.userName;
export let name2 = h.charName;
const prevCtx = h.onContextChange;
h.onContextChange = () => {
  name1 = h.userName;
  name2 = h.charName;
  characters.splice(0, characters.length, ...(h.charName ? [{ name: h.charName }] : []));
  if (typeof prevCtx === 'function') prevCtx();
};
export const main_api = 'openai';
export function getRequestHeaders() { return { 'Content-Type': 'application/json' }; }
export async function saveChat() { h.send('save', chat); }
export async function saveChatConditional() { return saveChat(); }
export async function reloadCurrentChat() { /* chat array is kept live in-place by host context updates */ }
export function addOneMessage(msg) { chat.push(msg); h.send('add', msg); }
export async function generateQuietPrompt(p) { return h.request('quiet', p); }
export async function generateRaw(p) { return h.request('raw', p); }
export async function callPopup(html) { h.toast(String(html || '').replace(/<[^>]+>/g, ' ').trim()); return true; }
export default { eventSource, event_types, saveSettingsDebounced, setExtensionPrompt, substituteParams };
