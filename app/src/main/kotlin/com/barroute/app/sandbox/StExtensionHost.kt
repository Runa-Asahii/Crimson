package com.barroute.app.sandbox

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.barroute.app.Ui
import com.barroute.app.designsystem.ink
import com.barroute.engine.frontend.VariableStoreHelper
import com.barroute.engine.macro.DisplayMacroExpander
import com.barroute.engine.model.ExtensionPromptInjection
import com.barroute.engine.model.InstalledExtension
import com.barroute.engine.model.MessageRole
import com.barroute.engine.model.safeObj
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val EXT_HOST = "barroute.local"
private const val EXT_ORIGIN = "https://$EXT_HOST/"

private fun jsonForScript(value: String): String =
    JsonPrimitive(value).toString().replace("</", "<\\/")

class StExtensionBridge(
    private val readSettingsJson: () -> String,
    private val writeSettingsJson: (String) -> Unit,
    private val onSetPrompt: (String, String, Int, Int, Int) -> Unit,
    private val onRegisterSlash: (String) -> Unit,
    private val onLoaded: (String) -> Unit,
    private val onLog: (String) -> Unit,
    private val onToast: (String) -> Unit,
    private val readChatJson: () -> String,
    private val readVarsJson: () -> String,
    private val expandMacros: (String) -> String,
) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var destroyed = false

    fun destroy() {
        destroyed = true
        main.removeCallbacksAndMessages(null)
    }

    private fun postMain(block: () -> Unit) {
        if (!destroyed) main.post { if (!destroyed) block() }
    }

    @JavascriptInterface fun getAllSettingsJson(): String = if (destroyed) "{}" else readSettingsJson()

    @JavascriptInterface
    fun saveAllSettingsJson(raw: String) {
        postMain { writeSettingsJson(raw) }
    }

    @JavascriptInterface
    fun setExtensionPrompt(key: String, value: String, position: Int, depth: Int, role: Int) {
        postMain { onSetPrompt(key, value, position, depth, role) }
    }

    @JavascriptInterface
    fun registerSlashCommand(name: String) {
        postMain { onRegisterSlash(name) }
    }

    @JavascriptInterface
    fun markExtensionLoaded(extId: String) {
        postMain { onLoaded(extId) }
    }

    @JavascriptInterface
    fun log(msg: String) {
        postMain { onLog(msg) }
    }

    @JavascriptInterface
    fun toast(msg: String) {
        if (msg.isNotBlank()) postMain { onToast(msg.take(200)) }
    }

    @JavascriptInterface fun getChatJson(): String = if (destroyed) "[]" else readChatJson()

    @JavascriptInterface fun getVarsJson(): String = if (destroyed) "{}" else readVarsJson()

    @JavascriptInterface fun substituteParams(text: String): String = if (destroyed) text else expandMacros(text)
}

private fun extMime(path: String): String =
    when (path.substringAfterLast('.', "").lowercase()) {
        "js", "mjs", "cjs" -> "application/javascript; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "html", "htm" -> "text/html; charset=utf-8"
        "json" -> "application/json; charset=utf-8"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        "ttf" -> "font/ttf"
        else -> "application/octet-stream"
    }

private fun jsResponse(code: String): WebResourceResponse =
    WebResourceResponse(
        "application/javascript",
        "UTF-8",
        200,
        "OK",
        mapOf("Access-Control-Allow-Origin" to "*"),
        ByteArrayInputStream(code.toByteArray(Charsets.UTF_8)),
    )

