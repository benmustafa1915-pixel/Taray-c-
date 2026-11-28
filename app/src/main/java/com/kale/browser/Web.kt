package com.kale.browser

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.ByteArrayInputStream

/** Adres cubuguna yazilan metni adrese veya aramaya cevirir. */
object Url {
    private val hostRe = Regex(
        "^(localhost|(\\d{1,3}\\.){3}\\d{1,3}|[\\w-]+(\\.[\\w-]+)+)(:\\d+)?([/?#].*)?$",
        RegexOption.IGNORE_CASE
    )
    private val ipOrLocal = Regex("^(localhost|(\\d{1,3}\\.){3}\\d{1,3})(:\\d+)?([/?#].*)?$", RegexOption.IGNORE_CASE)

    fun shortcuts(): Map<String, String> {
        val m = HashMap<String, String>()
        for (part in P.s("search_shortcuts").split(';')) {
            val i = part.indexOf('=')
            if (i <= 0) continue
            val k = part.substring(0, i).trim()
            val v = part.substring(i + 1).trim()
            if (k.isNotEmpty() && v.contains("%s")) m[k] = v
        }
        return m
    }

    fun search(q: String): String = P.s("search_engine").replace("%s", Uri.encode(q))

    fun resolve(input: String): String {
        val s = input.trim()
        if (s.isEmpty()) return ""
        val sp = s.indexOf(' ')
        if (sp > 0) {
            val tpl = shortcuts()[s.substring(0, sp)]
            val rest = s.substring(sp + 1).trim()
            if (tpl != null && rest.isNotEmpty()) return tpl.replace("%s", Uri.encode(rest))
        }
        if (s.startsWith("http://", true) || s.startsWith("https://", true) || s.startsWith("about:", true)) return s
        if (s.any { it.isWhitespace() }) return search(s)
        if (hostRe.matches(s)) return if (ipOrLocal.matches(s)) "http://$s" else "https://$s"
        return search(s)
    }

    fun looksLikeUrl(s: String): Boolean {
        val t = s.trim()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return false
        return t.startsWith("http://", true) || t.startsWith("https://", true)
    }
}

/** Sayfa betiginin konustugu kopru. Sadece zararsiz islevler acik. */
class KaleBridge(private val act: MainActivity) {
    @JavascriptInterface
    fun getConfig(): String = PageConfig.json()

    @JavascriptInterface
    fun getBrightness(): Double = act.currentBrightness().toDouble()

    @JavascriptInterface
    fun setBrightness(v: Double) {
        act.runOnUiThread { act.setAppBrightness(v.toFloat()) }
    }

    @JavascriptInterface
    fun getVolume(): Double = act.currentVolume().toDouble()

    @JavascriptInterface
    fun setVolume(v: Double) {
        act.setVolume(v.toFloat())
    }
}

object Web {
    val mainHandler = Handler(Looper.getMainLooper())
    private var scriptCache: String? = null

    private val authWords = listOf(
        "login", "signin", "sign-in", "auth", "sso", "account", "checkout", "pay", "3ds",
        "secure", "verify", "consent", "captcha", "oauth", "identity"
    )
    private val mediaExt = listOf(
        ".m3u8", ".mpd", ".mp4", ".webm", ".mkv", ".mov", ".avi", ".m4v",
        ".mp3", ".m4a", ".aac", ".flac", ".ogg", ".wav"
    )

    fun script(ctx: Context): String {
        scriptCache?.let { return it }
        val s = try {
            ctx.assets.open("kale.js").bufferedReader().use { it.readText() }
        } catch (e: Throwable) {
            Logger.e("Web", "kale.js okunamadi", e)
            ""
        }
        scriptCache = s
        return s
    }

    fun hostOf(u: String?): String = try { Uri.parse(u ?: "").host ?: "" } catch (e: Throwable) { "" }

    private fun baseDomain(h: String): String = h.lowercase().split('.').takeLast(2).joinToString(".")

    fun userAgent(ctx: Context, desktop: Boolean): String {
        val def = WebSettings.getDefaultUserAgent(ctx)
        if (desktop) {
            val ver = Regex("Chrome/([\\d.]+)").find(def)?.groupValues?.get(1) ?: "126.0.0.0"
            return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$ver Safari/537.36"
        }
        if (P.b("google_compat")) return def.replace("; wv", "").replace(" Version/4.0", "")
        return def
    }

    fun isDesktop(tab: Tab, host: String?): Boolean =
        tab.desktop ?: (P.b("desktop_default") || P.hostMatches("sites_desktop", host))

