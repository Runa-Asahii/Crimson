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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.barroute.app.Ui
import com.barroute.app.designsystem.ink
import com.barroute.engine.frontend.VariableStoreHelper
import com.barroute.engine.macro.DisplayMacroExpander
import com.barroute.engine.model.CharacterCard
import com.barroute.engine.model.ChatVariable
import com.barroute.engine.model.MessageRole
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val VIRTUAL_HOST = "barroute.local"
private const val VIRTUAL_ORIGIN = "https://$VIRTUAL_HOST/"

private val headOpenRe = Regex("""(?i)<head\b[^>]*>""")
private val htmlOpenRe = Regex("""(?i)<html\b[^>]*>""")
private val headCloseRe = Regex("""(?i)</head\s*>""")
private val bodyCloseRe = Regex("""(?i)</body\s*>""")

private fun jsonForInlineScript(value: String): String =
    JsonPrimitive(value).toString().replace("</", "<\\/")

class BarRouteBridge(
    private val readVar: (String) -> String,
    private val writeVarSync: (String, String) -> Unit,
    private val persistVarMain: (String, String) -> Unit,
    private val readAllVarsJson: () -> String,
    private val mergeVarsSync: (String) -> Map<String, String>?,
    private val persistMergedVarsMain: (Map<String, String>) -> Unit,
    private val replaceVarsSync: (String) -> Map<String, String>?,
    private val persistReplacedVarsMain: (Map<String, String>) -> Unit,
    private val readChatMessagesJson: () -> String,
    private val expandMacroText: (String) -> String,
    private val runSlash: (String) -> String,
    private val input: (String) -> Unit,
    private val send: (String) -> Unit,
    private val notifyToast: (String) -> Unit,
    private val height: (Int) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())

    fun destroy() {
        main.removeCallbacksAndMessages(null)
    }

    @JavascriptInterface
    fun sendMessage(text: String) {
        if (text.isNotBlank()) main.post { send(text) }
    }

    @JavascriptInterface
    fun setInput(text: String) {
        main.post { input(text) }
    }

    @JavascriptInterface fun getVar(key: String): String = readVar(key)

    @JavascriptInterface
    fun setVar(key: String, value: String) {
        // 先同步更新本地乐观缓存，再切主线程落库，确保紧接着调用 getVar/getVariables 立即读到新值
        writeVarSync(key, value)
        main.post { persistVarMain(key, value) }
    }

    @JavascriptInterface fun getVariablesJson(): String = readAllVarsJson()

    @JavascriptInterface
    fun insertOrAssignVariablesJson(patchJson: String) {
        val merged = mergeVarsSync(patchJson) ?: return
        main.post { persistMergedVarsMain(merged) }
    }

    @JavascriptInterface
    fun replaceVariablesJson(fullJson: String) {
        val next = replaceVarsSync(fullJson) ?: return
        main.post { persistReplacedVarsMain(next) }
    }

    @JavascriptInterface fun getChatMessagesJson(): String = readChatMessagesJson()

    @JavascriptInterface fun expandMacros(text: String): String = expandMacroText(text)

    @JavascriptInterface fun triggerSlash(cmd: String): String = runSlash(cmd)

    @JavascriptInterface
    fun toast(msg: String) {
        if (msg.isNotBlank()) main.post { notifyToast(msg.take(220)) }
    }

    @JavascriptInterface
    fun reportHeight(px: Int) {
        main.post { height(px.coerceIn(0, 3200)) }
    }
}

private fun mimeForExt(path: String): String =
    when (path.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "css" -> "text/css"
        "js", "mjs" -> "application/javascript"
        "json" -> "application/json"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "mp3" -> "audio/mpeg"
        "ogg" -> "audio/ogg"
        "wav" -> "audio/wav"
        else -> "application/octet-stream"
    }

