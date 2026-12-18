
export function debounce(fn, wait = 250) { let t; return function(...a){ clearTimeout(t); t = setTimeout(() => fn.apply(this, a), wait); }; }
export function delay(ms) { return new Promise(r => setTimeout(r, ms)); }
export function uuidv4() { return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => { const r = Math.random()*16|0; return (c==='x'?r:(r&0x3|0x8)).toString(16); }); }
export function getStringHash(s) { let h = 0; for (let i=0; i<String(s).length; i++) h = ((h<<5)-h)+String(s).charCodeAt(i)|0; return h; }
export default { debounce, delay, uuidv4, getStringHash };