    fun applyPerSite(wv: WebView, tab: Tab, host: String?) {
        val s = wv.settings
        s.javaScriptEnabled = !P.hostMatches("sites_nojs", host)
        val ua = userAgent(wv.context, isDesktop(tab, host))
        if (s.userAgentString != ua) s.userAgentString = ua
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
    }

    fun isDirectMedia(u: Uri): Boolean {
        val p = (u.path ?: "").lowercase()
        return mediaExt.any { p.endsWith(it) }
    }

    fun isAutoRedirect(tab: Tab, target: Uri): Boolean {
        val cur = hostOf(tab.pageUrl)
        val th = target.host ?: return false
        if (cur.isEmpty() || tab.progress < 100) return false
        if (SystemClock.elapsedRealtime() - tab.lastTouch < 2500) return false
        if (baseDomain(cur) == baseDomain(th)) return false
        val s = (th + (target.path ?: "")).lowercase()
        if (authWords.any { s.contains(it) }) return false
        return true
    }

    fun create(act: MainActivity, tab: Tab): WebView {
        val wv = WebView(act)
        wv.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val s = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = true
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.textZoom = P.i("text_zoom")
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.cacheMode = when (P.s("cache_mode")) {
            "prefer_cache" -> WebSettings.LOAD_CACHE_ELSE_NETWORK
            "network" -> WebSettings.LOAD_NO_CACHE
            else -> WebSettings.LOAD_DEFAULT
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, P.b("web_dark"))
        }
        wv.importantForAutofill =
            if (P.b("autofill")) View.IMPORTANT_FOR_AUTOFILL_YES else View.IMPORTANT_FOR_AUTOFILL_NO
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
        applyPerSite(wv, tab, hostOf(tab.url))