private fun buildTavernShimScript(charName: String, userName: String): String {
    val safeChar = jsonForInlineScript(charName)
    val safeUser = jsonForInlineScript(userName)
    return """
<script>
(function(){
  if (window.__BR_SHIM_READY__) return;
  window.__BR_SHIM_READY__ = true;
  const br = window.BarRoute;
  const listeners = Object.create(null);

  function safeParse(s, fallback) {
    try { return JSON.parse(s); } catch (_) { return fallback; }
  }

  function eventOn(name, cb) {
    if (!name || typeof cb !== 'function') return;
    (listeners[name] = listeners[name] || []).push(cb);
    return { stop: function(){ eventRemoveListener(name, cb); } };
  }
  function eventOnce(name, cb) {
    if (!name || typeof cb !== 'function') return;
    const wrap = function() {
      eventRemoveListener(name, wrap);
      return cb.apply(this, arguments);
    };
    return eventOn(name, wrap);
  }
  function eventRemoveListener(name, cb) {
    if (!listeners[name]) return;
    listeners[name] = listeners[name].filter(function(f){ return f !== cb; });
  }
  function eventClearAll(name) {
    if (name) delete listeners[name];
    else Object.keys(listeners).forEach(function(k){ delete listeners[k]; });
  }
  async function eventEmit(name) {
    const args = Array.prototype.slice.call(arguments, 1);
    const list = (listeners[name] || []).slice();
    for (let i = 0; i < list.length; i++) {
      try { await list[i].apply(null, args); } catch (_) {}
    }
  }

  function getVariables() {
    return safeParse(br ? br.getVariablesJson() : '{}', {});
  }
  function insertOrAssignVariables(patch) {
    if (br && patch && typeof patch === 'object') {
      br.insertOrAssignVariablesJson(JSON.stringify(patch));
    }
    return getVariables();
  }
  function replaceVariables(next) {
    if (br && next && typeof next === 'object') {
      br.replaceVariablesJson(JSON.stringify(next));
    }
    return getVariables();
  }
  function updateVariablesWith(updater) {
    const cur = getVariables();
    if (typeof updater === 'function') {
      const res = updater(cur);
      return replaceVariables(res !== undefined ? res : cur);
    }
    return cur;
  }
  function getChatMessages(range) {
    const all = safeParse(br ? br.getChatMessagesJson() : '[]', []);
    if (range === undefined || range === null || range === '') return all;
    if (typeof range === 'number') {
      const idx = range < 0 ? all.length + range : range;
      return idx >= 0 && idx < all.length ? [all[idx]] : [];
    }
    const str = String(range).trim();
    if (/^-?\d+$/.test(str)) {
      const n = parseInt(str, 10);
      const idx = n < 0 ? all.length + n : n;
      return idx >= 0 && idx < all.length ? [all[idx]] : [];
    }
    const m = /^(-?\d+)\s*-\s*(-?\d+)$/.exec(str);
    if (m) {
      let s = parseInt(m[1], 10);
      let e = parseInt(m[2], 10);
      if (s < 0) s = all.length + s;
      if (e < 0) e = all.length + e;
      const start = Math.max(0, Math.min(s, all.length));
      const end = Math.min(all.length - 1, e);
      return start <= end ? all.slice(start, end + 1) : [];
    }
    return all;
  }
  function getLastMessageId() {
    const all = getChatMessages();
    return Math.max(0, all.length - 1);
  }
  function substituteMacros(text) {
    return br ? br.expandMacros(String(text == null ? '' : text)) : String(text == null ? '' : text);
  }
  async function triggerSlash(cmd) {
    if (!br) return '';
    return String(br.triggerSlash(String(cmd == null ? '' : cmd)) || '');
  }

  const helper = {
    triggerSlash: triggerSlash,
    triggerSlashWithResult: triggerSlash,
    getVariables: getVariables,
    insertOrAssignVariables: insertOrAssignVariables,
    replaceVariables: replaceVariables,
    updateVariablesWith: updateVariablesWith,
    getChatMessages: getChatMessages,
    getLastMessageId: getLastMessageId,
    getCurrentMessageId: getLastMessageId,
    substitudeMacros: substituteMacros,
    substituteMacros: substituteMacros,
    eventOn: eventOn,
    eventOnce: eventOnce,
    eventEmit: eventEmit,
    eventRemoveListener: eventRemoveListener,
    eventClearAll: eventClearAll,
    getCharData: function() { return { name: $safeChar }; },
    getUserName: function() { return $safeUser; }
  };

  window.TavernHelper = helper;
  window.triggerSlash = triggerSlash;
  window.getVariables = getVariables;
  window.insertOrAssignVariables = insertOrAssignVariables;
  window.replaceVariables = replaceVariables;
  window.updateVariablesWith = updateVariablesWith;
  window.getChatMessages = getChatMessages;
  window.getLastMessageId = getLastMessageId;
  window.getCurrentMessageId = getLastMessageId;
  window.substitudeMacros = substituteMacros;
  window.substituteMacros = substituteMacros;
  window.eventOn = eventOn;
  window.eventOnce = eventOnce;
  window.eventEmit = eventEmit;
  window.eventRemoveListener = eventRemoveListener;

  window.SillyTavern = {
    getContext: function() {
      return {
        name1: $safeUser,
        name2: $safeChar,
        chat: getChatMessages(),
        chatMetadata: { variables: getVariables() },
        substituteParams: substituteMacros,
        executeSlashCommandsWithOptions: triggerSlash
      };
    }
  };

  window.toastr = {
    info: function(m){ br && br.toast(String(m || '')); },
    success: function(m){ br && br.toast(String(m || '')); },
    warning: function(m){ br && br.toast(String(m || '')); },
    error: function(m){ br && br.toast(String(m || '')); }
  };

  // 兼容通过 postMessage 向父框架通信的酒馆前端卡片
  window.addEventListener('message', function(ev) {
    const d = ev && ev.data;
    if (!d || typeof d !== 'object') return;
    if (typeof d.slash === 'string') triggerSlash(d.slash);
    else if (d.type === 'triggerSlash' && typeof d.command === 'string') triggerSlash(d.command);
    else if (d.type === 'send' && typeof d.text === 'string') br && br.sendMessage(d.text);
    else if (d.type === 'setInput' && typeof d.text === 'string') br && br.setInput(d.text);
  });
})();
</script>
""".trimIndent()
}

