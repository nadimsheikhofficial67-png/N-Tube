package com.edureminder.quicktube.desktop.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.edureminder.quicktube.core.common.DesktopDirs
import com.edureminder.quicktube.core.common.Format
import com.edureminder.quicktube.core.common.Urls
import com.edureminder.quicktube.core.data.BrowserRepository
import com.edureminder.quicktube.core.data.MediaRepository
import com.edureminder.quicktube.core.designsystem.PillButton
import com.edureminder.quicktube.core.designsystem.QtIconButton
import com.edureminder.quicktube.core.designsystem.icon.QtIcons
import com.edureminder.quicktube.core.designsystem.pressable
import com.edureminder.quicktube.core.downloadsheet.DownloadSheetController
import com.edureminder.quicktube.core.downloadsheet.SheetTarget
import com.edureminder.quicktube.core.extractor.FacebookReader
import com.edureminder.quicktube.core.extractor.InstagramReader
import com.edureminder.quicktube.core.extractor.PageMedia
import com.edureminder.quicktube.core.extractor.PageMediaParser
import com.edureminder.quicktube.core.model.DownloadOption
import com.edureminder.quicktube.core.model.FormatKind
import com.edureminder.quicktube.core.model.StreamProtocol
import com.edureminder.quicktube.core.ui.QtBackHandler
import com.edureminder.quicktube.desktop.NDownloaderState
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.koin.compose.koinInject
import java.awt.Canvas
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.KeyEvent
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.prefs.Preferences

data class DesktopPageVideo(
    val sources: List<String>,
    val playing: Boolean,
    val currentTime: Double,
    val duration: Double,
    val width: Double,
    val poster: String?,
    val link: String?,
)

data class DesktopCdnStream(
    val url: String,
    val isAudio: Boolean,
    val height: Int,
    val seenAt: Long = System.currentTimeMillis(),
)

data class DesktopBrowserUi(
    val url: String = "",
    val title: String = "",
    val loading: Boolean = true,
    val canGoBack: Boolean = false,
    val mainVideo: DesktopPageVideo? = null,
    val pagePhotos: List<String> = emptyList(),
    val cdnStreams: List<DesktopCdnStream> = emptyList(),
    val pageMedia: PageMedia? = null,
    val ogImage: String? = null,
)

/**
 * Real Chromium browser engine docked 100% INSIDE N Downloader's Canvas HWND via Win32 `SetParent` + `WS_CHILD`
 * (never opens a separate window!) and controlled via Chrome DevTools Protocol (CDP).
 *
 * Includes a global AWT `KeyEventDispatcher` -> CDP `Input.insertText` / `Input.dispatchKeyEvent` bridge so that
 * keyboard typing (`Email or username`, passwords, search, Backspace, Enter, Ctrl+V paste) works 100% inside the
 * embedded `WS_CHILD` browser!
 */
object EmbeddedBrowserEngine {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val _ui = MutableStateFlow(DesktopBrowserUi())
    val ui: StateFlow<DesktopBrowserUi> = _ui

    private val profileDir = File(DesktopDirs.data, "browser-profile").apply { mkdirs() }
    private val cookieFile = File(DesktopDirs.data, "cookies.txt")
    private val ndPrefs = Preferences.userRoot().node("com/edureminder/quicktube/ndownloader")

    @Volatile private var debugPort: Int = 0
    @Volatile private var browserProcess: Process? = null
    @Volatile private var browserHwnd: WinDef.HWND? = null
    @Volatile private var hostCanvas: Canvas? = null
    @Volatile private var ws: WebSocket? = null
    @Volatile private var wsConnected = false
    @Volatile private var userAgent: String = FacebookReader.DESKTOP_UA
    @Volatile private var latestCookiesHeader: String = ""
    @Volatile private var visibleWanted: Boolean = false
    @Volatile private var overlayHidden: Boolean = false
    @Volatile var addressBarEditing: Boolean = false

    private val msgIdGen = AtomicInteger(100)
    private val pendingCalls = ConcurrentHashMap<Int, CompletableDeferred<JsonObject?>>()