private fun virtualStModule(path: String): WebResourceResponse? {
    val clean = path.lowercase()
    return when {
        clean == "scripts/extensions.js" || clean.endsWith("/extensions.js") ->
            jsResponse(
                """
                export const extension_settings = window.__ST_HOST__.extensionSettings;
                export function getContext() { return window.SillyTavern.getContext(); }
                export async function renderExtensionTemplateAsync(extPath, templateName) {
                  const p = String(extPath || '').replace(/^third-party\//, '');
                  const name = String(templateName || '').endsWith('.html') ? templateName : templateName + '.html';
                  const res = await fetch('/extensions/' + p + '/' + name);
                  return res.ok ? await res.text() : '';
                }
                export function renderExtensionTemplate(extPath, templateName) { return ''; }
                export function saveMetadataDebounced() { window.__ST_HOST__.saveSettings(); }
                export class ModuleWorkerWrapper { constructor(cb){ this.cb = cb; } async update(){ if (this.cb) await this.cb(); } }
                export default { extension_settings, getContext, renderExtensionTemplateAsync, saveMetadataDebounced };
                """.trimIndent()
            )
        clean == "script.js" ->
            jsResponse(
                """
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
                export const chat = h.getChat();
                export const characters = h.charName ? [{ name: h.charName }] : [];
                export const this_chid = 0;
                export let name1 = h.userName;
                export let name2 = h.charName;
                const prevCtx = h.onContextChange;
                h.onContextChange = () => {
                  name1 = h.userName;
                  name2 = h.charName;
                  characters.splice(0, characters.length, ...(h.charName ? [{ name: h.charName }] : []));
                  const latest = h.getChat();
                  if (Array.isArray(latest) && Array.isArray(chat)) {
                    chat.splice(0, chat.length, ...latest);
                  }
                  if (typeof prevCtx === 'function') prevCtx();
                };
                export const main_api = 'openai';
                export function getRequestHeaders() { return { 'Content-Type': 'application/json' }; }
                export async function saveChat() {}
                export async function saveChatConditional() {}
                export async function reloadCurrentChat() {}
                export function addOneMessage() {}
                export async function generateQuietPrompt(p) { return ''; }
                export async function generateRaw(p) { return ''; }
                export async function callPopup(html) { h.toast(String(html || '').replace(/<[^>]+>/g, ' ').trim()); return true; }
                export default { eventSource, event_types, saveSettingsDebounced, setExtensionPrompt, substituteParams };
                """.trimIndent()
            )
        clean.contains("slashcommandparser") ->
            jsResponse(
                """
                export class SlashCommandParser {
                  static commands = {};
                  static addCommandObject(cmd) {
                    if (!cmd) return;
                    const name = cmd.name || (cmd.aliases && cmd.aliases[0]);
                    if (name) {
                      SlashCommandParser.commands[name] = cmd;
                      window.__ST_HOST__.registerSlash(name, cmd.callback);
                    }
                  }
                }
                export default SlashCommandParser;
                """.trimIndent()
            )
        clean.contains("slashcommandargument") || clean.contains("slashcommandnamedargument") ->
            jsResponse(
                """
                export const ARGUMENT_TYPE = { STRING:'string', NUMBER:'number', BOOLEAN:'boolean', LIST:'list', DICTIONARY:'dictionary', CLOSURE:'closure', RANGE:'range' };
                export class SlashCommandArgument {
                  constructor(props){ Object.assign(this, props || {}); }
                  static fromProps(props){ return new SlashCommandArgument(props); }
                }
                export class SlashCommandNamedArgument extends SlashCommandArgument {
                  static fromProps(props){ return new SlashCommandNamedArgument(props); }
                }
                export default SlashCommandArgument;
                """.trimIndent()
            )
        clean.contains("slashcommandenumvalue") ->
            jsResponse(
                """
                export const enumTypes = { name:'name', command:'command', enum:'enum', macro:'macro', number:'number' };
                export class SlashCommandEnumValue { constructor(v, d, t){ this.value=v; this.description=d; this.type=t; } }
                export default SlashCommandEnumValue;
                """.trimIndent()
            )
        clean.contains("slashcommand") ->
            jsResponse(
                """
                export class SlashCommand {
                  constructor(props){ Object.assign(this, props || {}); }
                  static fromProps(props){ return new SlashCommand(props); }
                }
                export default SlashCommand;
                """.trimIndent()
            )
        clean.endsWith("popup.js") ->
            jsResponse(
                """
                export const POPUP_TYPE = { TEXT:1, CONFIRM:2, INPUT:3, DISPLAY:4 };
                export const POPUP_RESULT = { AFFIRMATIVE:1, NEGATIVE:0, CANCELLED:null };
                export async function callGenericPopup(content, type) {
                  window.__ST_HOST__.toast(String(content || '').replace(/<[^>]+>/g, ' ').trim());
                  return POPUP_RESULT.AFFIRMATIVE;
                }
                export class Popup { constructor(c){ this.content=c; } async show(){ return callGenericPopup(this.content); } }
                export default { Popup, POPUP_TYPE, POPUP_RESULT, callGenericPopup };
                """.trimIndent()
            )
        clean.endsWith("utils.js") ->
            jsResponse(
                """
                export function debounce(fn, wait = 250) { let t; return function(...a){ clearTimeout(t); t = setTimeout(() => fn.apply(this, a), wait); }; }
                export function delay(ms) { return new Promise(r => setTimeout(r, ms)); }
                export function uuidv4() { return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => { const r = Math.random()*16|0; return (c==='x'?r:(r&0x3|0x8)).toString(16); }); }
                export function getStringHash(s) { let h = 0; for (let i=0; i<String(s).length; i++) h = ((h<<5)-h)+String(s).charCodeAt(i)|0; return h; }
                export default { debounce, delay, uuidv4, getStringHash };
                """.trimIndent()
            )
        clean.endsWith("i18n.js") ->
            jsResponse("export function t(s){ return s; } export function translate(s){ return s; } export default { t, translate };")
        clean.endsWith("power-user.js") ->
            jsResponse("export const power_user = {}; export default { power_user };")
        clean.endsWith("world-info.js") ->
            jsResponse("export const world_names = []; export async function loadWorldInfo(){ return { entries:{} }; } export default { world_names, loadWorldInfo };")
        clean.startsWith("scripts/") && clean.endsWith(".js") ->
            jsResponse(
                "export const getContext = () => window.SillyTavern.getContext(); export default {};"
            )
        else -> null
    }
}