private fun buildMeasureScript(): String =
    """
<script>
(function(){
  const br = window.BarRoute;
  if (!br) return;
  let lastH = 0;
  let rafId = 0;
  let consecutiveGrows = 0;
  function measureNow() {
    rafId = 0;
    try {
      const root = document.getElementById('br-root');
      let rawH = 0;
      if (root) {
        rawH = Math.max(root.getBoundingClientRect().height, root.scrollHeight);
      } else if (document.body) {
        const children = document.body.children;
        let maxBottom = 0;
        for (let i = 0; i < children.length; i++) {
          const el = children[i];
          if (el.tagName === 'SCRIPT' || el.tagName === 'STYLE') continue;
          const r = el.getBoundingClientRect();
          if (r.bottom > maxBottom) maxBottom = r.bottom;
        }
        rawH = maxBottom > 0 ? maxBottom : document.body.scrollHeight;
      }
      const h = rawH > 0 ? Math.ceil(rawH) + 2 : 0;
      if (h > 0 && Math.abs(h - lastH) >= 2) {
        if (h > lastH) {
          consecutiveGrows++;
          // 拦截 vh / 100% 视口耦合文档导致的无限增高循环
          if (consecutiveGrows > 12 && h - lastH <= 24) return;
        } else {
          consecutiveGrows = 0;
        }
        lastH = h;
        br.reportHeight(h);
      }
    } catch (_) {}
  }
  function schedule() {
    if (rafId) return;
    rafId = requestAnimationFrame(measureNow);
  }
  schedule();
  if (window.ResizeObserver) {
    const ro = new ResizeObserver(schedule);
    const root = document.getElementById('br-root');
    if (root) ro.observe(root);
    else if (document.body) ro.observe(document.body);
  }
  if (window.MutationObserver && document.body) {
    new MutationObserver(schedule).observe(document.body, { childList: true, subtree: true });
  }
  window.addEventListener('load', schedule);
  setTimeout(schedule, 100);
  setTimeout(schedule, 360);
  setTimeout(schedule, 900);
})();
</script>
""".trimIndent()