        wv.addJavascriptInterface(KaleBridge(act), "KaleBridge")
        var fallback = true
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                WebViewCompat.addDocumentStartJavaScript(wv, script(act), setOf("*"))
                fallback = false
            } catch (e: Throwable) {
                Logger.e("Web", "Belge baslangic betigi eklenemedi", e)
            }
        }
        wv.webViewClient = KaleClient(act, tab, fallback)
        wv.webChromeClient = KaleChrome(act, tab)
        wv.setDownloadListener { url, ua, cd, mime, len -> act.onDownloadRequested(tab, url, ua, cd, mime, len) }
        wv.setOnLongClickListener { handleLongPress(wv) }
        wv.setOnTouchListener { _, _ ->
            tab.lastTouch = SystemClock.elapsedRealtime()
            false
        }
        return wv
    }

    fun loadInto(tab: Tab, url: String) {
        val w = tab.web ?: return
        tab.hasPage = true
        applyPerSite(w, tab, hostOf(url))
        w.loadUrl(url)
    }

    fun navigate(tab: Tab, input: String) {
        val u = Url.resolve(input)
        if (u.isBlank()) return
        tab.url = u
        tab.pageUrl = u
        tab.hasPage = true
        if (tab.web == null) {
            tab.needsLoad = true
            tab.rev++
            TabManager.ensureWeb(tab)
        } else {
            loadInto(tab, u)
        }
    }

    private fun handleLongPress(wv: WebView): Boolean {
        val r = wv.hitTestResult
        val extra = r.extra ?: return false
        when (r.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> UI.hit = HitInfo(1, extra)
            WebView.HitTestResult.IMAGE_TYPE -> UI.hit = HitInfo(2, extra)
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                val h = Handler(Looper.getMainLooper()) { m ->
                    val link = m.data?.getString("url")
                    val src = m.data?.getString("src")
                    UI.hit = when {
                        link != null -> HitInfo(1, link, src)
                        src != null -> HitInfo(2, src)
                        else -> null
                    }
                    true
                }
                wv.requestFocusNodeHref(h.obtainMessage())
            }
            else -> return false
        }
        return true
    }

    fun errorPage(act: MainActivity, view: WebView, url: String, title: String, message: String) {
        try {
            val dark = when (P.s("theme")) {
                "light" -> false
                "dark", "amoled" -> true
                else -> (act.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            }
            var html = act.assets.open("error.html").bufferedReader().use { it.readText() }
            val acc = String.format("#%06X", 0xFFFFFF and accentColor(P.s("accent")).toArgb())
            html = html.replace("__BG__", if (dark) "#121212" else "#FFFFFF")
                .replace("__FG__", if (dark) "#ECECEC" else "#1B1B1B")
                .replace("__SUB__", if (dark) "#A8A8A8" else "#5F5F5F")
                .replace("__ACC__", acc)
                .replace("__URL__", JSONObject.quote(url))
                .replace("__TITLE__", JSONObject.quote(title))
                .replace("__MSG__", JSONObject.quote(message))
            view.loadDataWithBaseURL(url, html, "text/html", "utf-8", url)
        } catch (e: Throwable) {
            Logger.e("Web", "Hata sayfasi gosterilemedi", e)
        }
    }

    fun handlePermission(act: MainActivity, req: PermissionRequest) {
        val res = req.resources.toList()
        val prompt = res.filter {
            it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
        }
        val auto = res.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
        if (prompt.isEmpty()) {
            if (auto.isEmpty()) req.deny() else req.grant(auto.toTypedArray())
            return
        }
        UI.perm?.onDeny?.invoke()
        val labels = prompt.map { if (it == PermissionRequest.RESOURCE_VIDEO_CAPTURE) "Kamera" else "Mikrofon" }
        UI.perm = SitePerm(req.origin.toString(), labels, onAllow = {
            UI.perm = null
            val android = prompt.map {
                if (it == PermissionRequest.RESOURCE_VIDEO_CAPTURE) Manifest.permission.CAMERA else Manifest.permission.RECORD_AUDIO
            }
            act.ensureRuntime(android) { ok ->
                if (ok) req.grant((prompt + auto).toTypedArray()) else req.deny()
            }
        }, onDeny = {
            UI.perm = null
            req.deny()
        })
    }

    fun handleGeo(act: MainActivity, origin: String, cb: GeolocationPermissions.Callback) {
        UI.perm?.onDeny?.invoke()
        UI.perm = SitePerm(origin, listOf("Konum"), onAllow = {
            UI.perm = null
            act.ensureRuntime(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { ok ->
                cb.invoke(origin, ok, false)
            }
        }, onDeny = {
            UI.perm = null
            cb.invoke(origin, false, false)
        })
    }
}

class KaleClient(private val act: MainActivity, private val tab: Tab, private val fallbackInject: Boolean) : WebViewClient() {

    private val mediaExt = listOf(
        ".m3u8", ".mpd", ".mp4", ".webm", ".mkv", ".mov", ".avi", ".m4v",
        ".mp3", ".m4a", ".aac", ".flac", ".ogg", ".wav"
    )

    private fun empty(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun sniff(r: WebResourceRequest) {
        if (r.method != "GET") return
        val host = r.url.host ?: return
        if (host.endsWith("googlevideo.com")) return
        val url = r.url.toString()
        val path = (r.url.path ?: "").lowercase()
        var ext: String? = mediaExt.firstOrNull { path.endsWith(it) }
        if (ext == null) {
            val l = url.lowercase()
            ext = if (l.contains(".m3u8")) ".m3u8" else if (l.contains(".mpd")) ".mpd" else null
        }
        if (ext == null) return
        val kind = ext.removePrefix(".")
        val ref = tab.pageUrl
        Web.mainHandler.post {
            if (tab.captured.size < 40 && tab.captured.none { it.url == url }) {
                tab.captured.add(Captured(url, kind, ref, System.currentTimeMillis()))
            }
        }
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val scheme = request.url.scheme
        if (scheme != "http" && scheme != "https") return null
        sniff(request)
        if (!request.isForMainFrame) {
            val host = request.url.host
            if (host != null && AdBlock.isBlocked(host) && !P.hostMatches("sites_noblock", Web.hostOf(tab.pageUrl))) {
                return empty()
            }
        }
        return null
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val u = request.url
        val scheme = (u.scheme ?: "").lowercase()
        if (scheme == "http" || scheme == "https") {
            if (request.isForMainFrame) {
                if (P.b("kp_open_direct") && request.hasGesture() && Web.isDirectMedia(u)) {
                    val cookie = CookieManager.getInstance().getCookie(u.toString())
                    act.openPlayer(u.toString(), tab.displayTitle, tab.pageUrl, view.settings.userAgentString, cookie)
                    return true
                }
                if (P.b("block_redirects") && !request.hasGesture() && !request.isRedirect && Web.isAutoRedirect(tab, u)) {
                    act.toast("Otomatik yönlendirme engellendi")
                    return true
                }
                Web.applyPerSite(view, tab, u.host)
            }
            return false
        }
        when (scheme) {
            "about", "data", "blob", "javascript" -> return false
            "mailto", "tel", "sms", "geo", "market" -> if (request.hasGesture()) act.openExternal(u)
            "intent" -> if (request.hasGesture()) handleIntent(u.toString())
        }
        return true
    }

    private fun handleIntent(s: String) {
        try {
            val i = Intent.parseUri(s, Intent.URI_INTENT_SCHEME)
            i.addCategory(Intent.CATEGORY_BROWSABLE)
            i.component = null
            i.selector = null
            try {
                act.startActivity(i)
            } catch (e: Throwable) {
                val fb = i.getStringExtra("browser_fallback_url")
                if (fb != null) Web.navigate(tab, fb)
            }
        } catch (e: Throwable) {
            Logger.e("Web", "intent cozulemedi", e)
        }
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        tab.url = url
        tab.pageUrl = url
        tab.hasPage = true
        tab.secure = url.startsWith("https://") || url.startsWith("about:") || url.startsWith("data:")
        tab.captured.clear()
        tab.canBack = view.canGoBack()
        tab.canForward = view.canGoForward()
        if (fallbackInject) view.evaluateJavascript(Web.script(act), null)
    }

    override fun onPageFinished(view: WebView, url: String) {
        tab.canBack = view.canGoBack()
        tab.canForward = view.canGoForward()
        val t = view.title
        if (!t.isNullOrBlank() && !t.startsWith("data:")) tab.title = t
        if (fallbackInject) view.evaluateJavascript(Web.script(act), null)
        if (P.b("history_on") && !Guest.on && !tab.hasLock && url.startsWith("http")) {
            Db.addHistory(url, tab.title)
        }
        CookieManager.getInstance().flush()
        TabManager.schedulePersist()
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        if (url.isNotBlank() && !url.startsWith("data:")) {
            tab.url = url
            tab.pageUrl = url
        }
        tab.canBack = view.canGoBack()
        tab.canForward = view.canGoForward()
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        val desc = error.description?.toString() ?: ""
        if (desc.contains("ERR_ABORTED")) return
        val msg = when (error.errorCode) {
            ERROR_HOST_LOOKUP -> "Site adresi bulunamadı. Adresi kontrol et veya internet bağlantını dene."
            ERROR_CONNECT, ERROR_TIMEOUT -> "Sunucuya bağlanılamadı. Biraz sonra tekrar dene."
            ERROR_FAILED_SSL_HANDSHAKE -> "Güvenli bağlantı kurulamadı."
            else -> desc.ifBlank { "Bilinmeyen hata" }
        }
        Web.errorPage(act, view, request.url.toString(), "Sayfa açılamadı", msg)
    }

    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        handler.cancel()
        Web.errorPage(act, view, error.url ?: tab.pageUrl, "Bağlantı güvenli değil", "Sitenin sertifikası geçersiz, bu yüzden sayfa açılmadı.")
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        Logger.e("Web", "Render sureci coktu (crash=${detail.didCrash()})")
        act.runOnUiThread { TabManager.recreateWeb(tab) }
        return true
    }
}

class KaleChrome(private val act: MainActivity, private val tab: Tab) : WebChromeClient() {
    override fun onProgressChanged(view: WebView, newProgress: Int) {
        tab.progress = newProgress
    }

    override fun onReceivedTitle(view: WebView, title: String?) {
        if (!title.isNullOrBlank() && !title.startsWith("data:")) tab.title = title
    }

    override fun onReceivedIcon(view: WebView, icon: Bitmap?) {
        if (icon != null && !tab.locked) tab.favicon = icon.asImageBitmap()
    }

    override fun getDefaultVideoPoster(): Bitmap? = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        act.showCustomView(view, callback)
    }

    override fun onHideCustomView() {
        act.hideCustomView()
    }

    override fun onShowFileChooser(
        webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams
    ): Boolean = act.chooseFile(filePathCallback, fileChooserParams)

    override fun onPermissionRequest(request: PermissionRequest) {
        Web.handlePermission(act, request)
    }

    override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
        Web.handleGeo(act, origin, callback)
    }

    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
        if (P.b("block_popups") && !isUserGesture) {
            act.toast("Pop-up engellendi")
            return false
        }
        val nt = TabManager.newTab("", select = true)
        nt.hasPage = true
        val w = TabManager.ensureWeb(nt) ?: return false
        val transport = resultMsg.obj as WebView.WebViewTransport
        transport.webView = w
        resultMsg.sendToTarget()
        return true
    }

    override fun onCloseWindow(window: WebView) {
        val t = TabManager.tabs.firstOrNull { it.web === window } ?: return
        act.runOnUiThread { TabManager.close(t) }
    }
}