private fun buildHostPageHtml(
    extensions: List<InstalledExtension>,
    charName: String,
    userName: String,
    settingsMode: Boolean,
    allowExternalCdn: Boolean,
): String {
    val safeChar = jsonForScript(charName)
    val safeUser = jsonForScript(userName)
    val cssLinks =
        extensions
            .filter { it.cssEntry.isNotBlank() }
            .joinToString("\n") { ext ->
                val rawHref = "/extensions/${ext.id}/${ext.cssEntry}"
                val safeHref = rawHref.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
                """<link rel="stylesheet" href="$safeHref">"""
            }
    val jsLoaders =
        extensions
            .sortedBy { it.loadingOrder }
            .filter { it.jsEntry.isNotBlank() }
            .joinToString(",\n") { ext ->
                val safeId = jsonForScript(ext.id)
                val safeName = jsonForScript(ext.displayName)
                val safeUrl = jsonForScript("/extensions/${ext.id}/${ext.jsEntry}")
                """
                (async () => {
                  try {
                    await import($safeUrl);
                    window.__ST_HOST__.markLoaded($safeId, $safeName);
                  } catch (err) {
                    window.__ST_HOST__.log('[' + $safeName + '] 加载提示: ' + (err && err.message ? err.message : String(err)));
                  }
                })()
                """.trimIndent()
            }
    val csp =
        if (allowExternalCdn) {
            "default-src 'none'; script-src 'self' https: 'unsafe-inline' 'unsafe-eval' blob:; style-src 'self' https: 'unsafe-inline' data:; img-src 'self' https: data: blob:; font-src 'self' https: data:; connect-src 'self' data: blob:; form-action 'none'; base-uri 'self'; frame-src 'none'"
        } else {
            "default-src 'none'; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:; style-src 'self' 'unsafe-inline' data:; img-src 'self' data: blob:; font-src 'self' data:; connect-src 'self' data: blob:; form-action 'none'; base-uri 'self'; frame-src 'none'"
        }
    return """
<!doctype html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="$csp">
<style>
:root { color-scheme: dark; }
html,body { background: ${if (settingsMode) "#17181A" else "transparent"}; color: #ECEEF2; margin: 0; padding: ${if (settingsMode) "12px" else "0"}; font: 13.5px/1.5 -apple-system,sans-serif; }
* { box-sizing: border-box; max-width: 100%; }
input,select,textarea,button { background: #23242A; color: #ECEEF2; border: 1px solid #353740; border-radius: 8px; padding: 6px 10px; font-size: 13px; }
button, .menu_button { cursor: pointer; background: #2D2630; border-color: #6B4457; color: #F5E6EC; padding: 6px 12px; display: inline-flex; align-items: center; gap: 6px; border-radius: 8px; }
.inline-drawer { border: 1px solid #2A2B30; border-radius: 10px; background: #1E1F24; margin-bottom: 10px; padding: 10px; }
.inline-drawer-header { font-weight: 600; color: #EE7596; cursor: pointer; display: flex; justify-content: space-between; align-items: center; }
.inline-drawer-content { margin-top: 8px; }
</style>
$cssLinks
<script>
(function(){
  const bridge = window.BrExtHost;
  const listeners = Object.create(null);
  const slashCallbacks = Object.create(null);
  const pendingEvents = [];
  let hostReady = false;
  const eventTypes = {
    APP_READY: 'app_ready',
    EXTRAS_CONNECTED: 'extras_connected',
    MESSAGE_SENT: 'message_sent',
    MESSAGE_RECEIVED: 'message_received',
    MESSAGE_EDITED: 'message_edited',
    MESSAGE_DELETED: 'message_deleted',
    MESSAGE_UPDATED: 'message_updated',
    CHARACTER_MESSAGE_RENDERED: 'character_message_rendered',
    USER_MESSAGE_RENDERED: 'user_message_rendered',
    CHAT_CHANGED: 'chat_id_changed',
    GENERATION_STARTED: 'generation_started',
    GENERATION_ENDED: 'generation_ended',
    GENERATE_BEFORE_COMBINE_PROMPTS: 'generate_before_combine_prompts',
    GENERATE_AFTER_COMBINE_PROMPTS: 'generate_after_combine_prompts',
    SETTINGS_UPDATED: 'settings_updated'
  };

  function normEvent(name) {
    if (!name) return '';
    return eventTypes[name] || String(name).toLowerCase();
  }
  function safeParse(s, fb) { try { return JSON.parse(s); } catch (_) { return fb; } }
  const extensionSettings = safeParse(bridge ? bridge.getAllSettingsJson() : '{}', {});

  const eventSource = {
    on(name, cb) { const k = normEvent(name); if (!k || typeof cb !== 'function') return; (listeners[k] = listeners[k] || []).push(cb); },
    once(name, cb) { const w = (...a) => { this.removeListener(name, w); cb(...a); }; this.on(name, w); },
    removeListener(name, cb) { const k = normEvent(name); if (listeners[k]) listeners[k] = listeners[k].filter(f => f !== cb); },
    async emit(name, ...args) {
      const k = normEvent(name);
      const list = (listeners[k] || []).slice();
      for (const fn of list) { try { await fn(...args); } catch (e) { host.log('Event ' + k + ': ' + (e && e.message ? e.message : String(e))); } }
    }
  };

  const host = {
    charName: $safeChar,
    userName: $safeUser,
    extensionSettings,
    eventSource,
    eventTypes,
    saveSettings() { try { bridge && bridge.saveAllSettingsJson(JSON.stringify(extensionSettings)); } catch (_) {} },
    setExtensionPrompt(k, v, pos, depth, scanOrRole, maybeRole) {
      const p = (pos === undefined || pos === null || Number.isNaN(Number(pos))) ? 1 : Number(pos);
      const d = (depth === undefined || depth === null || Number.isNaN(Number(depth))) ? 4 : Number(depth);
      const rawRole = (typeof scanOrRole === 'boolean') ? maybeRole : (maybeRole !== undefined ? maybeRole : scanOrRole);
      const r = (rawRole === undefined || rawRole === null || Number.isNaN(Number(rawRole))) ? 0 : Number(rawRole);
      bridge && bridge.setExtensionPrompt(String(k || ''), String(v || ''), p, d, r);
    },
    registerSlash(name, cb) { slashCallbacks[name] = cb; bridge && bridge.registerSlashCommand(String(name)); },
    markLoaded(id, name) { bridge && bridge.markExtensionLoaded(id); bridge && bridge.log('✓ 已加载扩展：' + name); },
    log(m) { bridge && bridge.log(String(m || '')); },
    toast(m) { bridge && bridge.toast(String(m || '')); },
    getChat() { return safeParse(bridge ? bridge.getChatJson() : '[]', []); },
    getVars() { return safeParse(bridge ? bridge.getVarsJson() : '{}', {}); },
    substituteParams(s) { return bridge ? bridge.substituteParams(String(s || '')) : String(s || ''); },
    async markHostReady() {
      hostReady = true;
      await eventSource.emit('app_ready');
      while (pendingEvents.length > 0) {
        const next = pendingEvents.shift();
        await eventSource.emit(next.name, next.data);
      }
    },
    dispatchNativeEvent(name, payloadJson) {
      const data = safeParse(payloadJson, {});
      if (!hostReady) { pendingEvents.push({ name, data }); return; }
      eventSource.emit(name, data);
    }
  };
  window.__ST_HOST__ = host;

  window.SillyTavern = {
    getContext() {
      return {
        eventSource,
        event_types: eventTypes,
        extensionSettings,
        saveSettingsDebounced: host.saveSettings,
        setExtensionPrompt(k, v, pos = 1, depth = 4, scan = false, role = 0) {
          host.setExtensionPrompt(k, v, pos, depth, scan, role);
        },
        substituteParams: host.substituteParams,
        name1: host.userName,
        name2: host.charName,
        chat: host.getChat(),
        characters: [],
        characterId: 0,
        chatMetadata: { variables: host.getVars() },
        registerSlashCommand(name, cb) { host.registerSlash(name, cb); }
      };
    }
  };

  window.toastr = {
    info: m => host.toast(m),
    success: m => host.toast(m),
    warning: m => host.toast(m),
    error: m => host.toast(m)
  };

  // 精简版 jQuery ($) DOM 兼容层，支持绝大多数 ST 扩展挂载设置面板与绑定事件
  function wrap(els) {
    const arr = Array.from(els || []).filter(Boolean);
    const obj = Object.assign(arr, {
      append(c) {
        const nodes = typeof c === 'string' ? parseHtml(c) : (c instanceof Node ? [c] : Array.from(c || []));
        arr.forEach((el, i) => nodes.forEach(n => el.appendChild(i === 0 ? n : n.cloneNode(true))));
        return obj;
      },
      prepend(c) {
        const nodes = typeof c === 'string' ? parseHtml(c) : (c instanceof Node ? [c] : Array.from(c || []));
        arr.forEach(el => nodes.slice().reverse().forEach(n => el.insertBefore(n.cloneNode(true), el.firstChild)));
        return obj;
      },
      html(v) { if (v === undefined) return arr[0] ? arr[0].innerHTML : ''; arr.forEach(el => el.innerHTML = String(v)); return obj; },
      text(v) { if (v === undefined) return arr[0] ? arr[0].textContent : ''; arr.forEach(el => el.textContent = String(v)); return obj; },
      val(v) { if (v === undefined) return arr[0] ? arr[0].value : ''; arr.forEach(el => el.value = v); return obj; },
      prop(k, v) { if (v === undefined) return arr[0] ? arr[0][k] : undefined; arr.forEach(el => el[k] = v); return obj; },
      attr(k, v) { if (v === undefined) return arr[0] ? arr[0].getAttribute(k) : undefined; arr.forEach(el => el.setAttribute(k, String(v))); return obj; },
      on(ev, selOrFn, maybeFn) {
        const fn = typeof selOrFn === 'function' ? selOrFn : maybeFn;
        const sel = typeof selOrFn === 'string' ? selOrFn : null;
        String(ev).split(/\s+/).forEach(e => {
          arr.forEach(el => el.addEventListener(e, evt => {
            if (!sel) fn && fn.call(el, evt);
            else { const hit = evt.target && evt.target.closest && evt.target.closest(sel); if (hit) fn && fn.call(hit, evt); }
          }));
        });
        return obj;
      },
      off() { return obj; },
      click(fn) { return fn ? obj.on('click', fn) : (arr.forEach(e => e.click()), obj); },
      change(fn) { return fn ? obj.on('change', fn) : (arr.forEach(e => e.dispatchEvent(new Event('change'))), obj); },
      trigger(ev) { arr.forEach(e => e.dispatchEvent(new Event(ev, { bubbles: true }))); return obj; },
      find(sel) { const found = []; arr.forEach(e => e.querySelectorAll && found.push(...e.querySelectorAll(sel))); return wrap(found); },
      addClass(c) { arr.forEach(e => String(c).split(/\s+/).filter(Boolean).forEach(x => e.classList && e.classList.add(x))); return obj; },
      removeClass(c) { arr.forEach(e => String(c).split(/\s+/).filter(Boolean).forEach(x => e.classList && e.classList.remove(x))); return obj; },
      toggleClass(c, f) { arr.forEach(e => e.classList && e.classList.toggle(c, f)); return obj; },
      hasClass(c) { return !!(arr[0] && arr[0].classList && arr[0].classList.contains(c)); },
      show() { arr.forEach(e => { if (e.style) e.style.display = ''; }); return obj; },
      hide() { arr.forEach(e => { if (e.style) e.style.display = 'none'; }); return obj; },
      toggle() { arr.forEach(e => { if (e.style) e.style.display = e.style.display === 'none' ? '' : 'none'; }); return obj; },
      css(k, v) { if (typeof k === 'object') arr.forEach(e => Object.assign(e.style, k)); else if (v !== undefined) arr.forEach(e => e.style[k] = v); return obj; },
      empty() { arr.forEach(e => e.innerHTML = ''); return obj; },
      remove() { arr.forEach(e => e.remove()); return obj; },
      each(fn) { arr.forEach((e, i) => fn.call(e, i, e)); return obj; },
      is(sel) { return !!(arr[0] && (sel === ':checked' ? arr[0].checked : arr[0].matches && arr[0].matches(sel))); },
      closest(sel) { return wrap(arr.map(e => e.closest && e.closest(sel))); },
      parent() { return wrap(arr.map(e => e.parentElement)); },
      children() { const c = []; arr.forEach(e => c.push(...(e.children || []))); return wrap(c); }
    });
    return obj;
  }
  function parseHtml(str) {
    const t = document.createElement('template');
    t.innerHTML = str.trim();
    return Array.from(t.content.childNodes);
  }
  function jQ(sel) {
    if (typeof sel === 'function') {
      if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', sel);
      else setTimeout(sel, 0);
      return wrap([document]);
    }
    if (!sel) return wrap([]);
    if (typeof sel === 'string') {
      if (sel.trim().startsWith('<')) return wrap(parseHtml(sel));
      return wrap(document.querySelectorAll(sel));
    }
    if (sel instanceof Node || sel === window) return wrap([sel]);
    if (Array.isArray(sel)) return wrap(sel);
    return wrap([]);
  }
  jQ.get = async (url) => { const r = await fetch(url); return r.ok ? await r.text() : ''; };
  jQ.getJSON = async (url) => { const r = await fetch(url); return r.ok ? await r.json() : {}; };
  jQ.ajax = async (opts) => { const r = await fetch(opts.url, { method: opts.type || opts.method || 'GET', body: opts.data }); return r.ok ? await r.text() : ''; };
  window.$ = jQ;
  window.jQuery = jQ;

  window.addEventListener('error', e => host.log('JS Error: ' + (e.message || 'unknown')));
  window.addEventListener('unhandledrejection', e => host.log('Promise Error: ' + (e.reason && e.reason.message ? e.reason.message : String(e.reason || ''))));
})();
</script>
</head>
<body>
<div id="extensions_settings"></div>
<div id="extensions_settings2"></div>
<div id="chat" style="display:none"></div>
<div id="send_form" style="display:none"><textarea id="send_textarea"></textarea></div>
<script type="module">
Promise.allSettled([
$jsLoaders
]).finally(() => { window.__ST_HOST__.markHostReady(); });
</script>
</body>
</html>
""".trimIndent()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Ui.StExtensionHostView(
    extensions: List<InstalledExtension>,
    chatId: String?,
    settingsMode: Boolean,
    modifier: Modifier,
) {
    val activeExts =
        remember(extensions) { extensions.filter { it.enabled && it.localDir.isNotBlank() } }
    if (activeExts.isEmpty()) return

    val chat = chatId?.let { id -> l.chats.firstOrNull { it.id == id } }
    val card = chat?.let { c -> l.cards.firstOrNull { it.id == c.characterId } }
    val persona = l.persona(chat)
    val charName = card?.name?.lineSequence()?.firstOrNull()?.trim().orEmpty().ifBlank { "角色" }
    val userName = persona.name.ifBlank { "你" }
    val allowCdn = pref.allowFrontendExternalCdn

    // 始终通过 rememberUpdatedState 读取最新聊天、角色与扩展配置，避免 WebView factory 闭包持有旧引用
    val latestChatId by rememberUpdatedState(chatId)
    val latestActiveExts by rememberUpdatedState(activeExts)
    val latestCharName by rememberUpdatedState(charName)
    val latestUserName by rememberUpdatedState(userName)
    val latestSharedSettings by rememberUpdatedState(pref.extensionSettingsJson)

    val hostSignature =
        remember(activeExts, settingsMode) {
            activeExts.joinToString("|") { "${it.id}:${it.updatedAt}:${it.jsEntry}:${it.cssEntry}" } +
                "::$settingsMode"
        }
    val html =
        remember(hostSignature, charName, userName, allowCdn) {
            buildHostPageHtml(activeExts, charName, userName, settingsMode, allowCdn)
        }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(webViewRef, charName, userName) {
        val wv = webViewRef ?: return@LaunchedEffect
        val safeChar = JsonPrimitive(charName).toString()
        val safeUser = JsonPrimitive(userName).toString()
        wv.evaluateJavascript(
            "if(window.__ST_HOST__){window.__ST_HOST__.name1=$safeUser;window.__ST_HOST__.name2=$safeChar;window.__ST_HOST__.userName=$safeUser;window.__ST_HOST__.charName=$safeChar;if(typeof window.__ST_HOST__.onContextChange==='function')window.__ST_HOST__.onContextChange();}",
            null,
        )
    }

    LaunchedEffect(webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        coordinator.extensionHost.events.collect { ev ->
            val safeName = JsonPrimitive(ev.name).toString()
            val safePayload = JsonPrimitive(ev.payloadJson).toString()
            wv.evaluateJavascript(
                "window.__ST_HOST__ && window.__ST_HOST__.dispatchNativeEvent($safeName, $safePayload);",
                null,
            )
        }
    }

    key(hostSignature, allowCdn) {
        val bridgeHolder = remember { arrayOfNulls<StExtensionBridge>(1) }
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        blockNetworkLoads = !allowCdn
                        javaScriptCanOpenWindowsAutomatically = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    webChromeClient = WebChromeClient()
                    webViewClient =
                        object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest,
                            ) = true

                            override fun shouldInterceptRequest(
                                view: WebView,
                                request: WebResourceRequest,
                            ): WebResourceResponse? {
                                val url = request.url
                                val scheme = url.scheme?.lowercase().orEmpty()
                                if (scheme == "data" || scheme == "blob") return null
                                if (scheme == "https" && url.host.equals(EXT_HOST, ignoreCase = true)) {
                                    val path = url.path.orEmpty().removePrefix("/")
                                    virtualStModule(path)?.let { return it }
                                    if (path.startsWith("extensions/")) {
                                        val rest = path.removePrefix("extensions/")
                                        val extRoot = File(repo.root, "extensions").canonicalFile
                                        val target = File(extRoot, rest).canonicalFile
                                        if (
                                            target.toPath().startsWith(extRoot.toPath()) &&
                                                target.isFile
                                        ) {
                                            return WebResourceResponse(
                                                extMime(target.name),
                                                null,
                                                200,
                                                "OK",
                                                mapOf("Access-Control-Allow-Origin" to "*"),
                                                target.inputStream(),
                                            )
                                        }
                                    }
                                    return WebResourceResponse(
                                        "text/plain",
                                        "UTF-8",
                                        404,
                                        "Not Found",
                                        emptyMap(),
                                        ByteArrayInputStream(byteArrayOf()),
                                    )
                                }
                                if (
                                    allowCdn &&
                                        scheme == "https" &&
                                        com.barroute.network.security.PrivateNetworkSecurityInterceptor.isPublicHost(
                                            url.host.orEmpty()
                                        )
                                ) return null
                                return WebResourceResponse(
                                    "text/plain",
                                    "UTF-8",
                                    403,
                                    "Forbidden",
                                    emptyMap(),
                                    ByteArrayInputStream(byteArrayOf()),
                                )
                            }
                        }
                    val bridge =
                        StExtensionBridge(
                            readSettingsJson = {
                                val base = latestSharedSettings.safeObj() ?: JsonObject(emptyMap())
                                val merged = buildJsonObject {
                                    base.forEach { (k, v) -> put(k, v) }
                                    latestActiveExts.forEach { ext ->
                                        val obj = ext.settingsJson.safeObj() ?: return@forEach
                                        if (obj.isNotEmpty()) {
                                            if (ext.id !in base) put(ext.id, obj)
                                            obj.forEach { (k, v) -> if (k !in base) put(k, v) }
                                        }
                                    }
                                }
                                merged.toString()
                            },
                            writeSettingsJson = { raw ->
                                val rootObj = raw.safeObj() ?: return@StExtensionBridge
                                preference { st ->
                                    st.copy(
                                        extensionSettingsJson = rootObj.toString(),
                                        installedExtensions =
                                            st.installedExtensions.map { ext ->
                                                val sub = rootObj[ext.id] as? JsonObject
                                                if (sub != null)
                                                    ext.copy(settingsJson = sub.toString())
                                                else ext
                                            },
                                    )
                                }
                            },
                            onSetPrompt = { k, v, pos, depth, roleInt ->
                                val role =
                                    MessageRole.entries.getOrElse(roleInt) { MessageRole.SYSTEM }
                                coordinator.extensionHost.setPromptInjection(
                                    ExtensionPromptInjection(k, v, pos, depth, role)
                                )
                            },
                            onRegisterSlash = { cmd ->
                                coordinator.extensionHost.registerSlashCommand(cmd)
                            },
                            onLoaded = { extId ->
                                coordinator.extensionHost.markLoaded(extId)
                            },
                            onLog = { msg -> coordinator.extensionHost.appendLog(msg) },
                            onToast = { msg -> toast(msg) },
                            readChatJson = {
                                val cid = latestChatId
                                val c = cid?.let { id -> repo.current.chats.firstOrNull { it.id == id } }
                                val msgs = if (c != null) repo.current.chain(c) else emptyList()
                                JsonArray(
                                    msgs.mapIndexed { idx, m ->
                                        buildJsonObject {
                                            put("message_id", idx)
                                            put("name", m.speakerName)
                                            put("is_user", m.role == MessageRole.USER)
                                            put("is_system", m.role == MessageRole.SYSTEM)
                                            put("mes", m.content)
                                        }
                                    }
                                ).toString()
                            },
                            readVarsJson = {
                                val cid = latestChatId
                                val map =
                                    if (cid != null)
                                        repo.current.variables
                                            .filter { it.chatId == cid }
                                            .associate { it.key to it.value }
                                    else emptyMap()
                                VariableStoreHelper.toJsonObject(map).toString()
                            },
                            expandMacros = { raw ->
                                DisplayMacroExpander.expand(raw, latestCharName, latestUserName)
                            },
                        )
                    bridgeHolder[0] = bridge
                    addJavascriptInterface(bridge, "BrExtHost")
                    loadDataWithBaseURL(EXT_ORIGIN, html, "text/html", "UTF-8", null)
                    webViewRef = this
                }
            },
            onRelease = {
                if (webViewRef === it) webViewRef = null
                it.stopLoading()
                it.removeJavascriptInterface("BrExtHost")
                bridgeHolder[0]?.destroy()
                bridgeHolder[0] = null
                (it.parent as? android.view.ViewGroup)?.removeView(it)
                it.destroy()
            },
        )
    }
}

@Composable
fun Ui.StExtensionSettingsDialog(ext: InstalledExtension, onDismiss: () -> Unit) {
    var reloadNonce by remember { mutableIntStateOf(0) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(Modifier.fillMaxSize().background(ink.bg).systemBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${ext.displayName} · 扩展设置面板",
                    Modifier.weight(1f),
                    fontSize = 14.5.sp,
                    color = ink.text,
                )
                IconButton({ reloadNonce++ }) {
                    Icon(Icons.Rounded.Refresh, "重新加载", tint = ink.text)
                }
                IconButton(onDismiss) {
                    Icon(Icons.Rounded.Close, "关闭", tint = ink.text)
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = ink.stroke)
            key(reloadNonce) {
                StExtensionHostView(
                    extensions = listOf(ext.copy(enabled = true)),
                    chatId = l.liveChats().firstOrNull()?.id,
                    settingsMode = true,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}