private fun buildFrontendDocument(
    html: String,
    isFullDocument: Boolean,
    textColorHex: String,
    charName: String,
    userName: String,
    allowExternalCdn: Boolean,
    includeAutoHeight: Boolean,
): String {
    val csp =
        if (allowExternalCdn) {
            "default-src 'self' https: data: blob: 'unsafe-inline' 'unsafe-eval'; img-src 'self' https: data: blob:; style-src 'self' https: 'unsafe-inline'; script-src 'self' https: 'unsafe-inline' 'unsafe-eval'; font-src 'self' https: data:;"
        } else {
            "default-src 'self' data: blob:; style-src 'self' 'unsafe-inline' data:; script-src 'self' 'unsafe-inline' 'unsafe-eval'; img-src 'self' data: blob:; font-src 'self' data:; connect-src 'self'; form-action 'none'; base-uri 'self'; frame-src 'none'"
        }
    val shim = buildTavernShimScript(charName, userName)
    val measure = if (includeAutoHeight) buildMeasureScript() else ""
    val headInject =
        """
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="$csp">
        $shim
        """.trimIndent()

    if (isFullDocument) {
        fun replaceFirstHit(src: String, re: Regex, transform: (MatchResult) -> String): String {
            val m = re.find(src) ?: return src
            return buildString(src.length + 256) {
                append(src, 0, m.range.first)
                append(transform(m))
                append(src, m.range.last + 1, src.length)
            }
        }
        // 完整 HTML 文档（重前端）：无损保留原文档的 <head>/<style>/<body>，仅注入兼容桥与高度探测
        val withHead =
            when {
                headOpenRe.containsMatchIn(html) ->
                    replaceFirstHit(html, headOpenRe) { "${it.value}\n$headInject\n" }
                htmlOpenRe.containsMatchIn(html) ->
                    replaceFirstHit(html, htmlOpenRe) { "${it.value}\n<head>$headInject</head>\n" }
                else -> "$headInject\n$html"
            }
        val baseGuardStyle =
            "<style>html,body{max-width:100vw;overflow-x:hidden;${if (includeAutoHeight) "height:auto !important;min-height:0 !important;" else ""}}</style>"
        val withStyle = replaceFirstHit(withHead, headCloseRe) { "$baseGuardStyle\n${it.value}" }
        return if (measure.isBlank()) withStyle
        else if (bodyCloseRe.containsMatchIn(withStyle))
            replaceFirstHit(withStyle, bodyCloseRe) { "$measure\n${it.value}" }
        else "$withStyle\n$measure"
    }

    return """
<!doctype html>
<html>
<head>
$headInject
<style>
html,body{background:transparent;color:#$textColorHex;margin:0;padding:0;width:100%;overflow-wrap:anywhere;font:13.5px/1.5 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif}
*{box-sizing:border-box;max-width:100%}
img{height:auto}
table{display:block;overflow:auto}
</style>
</head>
<body>
<main id="br-root">$html</main>
$measure
</body>
</html>
""".trimIndent()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Ui.StatusBarWebView(
    html: String,
    chatId: String?,
    input: ((String) -> Unit)?,
    send: ((String) -> Unit)?,
    isFullDocument: Boolean = false,
    isHeavy: Boolean = false,
    isInvisibleScriptOnly: Boolean = false,
    onSlash: ((String) -> String)? = null,
) {
    val color = ink.text.toArgb().and(0xffffff).toString(16).padStart(6, '0')
    var height by remember(html) {
        mutableIntStateOf(
            when {
                isInvisibleScriptOnly -> 0
                isHeavy -> 240
                else -> 52
            }
        )
    }
    var blockedHost by remember(html, pref.allowFrontendExternalCdn) { mutableStateOf<String?>(null) }
    var fullScreen by remember { mutableStateOf(false) }

    val chat = chatId?.let { id -> l.chats.firstOrNull { it.id == id } }
    val card = chat?.let { c -> l.cards.firstOrNull { it.id == c.characterId } }
    val persona = l.persona(chat)
    val charName = card?.name?.lineSequence()?.firstOrNull()?.trim().orEmpty().ifBlank { "角色" }
    val userName = persona.name.ifBlank { "你" }

    val allowCdn = pref.allowFrontendExternalCdn
    val body =
        remember(html, color, isFullDocument, charName, userName, allowCdn) {
            buildFrontendDocument(
                html = html,
                isFullDocument = isFullDocument,
                textColorHex = color,
                charName = charName,
                userName = userName,
                allowExternalCdn = allowCdn,
                includeAutoHeight = true,
            )
        }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth()) {
            val viewHeight =
                if (isInvisibleScriptOnly && height <= 4) 0.dp
                else height.coerceIn(if (isInvisibleScriptOnly) 0 else 28, 2200).dp
            EmbeddedFrontendWebView(
                document = body,
                chatId = chatId,
                card = card,
                charName = charName,
                userName = userName,
                allowCdn = allowCdn,
                modifier = Modifier.fillMaxWidth().height(viewHeight),
                onHeight = { height = it },
                onBlockedExternal = { host -> if (blockedHost == null) blockedHost = host },
                input = input,
                send = send,
                onSlash = onSlash,
            )
            if (!isInvisibleScriptOnly && (isHeavy || height > 380)) {
                Row(
                    Modifier.align(Alignment.TopEnd)
                        .padding(top = 4.dp, end = 4.dp)
                        .clip(CircleShape)
                        .background(Color(0xAA17181A))
                        .border(0.6.dp, Color(0x40FFFFFF), CircleShape)
                        .clickable { fullScreen = true }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        Icons.Rounded.OpenInFull,
                        "全屏交互",
                        Modifier.size(11.dp),
                        tint = Color(0xFFEAECEF),
                    )
                    Text("全屏", fontSize = 10.sp, color = Color(0xFFEAECEF))
                }
            }
        }
        blockedHost?.let { host ->
            if (!allowCdn) {
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ink.primary.copy(alpha = 0.14f))
                        .border(0.6.dp, ink.primary.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .clickable {
                            preference { it.copy(allowFrontendExternalCdn = true) }
                            blockedHost = null
                            toast("已放行重前端外部 CDN 资源")
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.Public, null, Modifier.size(14.dp), tint = ink.primary)
                    Text(
                        "该重前端卡片请求加载外部资源 ($host) · 点按放行",
                        fontSize = 11.sp,
                        color = ink.text,
                    )
                }
            }
        }
    }

    if (fullScreen) {
        val fullDoc =
            remember(html, color, isFullDocument, charName, userName, allowCdn) {
                buildFrontendDocument(
                    html = html,
                    isFullDocument = isFullDocument,
                    textColorHex = color,
                    charName = charName,
                    userName = userName,
                    allowExternalCdn = allowCdn,
                    includeAutoHeight = false,
                )
            }
        Dialog(
            onDismissRequest = { fullScreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(Modifier.fillMaxSize().background(ink.bg).systemBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "$charName · 前端交互视图",
                        Modifier.weight(1f),
                        fontSize = 14.sp,
                        color = ink.text,
                    )
                    IconButton({ fullScreen = false }) {
                        Icon(Icons.Rounded.Close, "关闭全屏", tint = ink.text)
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = ink.stroke)
                EmbeddedFrontendWebView(
                    document = fullDoc,
                    chatId = chatId,
                    card = card,
                    charName = charName,
                    userName = userName,
                    allowCdn = allowCdn,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onHeight = {},
                    onBlockedExternal = { host -> if (blockedHost == null) blockedHost = host },
                    input = {
                        fullScreen = false
                        input?.invoke(it)
                    },
                    send = {
                        fullScreen = false
                        send?.invoke(it)
                    },
                    onSlash = onSlash,
                )
            }
        }
    }
}

