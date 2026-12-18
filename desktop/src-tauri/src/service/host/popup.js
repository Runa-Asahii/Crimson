
export const POPUP_TYPE = { TEXT:1, CONFIRM:2, INPUT:3, DISPLAY:4 };
export const POPUP_RESULT = { AFFIRMATIVE:1, NEGATIVE:0, CANCELLED:null };
export async function callGenericPopup(content, type) {
  window.__ST_HOST__.toast(String(content || '').replace(/<[^>]+>/g, ' ').trim());
  return POPUP_RESULT.AFFIRMATIVE;
}
export class Popup { constructor(c){ this.content=c; } async show(){ return callGenericPopup(this.content); } }
export default { Popup, POPUP_TYPE, POPUP_RESULT, callGenericPopup };
