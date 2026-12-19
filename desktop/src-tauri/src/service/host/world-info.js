export const world_names = [];
function syncNames(){const next=(window.__ST_HOST__.worlds||[]).map(x=>x.name);world_names.splice(0,world_names.length,...next);}
syncNames();
const prevCtx=window.__ST_HOST__.onContextChange;
window.__ST_HOST__.onContextChange=()=>{syncNames();if(typeof prevCtx==='function')prevCtx();};
export async function loadWorldInfo(name){return (window.__ST_HOST__.worlds||[]).find(x=>x.name===name)??{entries:{}}}
export default { world_names, loadWorldInfo };