private class SyncVarCache {
    private val lock = Any()
    private val overrides = LinkedHashMap<String, String>()
    private var fullSnapshot: LinkedHashMap<String, String>? = null

    fun snapshot(base: Map<String, String>): Map<String, String> =
        synchronized(lock) {
            val replaced = fullSnapshot
            if (replaced != null) LinkedHashMap(replaced) else base + overrides
        }

    fun putSingle(k: String, v: String) =
        synchronized(lock) {
            fullSnapshot?.set(k, v) ?: run { overrides[k] = v }
        }

    fun merge(base: Map<String, String>, patchJson: String): Map<String, String> =
        synchronized(lock) {
            val current = snapshot(base)
            val merged = VariableStoreHelper.mergePatch(current, patchJson)
            if (fullSnapshot != null) {
                fullSnapshot = LinkedHashMap(merged)
            } else {
                overrides.putAll(merged)
            }
            merged
        }

    fun replace(fullJson: String): Map<String, String>? =
        synchronized(lock) {
            val next = VariableStoreHelper.replaceAll(fullJson) ?: return null
            overrides.clear()
            fullSnapshot = LinkedHashMap(next)
            next
        }

    fun clearCommittedSingle(k: String, v: String) =
        synchronized(lock) {
            if (overrides[k] == v) overrides.remove(k)
        }