    /**
     * Forwards all keyboard events from N Downloader's AWT frame directly into the embedded `WS_CHILD` Chromium browser
     * via CDP `Input.insertText` and `Input.dispatchKeyEvent` whenever the browser is visible and the user is not typing
     * in the top Compose address bar!
     */
    private val keyDispatcher = KeyEventDispatcher { e ->
        if (!visibleWanted || overlayHidden || addressBarEditing || !wsConnected) return@KeyEventDispatcher false
        when (e.id) {
            KeyEvent.KEY_PRESSED -> {
                if (e.isControlDown) {
                    when (e.keyCode) {
                        KeyEvent.VK_V -> {
                            val clip = runCatching {
                                Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
                            }.getOrNull()
                            if (!clip.isNullOrEmpty()) {
                                sendCdpFireAndForget("Input.insertText", buildJsonObject { put("text", clip) })
                            }
                            return@KeyEventDispatcher true
                        }
                        KeyEvent.VK_A -> {
                            evaluateJsAsync("(function(){ var el = document.activeElement; if(el && el.select) el.select(); else document.execCommand('selectAll'); })()")
                            return@KeyEventDispatcher true
                        }
                        KeyEvent.VK_C -> {
                            scope.launch {
                                val sel = evaluateJsBlocking("(function(){ var el = document.activeElement; if(el && typeof el.selectionStart === 'number') return el.value.substring(el.selectionStart, el.selectionEnd); return window.getSelection().toString(); })()")
                                if (!sel.isNullOrEmpty()) {
                                    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(sel), null) }
                                }
                            }
                            return@KeyEventDispatcher true
                        }
                    }
                    return@KeyEventDispatcher false
                }
                val special = when (e.keyCode) {
                    KeyEvent.VK_BACK_SPACE -> Triple(8, "Backspace", "Backspace")
                    KeyEvent.VK_DELETE -> Triple(46, "Delete", "Delete")
                    KeyEvent.VK_ENTER -> Triple(13, "Enter", "Enter")
                    KeyEvent.VK_TAB -> Triple(9, "Tab", "Tab")
                    KeyEvent.VK_LEFT -> Triple(37, "ArrowLeft", "ArrowLeft")
                    KeyEvent.VK_UP -> Triple(38, "ArrowUp", "ArrowUp")
                    KeyEvent.VK_RIGHT -> Triple(39, "ArrowRight", "ArrowRight")
                    KeyEvent.VK_DOWN -> Triple(40, "ArrowDown", "ArrowDown")
                    KeyEvent.VK_HOME -> Triple(36, "Home", "Home")
                    KeyEvent.VK_END -> Triple(35, "End", "End")
                    else -> null
                }
                if (special != null) {
                    val (vk, keyName, codeName) = special
                    dispatchSpecialKey(vk, keyName, codeName)
                    return@KeyEventDispatcher true
                }
                // Consume regular printable key-downs so Compose shortcuts don't steal them
                if (!e.isAltDown && !e.isMetaDown && e.keyChar.code >= 32 && e.keyChar.code != 127) {
                    return@KeyEventDispatcher true
                }
                false
            }
            KeyEvent.KEY_TYPED -> {
                if (e.isControlDown || e.isAltDown || e.isMetaDown) return@KeyEventDispatcher false
                val ch = e.keyChar
                if (ch.code >= 32 && ch.code != 127) {
                    sendCdpFireAndForget("Input.insertText", buildJsonObject { put("text", ch.toString()) })
                    return@KeyEventDispatcher true
                }
                false
            }
            else -> false
        }
    }

    init {
        runCatching {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyDispatcher)
        }
    }

    private fun dispatchSpecialKey(vk: Int, keyName: String, codeName: String) {
        scope.launch {
            val down = buildJsonObject {
                put("type", if (vk == 13) "keyDown" else "rawKeyDown")
                put("windowsVirtualKeyCode", vk)
                put("nativeVirtualKeyCode", vk)
                put("key", keyName)
                put("code", codeName)
                if (vk == 13) {
                    put("text", "\r")
                    put("unmodifiedText", "\r")
                }
            }
            val up = buildJsonObject {
                put("type", "keyUp")
                put("windowsVirtualKeyCode", vk)
                put("nativeVirtualKeyCode", vk)
                put("key", keyName)
                put("code", codeName)
            }
            sendCdp("Input.dispatchKeyEvent", down)
            sendCdp("Input.dispatchKeyEvent", up)
        }
    }

    private const val POPUP_INTERCEPT_JS = """
(function(){
  try {
    Object.defineProperty(navigator, 'webdriver', {get: () => undefined});
    // Redirect OAuth / target=_blank popups ("Continue with Google", etc.) inside the same embedded view
    window.open = function(url) {
      if (url && /^https?:/.test(url)) { window.location.href = url; }
      return window;
    };
    document.addEventListener('click', function(e) {
      var a = e.target && e.target.closest ? e.target.closest('a[target="_blank"]') : null;
      if (a && a.href && /^https?:/.test(a.href)) {
        a.removeAttribute('target');
      }
    }, true);
  } catch(e) {}
})();
"""

    private const val DOM_SCAN_JS = """
(function(){try{
  var vids = [], all = new Set();
  function walk(root){
    if(!root || !root.querySelectorAll) return;
    root.querySelectorAll('video').forEach(function(v){ all.add(v); });
    root.querySelectorAll('*').forEach(function(el){ if(el.shadowRoot) walk(el.shadowRoot); });
  }
  walk(document);
  var POST = 'a[href*="/video/"],a[href*="/videos/"],a[href*="/photo/"],a[href*="/reel/"],a[href*="/reels/"],a[href*="/p/"],a[href*="/stories/"],a[href*="/status/"],a[href*="?v="],a[href*="/watch/"]';
  function findLink(v){
    try{
      var e = v;
      for(var i=0; i<15 && e; i++){
        if(e.tagName === 'A' && e.matches && e.matches(POST)) return e.href;
        if(e.querySelectorAll){
          var a = e.querySelectorAll(POST), h = new Set(), first = '';
          a.forEach(function(x){ if(x.href){ h.add(x.href.split('?')[0]); if(!first) first = x.href; } });
          if(h.size === 1) return first;
        }
        e = e.parentElement;
      }
    }catch(x){}
    return '';
  }
  all.forEach(function(v){
    var r = v.getBoundingClientRect(), s = [];
    if(v.currentSrc && /^https?:/.test(v.currentSrc)) s.push(v.currentSrc);
    if(v.src && /^https?:/.test(v.src)) s.push(v.src);
    v.querySelectorAll('source').forEach(function(x){ if(x.src && /^https?:/.test(x.src)) s.push(x.src); });
    if(r.width >= 50 || !v.paused){
      vids.push({
        s: s,
        p: !v.paused && !v.ended,
        t: v.currentTime || 0,
        d: isFinite(v.duration) ? v.duration : -1,
        w: r.width || 0,
        po: v.poster || '',
        k: findLink(v)
      });
    }
  });
  var photos = [];
  document.querySelectorAll('img').forEach(function(img){
    var r = img.getBoundingClientRect();
    var nw = img.naturalWidth || r.width || 0;
    var nh = img.naturalHeight || r.height || 0;
    if(r.width >= 150 && r.height >= 150 && nw >= 180 && nh >= 180 && r.bottom > 0 && r.top < (window.innerHeight || 1000)){
      var best = img.currentSrc || img.src || '';
      if(img.srcset){
        var parts = img.srcset.split(',');
        var last = parts[parts.length - 1].trim().split(/\s+/)[0];
        if(/^https?:/.test(last)) best = last;
      }
      if(/pbs\.twimg\.com\/media\//.test(best)){
        best = best.replace(/name=[a-z0-9_]+/i, 'name=orig');
      }
      if(/^https?:/.test(best) && !/\.svg(\?|$)/i.test(best) && photos.indexOf(best) < 0){
        photos.push(best);
      }
    }
  });
  function meta(p){
    var m = document.querySelector('meta[property="'+p+'"],meta[name="'+p+'"]');
    return m ? m.content : '';
  }
  return JSON.stringify({
    url: location.href,
    title: meta('og:title') || document.title || '',
    img: meta('og:image') || '',
    ua: navigator.userAgent || '',
    vids: vids,
    photos: photos.slice(0, 20)
  });
}catch(e){ return '{}'; }})()
"""

    fun attachCanvas(canvas: Canvas, initialUrl: String) {
        hostCanvas = canvas
        visibleWanted = true
        canvas.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent?) = syncBounds()
            override fun componentMoved(e: ComponentEvent?) = syncBounds()
            override fun componentShown(e: ComponentEvent?) = syncBounds()
        })
        scope.launch {
            ensureBrowserStarted(initialUrl)
        }
    }

    fun setOverlayHidden(hidden: Boolean) {
        overlayHidden = hidden
        val hwnd = browserHwnd ?: return
        if (!DesktopDirs.isWindows) return
        if (hidden || !visibleWanted) {
            User32.INSTANCE.ShowWindow(hwnd, WinUser.SW_HIDE)
            if (hidden) evaluateJsAsync("document.querySelectorAll('video').forEach(function(v){try{v.pause();}catch(e){}});")
        } else {
            User32.INSTANCE.ShowWindow(hwnd, WinUser.SW_SHOW)
            syncBounds()
        }
    }

    fun detachCanvas() {
        visibleWanted = false
        val hwnd = browserHwnd
        if (hwnd != null && DesktopDirs.isWindows) {
            User32.INSTANCE.ShowWindow(hwnd, WinUser.SW_HIDE)
            evaluateJsAsync("document.querySelectorAll('video').forEach(function(v){try{v.pause();}catch(e){}});")
        }
        hostCanvas = null
    }

    fun shutdown() {
        visibleWanted = false
        runCatching { ws?.close(1000, "shutdown") }
        ws = null
        wsConnected = false
        val hwnd = browserHwnd
        browserHwnd = null
        if (hwnd != null && DesktopDirs.isWindows) {
            runCatching { User32.INSTANCE.PostMessage(hwnd, WinUser.WM_CLOSE, WinDef.WPARAM(0), WinDef.LPARAM(0)) }
        }
        runCatching { browserProcess?.destroyForcibly() }
        browserProcess = null
    }

    fun navigate(url: String) {
        val target = if (Urls.looksLikeUrl(url)) Urls.normalize(url) else Urls.googleSearch(url)
        _ui.update { it.copy(url = target, loading = true, mainVideo = null, pagePhotos = emptyList(), cdnStreams = emptyList(), pageMedia = null) }
        scope.launch {
            if (!wsConnected) {
                ensureBrowserStarted(target)
            } else {
                sendCdp("Page.navigate", buildJsonObject { put("url", target) })
            }
        }
    }

    fun goBack() {
        evaluateJsAsync("window.history.back();")
    }

    fun reload() {
        scope.launch { sendCdp("Page.reload") }
    }

    fun syncBounds() {
        if (!DesktopDirs.isWindows) return
        val canvas = hostCanvas ?: return
        val hwnd = browserHwnd ?: return
        if (!canvas.isShowing || !visibleWanted || overlayHidden) return
        val w = canvas.width.coerceAtLeast(100)
        val h = canvas.height.coerceAtLeast(100)
        // Docked WS_CHILD inside canvasHwnd: crops Chromium's 32px --app top bar and 8px borders inside the clipping Canvas!
        User32.INSTANCE.MoveWindow(hwnd, -8, -32, w + 16, h + 40, true)
    }

    private suspend fun ensureBrowserStarted(startUrl: String) {
        val hwnd = browserHwnd
        if (hwnd != null && wsConnected && User32.INSTANCE.IsWindow(hwnd)) {
            withContext(Dispatchers.Main) {
                dockIntoCanvas(hwnd)
            }
            if (_ui.value.url != startUrl && startUrl.isNotBlank()) {
                sendCdp("Page.navigate", buildJsonObject { put("url", startUrl) })
            }
            return
        }

        val exe = findChromiumExecutable() ?: return
        val port = if (debugPort > 0) debugPort else ServerSocket(0).use { it.localPort }.also { debugPort = it }

        if (!isPortOpen(port)) {
            runCatching { File(profileDir, "SingletonLock").delete() }
            val cmd = listOf(
                exe.absolutePath,
                "--user-data-dir=${profileDir.absolutePath}",
                "--app=$startUrl",
                "--remote-debugging-port=$port",
                "--remote-allow-origins=*",
                "--no-first-run",
                "--no-default-browser-check",
                "--disable-features=Translate,OverscrollHistoryNavigation",
                "--window-size=1100,760",
                "--window-position=-32000,-32000",
            )
            browserProcess = runCatching { ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull()
        }

        var wsUrl: String? = null
        for (attempt in 1..40) {
            wsUrl = fetchDebuggerWsUrl(port)
            if (wsUrl != null) break
            delay(150)
        }
        if (wsUrl == null) return

        connectWebSocket(wsUrl)
        delay(180)

        val marker = "__ND_HWND_${System.currentTimeMillis()}__"
        evaluateJsBlocking("(function(){ window.__ndOldTitle = document.title; document.title = '$marker'; })()")
        var foundHwnd: WinDef.HWND? = null
        for (attempt in 1..25) {
            foundHwnd = findWindowByTitle(marker) ?: findOffscreenBrowserWindow()
            if (foundHwnd != null) break
            delay(100)
        }
        evaluateJsBlocking("(function(){ if(window.__ndOldTitle != null) document.title = window.__ndOldTitle; })()")
        evaluateJsBlocking(POPUP_INTERCEPT_JS)

        if (foundHwnd != null) {
            browserHwnd = foundHwnd
            withContext(Dispatchers.Main) {
                dockIntoCanvas(foundHwnd)
            }
        }
        if (_ui.value.url.isBlank()) {
            _ui.update { it.copy(url = startUrl, loading = false) }
        }
        startMonitorLoop()
    }

    /** Docks the Chromium window 100% INSIDE N Downloader's Canvas HWND via SetParent + WS_CHILD (like Screenshot 2). */
    private fun dockIntoCanvas(hwnd: WinDef.HWND) {
        if (!DesktopDirs.isWindows) return
        val canvas = hostCanvas ?: return
        if (!canvas.isDisplayable) return
        val ptr: Pointer = runCatching { Native.getComponentPointer(canvas) }.getOrNull() ?: return
        val canvasHwnd = WinDef.HWND(ptr)

        val style = User32.INSTANCE.GetWindowLong(hwnd, WinUser.GWL_STYLE)
        val removeFlags = WinUser.WS_CAPTION or WinUser.WS_THICKFRAME or WinUser.WS_MINIMIZEBOX or WinUser.WS_MAXIMIZEBOX or WinUser.WS_SYSMENU or WinUser.WS_POPUP
        val childStyle = (style and removeFlags.inv()) or WinUser.WS_CHILD or WinUser.WS_VISIBLE or 0x04000000 or 0x02000000
        User32.INSTANCE.SetWindowLong(hwnd, WinUser.GWL_STYLE, childStyle)
        User32.INSTANCE.SetParent(hwnd, canvasHwnd)

        val bThread = User32.INSTANCE.GetWindowThreadProcessId(hwnd, null)
        val cThread = User32.INSTANCE.GetWindowThreadProcessId(canvasHwnd, null)
        if (bThread != 0 && cThread != 0 && bThread != cThread) {
            runCatching { User32.INSTANCE.AttachThreadInput(WinDef.DWORD(bThread.toLong()), WinDef.DWORD(cThread.toLong()), true) }
        }
        if (visibleWanted && !overlayHidden && !NDownloaderState.hasActiveModal) {
            User32.INSTANCE.ShowWindow(hwnd, WinUser.SW_SHOW)
            syncBounds()
        } else {
            User32.INSTANCE.ShowWindow(hwnd, WinUser.SW_HIDE)
        }
    }

    private fun findWindowByTitle(marker: String): WinDef.HWND? {
        if (!DesktopDirs.isWindows) return null
        var match: WinDef.HWND? = null
        User32.INSTANCE.EnumWindows({ h, _ ->
            val buf = CharArray(512)
            val len = User32.INSTANCE.GetWindowText(h, buf, buf.size)
            if (len > 0 && String(buf, 0, len).contains(marker)) {
                match = h
                false
            } else true
        }, null)
        return match
    }

    private fun findOffscreenBrowserWindow(): WinDef.HWND? {
        if (!DesktopDirs.isWindows) return null
        var match: WinDef.HWND? = null
        User32.INSTANCE.EnumWindows({ h, _ ->
            val cls = CharArray(128)
            val cLen = User32.INSTANCE.GetClassName(h, cls, cls.size)
            if (cLen > 0 && String(cls, 0, cLen) == "Chrome_WidgetWin_1") {
                val style = User32.INSTANCE.GetWindowLong(h, WinUser.GWL_STYLE)
                val rect = WinDef.RECT()
                User32.INSTANCE.GetWindowRect(h, rect)
                if (rect.left <= -15000 && (style and WinUser.WS_VISIBLE) != 0) {
                    match = h
                    return@EnumWindows false
                }
            }
            true
        }, null)
        return match
    }

    private fun isPortOpen(port: Int): Boolean = runCatching {
        val req = Request.Builder().url("http://127.0.0.1:$port/json/version").build()
        http.newCall(req).execute().use { it.isSuccessful }
    }.getOrDefault(false)

    private fun fetchDebuggerWsUrl(port: Int): String? = runCatching {
        val req = Request.Builder().url("http://127.0.0.1:$port/json").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val arr = json.parseToJsonElement(r.body.string()).jsonArray
            val page = arr.firstOrNull {
                val o = it.jsonObject
                o["type"]?.jsonPrimitive?.contentOrNull == "page" &&
                    o["webSocketDebuggerUrl"]?.jsonPrimitive?.contentOrNull != null
            }?.jsonObject ?: arr.firstOrNull()?.jsonObject
            page?.get("webSocketDebuggerUrl")?.jsonPrimitive?.contentOrNull
        }
    }.getOrNull()

    private fun connectWebSocket(wsUrl: String) {
        runCatching { ws?.close(1000, "reconnect") }
        val req = Request.Builder().url(wsUrl).build()
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                wsConnected = true
                scope.launch {
                    sendCdp("Page.enable")
                    sendCdp("Network.enable")
                    sendCdp("Runtime.enable")
                    sendCdp("Page.addScriptToEvaluateOnNewDocument", buildJsonObject { put("source", POPUP_INTERCEPT_JS) })
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                val id = obj["id"]?.jsonPrimitive?.intOrNull
                if (id != null) {
                    pendingCalls.remove(id)?.complete(obj["result"]?.jsonObject)
                    return
                }
                val method = obj["method"]?.jsonPrimitive?.contentOrNull ?: return
                val params = obj["params"]?.jsonObject ?: return
                when (method) {
                    "Network.requestWillBeSent" -> {
                        val reqUrl = params["request"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull ?: return
                        onNetworkUrlSeen(reqUrl)
                    }
                    "Network.responseReceived" -> {
                        val resp = params["response"]?.jsonObject ?: return
                        val respUrl = resp["url"]?.jsonPrimitive?.contentOrNull ?: return
                        val mime = resp["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                        if (mime.startsWith("video/") || mime.startsWith("audio/") || "mpegurl" in mime) {
                            onNetworkUrlSeen(respUrl, mime)
                        }
                    }
                    "Page.windowOpen" -> {
                        // Any popup window (like "Continue with Google") opens directly inside our embedded browser!
                        val popUrl = params["url"]?.jsonPrimitive?.contentOrNull
                        if (!popUrl.isNullOrBlank() && popUrl.startsWith("http")) {
                            scope.launch { sendCdp("Page.navigate", buildJsonObject { put("url", popUrl) }) }
                        }
                    }
                    "Page.frameNavigated", "Page.navigatedWithinDocument" -> {
                        val newUrl = params["url"]?.jsonPrimitive?.contentOrNull
                            ?: params["frame"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                        if (newUrl != null && newUrl.startsWith("http")) {
                            _ui.update { s ->
                                if (s.url.substringBefore('#') == newUrl.substringBefore('#')) s.copy(url = newUrl, loading = false)
                                else {
                                    val cutoff = System.currentTimeMillis() - 2500
                                    s.copy(
                                        url = newUrl, loading = false, mainVideo = null, pagePhotos = emptyList(),
                                        pageMedia = null, cdnStreams = s.cdnStreams.filter { it.seenAt >= cutoff },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                wsConnected = false
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                wsConnected = false
            }
        })
    }

    private fun onNetworkUrlSeen(rawUrl: String, mime: String = "") {
        if (!rawUrl.startsWith("http") || "googlevideo.com" in rawUrl) return
        val lower = rawUrl.lowercase()
        val isMediaExt = lower.contains(".mp4") || lower.contains(".m4a") || lower.contains(".m3u8") ||
            lower.contains(".webm") || lower.contains(".mov") || lower.contains("mime_type=video") ||
            mime.startsWith("video/") || mime.startsWith("audio/")
        if (!isMediaExt) return

        val cleanUrl = if ("cdninstagram.com" in lower || "fbcdn.net" in lower) {
            rawUrl.replace(Regex("""[?&]byte(?:start|end)=\d+"""), "")
                .replace(Regex("""\?&"""), "?")
        } else rawUrl

        val efgTag = decodeEfgTag(cleanUrl).lowercase()
        val isAudio = mime.startsWith("audio/") || lower.contains(".m4a") || "audio" in efgTag || "heaac" in efgTag || "aac" in efgTag
        val height = Regex("""\.(\d{3,4})\.""").find(efgTag)?.groupValues?.get(1)?.toIntOrNull() ?: when {
            "1080" in efgTag || "1080" in lower -> 1080
            "720" in efgTag || "720" in lower -> 720
            "480" in efgTag || "480" in lower -> 480
            else -> 0
        }

        _ui.update { s ->
            val filtered = s.cdnStreams.filterNot { it.url == cleanUrl }.takeLast(35)
            s.copy(cdnStreams = filtered + DesktopCdnStream(cleanUrl, isAudio, height))
        }
    }

    private fun decodeEfgTag(url: String): String = runCatching {
        val efg = Regex("""[?&]efg=([^&]+)""").find(url)?.groupValues?.get(1) ?: return ""
        val raw = java.net.URLDecoder.decode(efg, "UTF-8").replace('-', '+').replace('_', '/')
        String(java.util.Base64.getDecoder().decode(raw + "=".repeat((4 - raw.length % 4) % 4)))
    }.getOrDefault("")

    @Volatile private var monitorStarted = false
    private fun startMonitorLoop() {
        if (monitorStarted) return
        monitorStarted = true
        scope.launch {
            var tick = 0
            while (isActive) {
                delay(900)
                if (!wsConnected || !visibleWanted) continue
                withContext(Dispatchers.Main) { syncBounds() }
                scanDom()
                if (tick++ % 4 == 0) {
                    exportCookiesToDisk()
                }
            }
        }
    }

    private suspend fun scanDom() {
        val raw = evaluateJsBlocking(DOM_SCAN_JS) ?: return
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        val url = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val img = obj["img"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        obj["ua"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { userAgent = it }

        val vids = obj["vids"]?.jsonArray?.mapNotNull { el ->
            val v = el.jsonObject
            val srcs = v["s"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.distinct().orEmpty()
            DesktopPageVideo(
                sources = srcs,
                playing = v["p"]?.jsonPrimitive?.booleanOrNull == true,
                currentTime = v["t"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                duration = v["d"]?.jsonPrimitive?.doubleOrNull ?: -1.0,
                width = v["w"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                poster = v["po"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
                link = v["k"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            )
        }.orEmpty()

        val photos = obj["photos"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val bestVideo = vids.filter { it.playing || it.currentTime > 0.1 || it.width >= 140 }.maxByOrNull {
            (if (it.playing) 10000.0 else 0.0) + it.width
        } ?: vids.firstOrNull()

        _ui.update { s ->
            val urlChanged = url.isNotBlank() && s.url.substringBefore('#') != url.substringBefore('#')
            s.copy(
                url = if (url.isNotBlank()) url else s.url,
                title = if (title.isNotBlank()) title else s.title,
                loading = false,
                canGoBack = true,
                mainVideo = bestVideo ?: if (urlChanged) null else s.mainVideo,
                pagePhotos = if (photos.isNotEmpty()) photos else if (urlChanged) emptyList() else s.pagePhotos,
                ogImage = img ?: s.ogImage,
            )
        }
    }

    suspend fun exportCookiesToDisk(): String {
        val res = sendCdp("Network.getAllCookies") ?: return latestCookiesHeader
        val arr = res["cookies"]?.jsonArray ?: return latestCookiesHeader
        val currentHost = Urls.host(_ui.value.url).orEmpty().lowercase()
        val netscape = StringBuilder("# Netscape HTTP Cookie File\n")
        val headerParts = mutableListOf<String>()

        for (el in arr) {
            val c = el.jsonObject
            val name = c["name"]?.jsonPrimitive?.contentOrNull ?: continue
            val value = c["value"]?.jsonPrimitive?.contentOrNull ?: continue
            val domain = c["domain"]?.jsonPrimitive?.contentOrNull ?: continue
            val path = c["path"]?.jsonPrimitive?.contentOrNull ?: "/"
            val secure = if (c["secure"]?.jsonPrimitive?.booleanOrNull == true) "TRUE" else "FALSE"
            val expires = c["expires"]?.jsonPrimitive?.doubleOrNull?.toLong()?.takeIf { it > 0 } ?: (System.currentTimeMillis() / 1000 + 86400 * 30)
            val includeSub = if (domain.startsWith(".")) "TRUE" else "FALSE"
            netscape.append("$domain\t$includeSub\t$path\t$secure\t$expires\t$name\t$value\n")

            val cleanDom = domain.trimStart('.').lowercase()
            if (currentHost.isNotEmpty() && (currentHost == cleanDom || currentHost.endsWith(".$cleanDom"))) {
                headerParts += "$name=$value"
            }
        }
        runCatching { cookieFile.writeText(netscape.toString()) }
        val cookieStr = headerParts.joinToString("; ")
        if (cookieStr.isNotBlank()) {
            latestCookiesHeader = cookieStr
            runCatching { ndPrefs.put("custom_cookie", cookieStr) }
        }
        return latestCookiesHeader
    }

    fun sessionHeaders(): Map<String, String> = buildMap {
        put("User-Agent", userAgent)
        if (_ui.value.url.isNotBlank()) put("Referer", _ui.value.url)
        if (latestCookiesHeader.isNotBlank()) put("Cookie", latestCookiesHeader)
    }

    suspend fun pageFetch(targetUrl: String, headers: Map<String, String> = emptyMap()): String? {
        val hdrJson = buildJsonObject { headers.forEach { (k, v) -> put(k, v) } }.toString()
        val safeUrl = buildJsonObject { put("u", targetUrl) }.toString()
        val js = """
            (async function(){
              try {
                var u = ($safeUrl).u;
                var r = await fetch(u, { credentials: 'include', headers: $hdrJson });
                return r.ok ? await r.text() : null;
              } catch(e) { return null; }
            })()
        """.trimIndent()
        return evaluateJsBlocking(js, awaitPromise = true)
    }

    suspend fun grabPageHtml(): String? = evaluateJsBlocking("document.documentElement.outerHTML")

    private fun evaluateJsAsync(expression: String) {
        scope.launch { evaluateJsBlocking(expression) }
    }

    private suspend fun evaluateJsBlocking(expression: String, awaitPromise: Boolean = false): String? {
        val params = buildJsonObject {
            put("expression", expression)
            put("returnByValue", true)
            if (awaitPromise) put("awaitPromise", true)
        }
        val res = sendCdp("Runtime.evaluate", params) ?: return null
        return res["result"]?.jsonObject?.get("value")?.jsonPrimitive?.contentOrNull
    }

    private fun sendCdpFireAndForget(method: String, params: JsonObject = buildJsonObject {}) {
        val socket = ws ?: return
        val id = msgIdGen.incrementAndGet()
        val msg = buildJsonObject {
            put("id", id)
            put("method", method)
            put("params", params)
        }.toString()
        socket.send(msg)
    }

    private suspend fun sendCdp(method: String, params: JsonObject = buildJsonObject {}): JsonObject? {
        val socket = ws ?: return null
        val id = msgIdGen.incrementAndGet()
        val deferred = CompletableDeferred<JsonObject?>()
        pendingCalls[id] = deferred
        val msg = buildJsonObject {
            put("id", id)
            put("method", method)
            put("params", params)
        }.toString()
        if (!socket.send(msg)) {
            pendingCalls.remove(id)
            return null
        }
        return withTimeoutOrNull(8_000) { deferred.await() }.also { pendingCalls.remove(id) }
    }

    private fun findChromiumExecutable(): File? {
        // Put Microsoft Edge WebView/Chromium first so it never collides with an open user Chrome instance!
        val candidates = listOf(
            """C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe""",
            """C:\Program Files\Microsoft\Edge\Application\msedge.exe""",
            """C:\Program Files\BraveSoftware\Brave-Browser\Application\brave.exe""",
            """C:\Program Files\Google\Chrome\Application\chrome.exe""",
        )
        return candidates.map(::File).firstOrNull { it.isFile }
    }
}

@Composable
fun DesktopBrowserScreen(
    startUrl: String,
    autoDownload: Boolean = false,
    onClose: () -> Unit,
    onOpenVideo: (String) -> Unit,
    onBulk: (name: String, links: List<String>) -> Unit,
) {
    val sheet = koinInject<DownloadSheetController>()
    val browserRepo = koinInject<BrowserRepository>()
    val mediaRepo = koinInject<MediaRepository>()
    val scope = rememberCoroutineScope()

    val ui by EmbeddedBrowserEngine.ui.collectAsState()
    val sheetTarget by sheet.target.collectAsState()
    val showTg by NDownloaderState.showTelegramPopup.collectAsState()
    val admin by NDownloaderState.adminConfig.collectAsState()
    val dismissedNotice by NDownloaderState.dismissedNoticeId.collectAsState()

    val overlayActive = sheetTarget != null || showTg || admin.forceUpdate || admin.maintenance ||
        (admin.noticeActive && admin.noticeMsg.isNotBlank() && dismissedNotice != admin.noticeId)
    LaunchedEffect(overlayActive) {
        EmbeddedBrowserEngine.setOverlayHidden(overlayActive)
    }

    var editing by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf(TextFieldValue(startUrl)) }
    val addressFocus = remember { FocusRequester() }
    LaunchedEffect(editing) {
        EmbeddedBrowserEngine.addressBarEditing = editing
        if (editing) runCatching { addressFocus.requestFocus() }
    }
    var resolvingDownload by remember { mutableStateOf(false) }

    val isBookmarked by remember(ui.url) { browserRepo.isBookmarked(ui.url) }.collectAsState(false)

    fun triggerDownload() {
        if (resolvingDownload) return
        resolvingDownload = true
        scope.launch {
            try {
                EmbeddedBrowserEngine.exportCookiesToDisk()
                val currentUrl = ui.url.ifBlank { startUrl }
                val headers = EmbeddedBrowserEngine.sessionHeaders()
                val allOptions = mutableListOf<DownloadOption>()
                var resolvedTitle = ui.title.ifBlank { Urls.host(currentUrl) ?: "Download" }
                var resolvedThumb = ui.mainVideo?.poster ?: ui.pagePhotos.firstOrNull() ?: ui.ogImage

                // 1. Instagram Post / Reel / Carousel API (logged-in session)
                val igCode = InstagramReader.shortcode(currentUrl)
                    ?: ui.mainVideo?.link?.let(InstagramReader::shortcode)
                if (igCode != null) {
                    val apiJson = EmbeddedBrowserEngine.pageFetch(InstagramReader.apiUrl(igCode), InstagramReader.API_HEADERS)
                    val embedHtml = if (apiJson == null) EmbeddedBrowserEngine.pageFetch(InstagramReader.embedUrl(igCode)) else null
                    val post = withContext(Dispatchers.Default) {
                        apiJson?.let(InstagramReader::parseApi) ?: embedHtml?.let(InstagramReader::parseEmbed)
                    }
                    if (post != null && post.items.isNotEmpty()) {
                        resolvedTitle = post.title.ifBlank { resolvedTitle }
                        resolvedThumb = post.thumbnail ?: resolvedThumb
                        val single = post.items.size == 1
                        post.items.forEachIndexed { i, item ->
                            val n = if (single) "" else " ${i + 1}"
                            val size = if (item.width > 0 && item.height > 0) "${item.width} × ${item.height}" else ""
                            if (item.isVideo) {
                                allOptions += DownloadOption(
                                    id = "ig_v$i", kind = FormatKind.VIDEO,
                                    title = "Video$n (${item.height.takeIf { it > 0 } ?: 1080}p HD)",
                                    info = size.ifBlank { "MP4" }, ext = "mp4", mimeType = "video/mp4", url = item.url,
                                    height = minOf(item.width, item.height).takeIf { it > 0 } ?: 1080, thumbnail = item.thumbnail,
                                    protocol = StreamProtocol.HTTP,
                                )
                            } else {
                                allOptions += DownloadOption(
                                    id = "ig_p$i", kind = FormatKind.IMAGE,
                                    title = "Photo$n (Original HD)",
                                    info = size.ifBlank { "JPG" }, ext = "jpg", mimeType = "image/jpeg", url = item.url,
                                    thumbnail = item.thumbnail, protocol = StreamProtocol.HTTP,
                                )
                            }
                        }
                    }
                }

                // 2. Facebook Logged-In HTML Representations (Private/Friends videos, Reels, Watch)
                val html = EmbeddedBrowserEngine.grabPageHtml()
                val singleMediaUrl = ui.mainVideo?.link?.takeIf { Urls.namesOneMedia(it) } ?: currentUrl
                if (html != null && FacebookReader.isFacebook(currentUrl)) {
                    val fbPage = withContext(Dispatchers.Default) { FacebookReader.parse(html, singleMediaUrl) }
                    if (fbPage != null && fbPage.options.isNotEmpty()) {
                        resolvedTitle = fbPage.title.ifBlank { resolvedTitle }
                        resolvedThumb = fbPage.thumbnail ?: resolvedThumb
                        fbPage.options.forEach { opt ->
                            if (allOptions.none { it.url == opt.url }) allOptions += opt
                        }
                    }
                }

                // 3. Live Sniffed CDN Video + Audio Streams (Instagram Stories, Highlights, Reels, Facebook, X, TikTok, etc.)
                val videoStreams = ui.cdnStreams.filter { !it.isAudio }
                val audioStream = ui.cdnStreams.lastOrNull { it.isAudio }
                val domVideoUrls = ui.mainVideo?.sources?.filter { it.startsWith("http") }.orEmpty()

                videoStreams.distinctBy { it.height.takeIf { h -> h > 0 } ?: it.url }.sortedByDescending { it.height }.forEachIndexed { idx, vs ->
                    if (allOptions.none { it.url == vs.url }) {
                        val h = vs.height.takeIf { it > 0 } ?: 1080
                        allOptions += DownloadOption(
                            id = "cdn_v$idx", kind = FormatKind.VIDEO,
                            title = "HD Video (${h}p)",
                            info = "MP4", ext = "mp4", mimeType = "video/mp4", url = vs.url,
                            audioUrl = audioStream?.url, height = h, thumbnail = resolvedThumb,
                            protocol = StreamProtocol.HTTP,
                        )
                    }
                }
                domVideoUrls.forEachIndexed { idx, vUrl ->
                    if (allOptions.none { it.url == vUrl }) {
                        allOptions += DownloadOption(
                            id = "dom_v$idx", kind = FormatKind.VIDEO,
                            title = "Video Stream ${if (domVideoUrls.size > 1) "${idx + 1}" else "(HD)"}".trim(),
                            info = "MP4", ext = "mp4", mimeType = "video/mp4", url = vUrl,
                            audioUrl = audioStream?.url, height = 1080, thumbnail = resolvedThumb,
                            protocol = StreamProtocol.HTTP,
                        )
                    }
                }
                if (audioStream != null && allOptions.none { it.kind == FormatKind.AUDIO }) {
                    allOptions += DownloadOption(
                        id = "cdn_a", kind = FormatKind.AUDIO,
                        title = "Audio Track (M4A)",
                        info = "Audio", ext = "m4a", mimeType = "audio/mp4", url = audioStream.url,
                        protocol = StreamProtocol.HTTP,
                    )
                }

                // 4. Generic PageMediaParser (TikTok, Dailymotion, Vimeo, HTML5 players)
                if (html != null && !FacebookReader.isFacebook(currentUrl)) {
                    val declared = withContext(Dispatchers.Default) {
                        runCatching { PageMediaParser.parse(html, currentUrl) }.getOrNull()
                    }
                    if (declared != null) {
                        resolvedTitle = declared.title?.takeIf { it.isNotBlank() } ?: resolvedTitle
                        resolvedThumb = declared.thumbnail ?: resolvedThumb
                        declared.candidates.forEachIndexed { idx, c ->
                            if (allOptions.none { it.url == c.url }) {
                                val isHls = c.url.lowercase().contains(".m3u8")
                                allOptions += DownloadOption(
                                    id = "decl_v$idx", kind = FormatKind.VIDEO,
                                    title = "Video (${c.label ?: "${c.height.takeIf { it > 0 } ?: 720}p"})",
                                    info = if (isHls) "HLS" else "MP4", ext = "mp4", mimeType = "video/mp4", url = c.url,
                                    height = c.height.takeIf { it > 0 } ?: 720, thumbnail = resolvedThumb,
                                    protocol = if (isHls) StreamProtocol.HLS else StreamProtocol.HTTP,
                                )
                            }
                        }
                        declared.photos.forEachIndexed { idx, pUrl ->
                            if (allOptions.none { it.url == pUrl }) {
                                allOptions += DownloadOption(
                                    id = "decl_p$idx", kind = FormatKind.IMAGE,
                                    title = "Photo ${idx + 1} (HD)",
                                    info = "JPG", ext = "jpg", mimeType = "image/jpeg", url = pUrl,
                                    thumbnail = pUrl, protocol = StreamProtocol.HTTP,
                                )
                            }
                        }
                    }
                }

                // 5. Query yt-dlp with exported cookies.txt for additional quality ladder options
                if (allOptions.none { it.kind == FormatKind.VIDEO } || Urls.namesOneMedia(singleMediaUrl)) {
                    val details = withTimeoutOrNull(14_000) {
                        runCatching { mediaRepo.details(singleMediaUrl) }.getOrNull()
                    }
                    if (details != null && details.options.isNotEmpty()) {
                        resolvedTitle = details.item.title.ifBlank { resolvedTitle }
                        resolvedThumb = details.item.thumbnail ?: resolvedThumb
                        details.options.forEach { opt ->
                            if (allOptions.none { it.url == opt.url && it.title == opt.title }) {
                                allOptions += opt
                            }
                        }
                    }
                }

                // 6. Universal Photo Download Options (all visible high-res photos on the page)
                val photosToOffer = buildList {
                    addAll(ui.pagePhotos)
                    ui.ogImage?.takeIf { it.startsWith("http") }?.let(::add)
                }.distinct()

                photosToOffer.forEachIndexed { idx, pUrl ->
                    if (allOptions.none { it.url == pUrl }) {
                        allOptions += DownloadOption(
                            id = "page_img$idx",
                            kind = FormatKind.IMAGE,
                            title = if (photosToOffer.size == 1) "Download Photo (HD JPG)" else "Photo ${idx + 1} (HD JPG)",
                            info = "Image",
                            ext = "jpg",
                            mimeType = "image/jpeg",
                            url = pUrl,
                            thumbnail = pUrl,
                            protocol = StreamProtocol.HTTP,
                        )
                    }
                }

                if (allOptions.isNotEmpty()) {
                    val hasMultipleItems = allOptions.count { it.kind == FormatKind.IMAGE } > 1
                    sheet.openDirect(
                        SheetTarget.Direct(
                            title = resolvedTitle,
                            pageUrl = singleMediaUrl,
                            thumbnail = resolvedThumb,
                            options = allOptions,
                            headers = headers,
                            items = hasMultipleItems,
                        )
                    )
                } else {
                    sheet.open(singleMediaUrl)
                }
            } finally {
                resolvingDownload = false
            }
        }
    }

    QtBackHandler(true) {
        if (editing) editing = false else onClose()
    }

    DisposableEffect(startUrl) {
        onDispose {
            EmbeddedBrowserEngine.addressBarEditing = false
            EmbeddedBrowserEngine.detachCanvas()
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Top Browser Bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            QtIconButton(QtIcons.Close, "Close browser", onClose)
            QtIconButton(QtIcons.ArrowBack, "Back", { EmbeddedBrowserEngine.goBack() })
            QtIconButton(QtIcons.Refresh, "Reload", { EmbeddedBrowserEngine.reload() })

            if (editing) {
                TextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.weight(1f).focusRequester(addressFocus),
                    singleLine = true,
                    placeholder = { Text("Search Google or type any URL (instagram.com, facebook.com, x.com...)") },
                    shape = RoundedCornerShape(50),
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = {
                        val t = address.text.trim()
                        editing = false
                        if (t.isNotBlank()) EmbeddedBrowserEngine.navigate(t)
                    }),
                )
            } else {
                val shownUrl = ui.url.ifBlank { startUrl }
                Row(
                    Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .pressable(scaleDown = 0.99f, onClick = {
                            address = TextFieldValue(shownUrl, TextRange(0, shownUrl.length))
                            editing = true
                        })
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (shownUrl.startsWith("https")) QtIcons.Lock else QtIcons.Public,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(
                            ui.title.ifBlank { Urls.host(shownUrl).orEmpty().ifBlank { shownUrl } },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            shownUrl,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            PillButton(
                text = if (resolvingDownload) "Loading…" else "Download",
                onClick = ::triggerDownload,
                icon = QtIcons.Download,
            )

            QtIconButton(
                if (isBookmarked) QtIcons.Bookmark else QtIcons.BookmarkBorder,
                "Bookmark page",
                { scope.launch { browserRepo.toggleBookmark(ui.title.ifBlank { ui.url }, ui.url.ifBlank { startUrl }) } },
            )
        }

        if (ui.loading || resolvingDownload) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        }

        // Embedded Chromium viewport 100% INSIDE N Downloader's Canvas HWND
        Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF101218))) {
            SwingPanel(
                modifier = Modifier.fillMaxSize(),
                factory = {
                    Canvas().apply {
                        background = java.awt.Color(16, 18, 24)
                        EmbeddedBrowserEngine.attachCanvas(this, startUrl)
                    }
                },
                update = {
                    EmbeddedBrowserEngine.syncBounds()
                },
            )
        }

        // Bottom Download Bar for Videos, Stories, Highlights, Reels & Photos
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val vCount = ui.cdnStreams.count { !it.isAudio } + (if (ui.mainVideo != null) 1 else 0)
            val pCount = ui.pagePhotos.size
            val d = ui.mainVideo?.duration?.takeIf { it > 0 && it.isFinite() }
            Column(Modifier.weight(1f)) {
                val statusText = when {
                    Regex("""instagram\.com/stories/""").containsMatchIn(ui.url) ->
                        "Instagram Story / Highlight ready (Video & Photo)"
                    InstagramReader.shortcode(ui.url) != null ->
                        "Instagram Post / Reel ready (Video & Photo)"
                    vCount > 0 && pCount > 0 ->
                        "Video & $pCount Photo(s) detected on this page"
                    vCount > 0 ->
                        "Video detected on this page — ready to download"
                    pCount > 0 ->
                        "$pCount Photo(s) & page media ready to download"
                    else ->
                        "Download videos, stories, highlights or photos from this page"
                }
                Text(statusText, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(
                    listOfNotNull(
                        d?.let { Format.duration(it.toLong()) },
                        Urls.host(ui.url.ifBlank { startUrl }),
                        "In-app browser active",
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            PillButton(
                text = if (resolvingDownload) "Loading…" else "Download Video / Photo",
                onClick = ::triggerDownload,
                icon = QtIcons.Download,
            )
        }
    }
}
