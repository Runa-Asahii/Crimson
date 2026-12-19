
export const extension_settings = window.__ST_HOST__.extensionSettings;
export function getContext() { return window.SillyTavern.getContext(); }
export async function renderExtensionTemplateAsync(extPath, templateName) {
  const p = String(extPath || '').replace(/^third-party\//, '');
  const name = String(templateName || '').endsWith('.html') ? templateName : templateName + '.html';
  const res = await fetch('/extensions/' + p + '/' + name);
  return res.ok ? await res.text() : '';
}
export function renderExtensionTemplate(extPath, templateName) {
  if (!templateName) return '';
  try {
    const req = new XMLHttpRequest();
    req.open('GET', '/extensions/' + String(extPath || '').replace(/^third-party\//, '') + '/' + String(templateName).replace(/\.html$/, '') + '.html', false);
    req.send();
    return req.status >= 200 && req.status < 300 ? req.responseText : '';
  } catch {
    return '';
  }
}
export function saveMetadataDebounced() { window.__ST_HOST__.saveSettings(); }
export class ModuleWorkerWrapper { constructor(cb){ this.cb = cb; } async update(){ if (this.cb) await this.cb(); } }
export default { extension_settings, getContext, renderExtensionTemplateAsync, saveMetadataDebounced };