    fun clearCommittedMerged(merged: Map<String, String>) =
        synchronized(lock) {
            merged.forEach { (k, v) -> if (overrides[k] == v) overrides.remove(k) }
        }

    fun clearCommittedReplaced(next: Map<String, String>) =
        synchronized(lock) {
            if (fullSnapshot == next) fullSnapshot = null
        }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Ui.EmbeddedFrontendWebView(
    document: String,
    chatId: String?,
    card: CharacterCard?,
    charName: String,
    userName: String,
    allowCdn: Boolean,
    modifier: Modifier,
    onHeight: (Int) -> Unit,
    onBlockedExternal: (String) -> Unit,
    input: ((String) -> Unit)?,
    send: ((String) -> Unit)?,
    onSlash: ((String) -> String)?,
) {
    val setInput by rememberUpdatedState(input)
    val submit by rememberUpdatedState(send)
    val slashHandler by rememberUpdatedState(onSlash)
    val heightHandler by rememberUpdatedState(onHeight)
    val blockedHandler by rememberUpdatedState(onBlockedExternal)
    val varCache = remember(chatId) { SyncVarCache() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun repoVarsMap(): Map<String, String> =
        if (chatId != null)
            repo.current.variables.filter { it.chatId == chatId }.associate { it.key to it.value }
        else emptyMap()

    fun currentVarsMap(): Map<String, String> = varCache.snapshot(repoVarsMap())

    key(document, chatId, allowCdn) {
        var bridgeRef: BarRouteBridge? = remember { null }
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    settings.apply {
                        allowFileAccess = false
                        allowContentAccess = false
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        blockNetworkLoads = !allowCdn
                        javaScriptCanOpenWindowsAutomatically = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    webChromeClient = WebChromeClient()
                    webViewClient =
                        object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String?) {
                                view.evaluateJavascript(
                                    "(function(){const r=document.getElementById('br-root');if(r&&window.BarRoute){const h=Math.ceil(Math.max(r.getBoundingClientRect().height,r.scrollHeight));window.BarRoute.reportHeight(h>0?h+2:0);}})();",
                                    null,
                                )
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest,
                            ): Boolean = true

                            override fun shouldInterceptRequest(
                                view: WebView,
                                request: WebResourceRequest,
                            ): WebResourceResponse? {
                                val url = request.url
                                val scheme = url.scheme?.lowercase().orEmpty()
                                if (scheme == "data" || scheme == "blob") return null
                                if (url.host.equals(VIRTUAL_HOST, ignoreCase = true)) {
                                    val path = url.path.orEmpty().removePrefix("/")
                                    if (path == "avatar" && card?.avatarPath != null) {
                                        val f = File(card.avatarPath!!)
                                        if (f.isFile) {
                                            return WebResourceResponse(
                                                mimeForExt(f.name),
                                                null,
                                                f.inputStream(),
                                            )
                                        }
                                    }
                                    if (path.startsWith("assets/") && card != null) {
                                        val base = repo.root.canonicalFile
                                        val files = card.assets.map { File(it.localPath).canonicalFile }
                                        val target = files.firstOrNull { file ->
                                            file.isFile && file.toPath().startsWith(base.toPath()) &&
                                                file.invariantSeparatorsPath.endsWith("/$path")
                                        }
                                        if (target != null) {
                                            return WebResourceResponse(
                                                mimeForExt(target.name),
                                                null,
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
                                        !com.barroute.network.security.PrivateNetworkSecurityInterceptor.local(
                                            url.host.orEmpty()
                                        )
                                ) {
                                    return null
                                }
                                val host = url.host ?: url.toString().take(40)
                                mainHandler.post { blockedHandler(host) }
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
                        BarRouteBridge(
                            readVar = { k -> currentVarsMap()[k].orEmpty() },
                            writeVarSync = { k, v -> varCache.putSingle(k, v) },
                            persistVarMain = { k, v ->
                                if (chatId != null) {
                                    act {
                                        repo.save(ChatVariable(chatId, k, v))
                                        varCache.clearCommittedSingle(k, v)
                                    }
                                }
                            },
                            readAllVarsJson = {
                                VariableStoreHelper.toJsonObject(currentVarsMap()).toString()
                            },
                            mergeVarsSync = { patchJson -> varCache.merge(repoVarsMap(), patchJson) },
                            persistMergedVarsMain = { merged ->
                                if (chatId != null) {
                                    act {
                                        repo.update {
                                            merged.entries.fold(this) { acc, (k, v) ->
                                                acc.put(ChatVariable(chatId, k, v))
                                            }
                                        }
                                        varCache.clearCommittedMerged(merged)
                                    }
                                }
                            },
                            replaceVarsSync = { fullJson -> varCache.replace(fullJson) },
                            persistReplacedVarsMain = { next ->
                                if (chatId != null) {
                                    act {
                                        repo.update {
                                            val cleared =
                                                copy(
                                                    variables =
                                                        variables.filterNot { it.chatId == chatId }
                                                )
                                            next.entries.fold(cleared) { acc, (k, v) ->
                                                acc.put(ChatVariable(chatId, k, v))
                                            }
                                        }
                                        varCache.clearCommittedReplaced(next)
                                    }
                                }
                            },
                            readChatMessagesJson = {
                                val c =
                                    chatId?.let { id ->
                                        repo.current.chats.firstOrNull { it.id == id }
                                    }
                                val msgs = if (c != null) repo.current.chain(c) else emptyList()
                                JsonArray(
                                    msgs.mapIndexed { idx, m ->
                                        buildJsonObject {
                                            put("message_id", idx)
                                            put("name", m.speakerName)
                                            put("role", m.role.name.lowercase())
                                            put("is_user", m.role == MessageRole.USER)
                                            put("is_hidden", m.isHidden)
                                            put("message", m.content)
                                        }
                                    }
                                ).toString()
                            },
                            expandMacroText = { raw ->
                                DisplayMacroExpander.expand(raw, charName, userName)
                            },
                            runSlash = { cmd -> slashHandler?.invoke(cmd) ?: "" },
                            input = { v -> setInput?.invoke(v) },
                            send = { v -> submit?.invoke(v) },
                            notifyToast = { msg -> toast(msg) },
                            height = { h -> heightHandler(h) },
                        )
                    bridgeRef = bridge
                    addJavascriptInterface(bridge, "BarRoute")
                    loadDataWithBaseURL(VIRTUAL_ORIGIN, document, "text/html", "UTF-8", null)
                }
            },
            onRelease = {
                mainHandler.removeCallbacksAndMessages(null)
                bridgeRef?.destroy()
                bridgeRef = null
                it.removeJavascriptInterface("BarRoute")
                it.stopLoading()
                it.loadUrl("about:blank")
                it.destroy()
            },
        )
    }
}
