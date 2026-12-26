package com.example.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.Profile
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.data.SelfieRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

/**
 * Wraps one isolated browser tab (T1, T2, T3, or T4).
 *
 * Uses AndroidX WebKit MULTI_PROFILE (`ProfileStore` + `WebViewCompat.setProfile`)
 * when supported so every tab has its own completely separate Chromium cookies,
 * localStorage, IndexedDB, cache, and ServiceWorkers!
 */
class IsolatedWebViewController(
    private val context: Context,
    val tabIndex: Int,
    val tabLabel: String,
    private val selfieRepository: SelfieRepository,
    private val blockMediaProvider: () -> Boolean,
    private val desktopUaProvider: () -> Boolean,
    private val onUrlChanged: (String) -> Unit,
    private val onProgressChanged: (Int, Boolean) -> Unit,
    private val onFileChooserRequested: (ValueCallback<Array<Uri>>) -> Unit,
    private val onErrorReceived: (String) -> Unit = {},
    private val onInfoReceived: (String) -> Unit = {},
    private val onContentReadyChanged: (Boolean) -> Unit = {},
) {
    private val profileName = "meta_auto_pro_profile_t${tabIndex + 1}"
    private val domHelpersJs: String by lazy {
        context.assets.open("ext/dom_helpers.js").bufferedReader().use { it.readText() }
    }

    var webView: WebView? = null
        private set

    private var profile: Profile? = null

    val isMultiProfileSupported: Boolean
        get() = runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        }.getOrDefault(false)

    @Volatile
    var currentUrl: String = ""
        private set

    @Volatile
    var committedUrl: String = ""
        private set

    @Volatile
    var isLoading: Boolean = false
        private set

    @Volatile
    private var lastReportedProgress: Int = -1

    @Volatile
    private var lastReportedLoading: Boolean = false

    private var defaultSystemUa: String = ""

    @Volatile
    var hasNavigatedOnce: Boolean = false
        private set

    @Volatile
    private var lastContentReady: Boolean = false

    private fun emitProgress(progress: Int, loading: Boolean, force: Boolean = false) {
        if (!force && loading == lastReportedLoading && kotlin.math.abs(progress - lastReportedProgress) < 10 && progress != 0 && progress != 100) {
            return
        }
        lastReportedProgress = progress
        lastReportedLoading = loading
        onProgressChanged(progress, loading)
    }

    private fun setContentReady(ready: Boolean) {
        if (lastContentReady != ready) {
            lastContentReady = ready
            onContentReadyChanged(ready)
        }
    }

    private fun probeVisibleContent(view: WebView?) {
        if (view == null || lastContentReady) return
        val u = view.url.orEmpty()
        if (u.isBlank() || u == "about:blank") return
        setContentReady(true)
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreateWebView(): WebView {
        webView?.let { return it }

        val wv = WebView(context).apply {
            // Attach isolated profile FIRST before accessing CookieManager, settings, or loading URLs.
            if (isMultiProfileSupported) {
                runCatching {
                    WebViewCompat.setProfile(this, profileName)
                    profile = WebViewCompat.getProfile(this)
                }
            }

            // Let Chromium's own GPU compositor render directly instead of allocating 4 extra full-res FBO layers.
            setLayerType(android.view.View.LAYER_TYPE_NONE, null)
            setBackgroundColor(Color.parseColor("#0F131C"))
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = WebView.OVER_SCROLL_NEVER

            val cookieManager = profile?.cookieManager ?: CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(this, true)

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowContentAccess = true
                allowFileAccess = false
                javaScriptCanOpenWindowsAutomatically = true
                setSupportMultipleWindows(false)
                loadWithOverviewMode = true
                useWideViewPort = true
                builtInZoomControls = true
                displayZoomControls = false
                mediaPlaybackRequiresUserGesture = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                cacheMode = WebSettings.LOAD_DEFAULT
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                    offscreenPreRaster = false
                }
                if (defaultSystemUa.isEmpty()) {
                    defaultSystemUa = userAgentString.orEmpty()
                }
                applyUserAgent(this, desktopUaProvider())
                if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                    runCatching {
                        WebSettingsCompat.setRequestedWithHeaderOriginAllowList(this, emptySet())
                    }
                }
            }

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    val u = url.orEmpty()
                    if (u.startsWith("http")) {
                        hasNavigatedOnce = true
                    }
                    currentUrl = u
                    committedUrl = u
                    isLoading = true
                    onUrlChanged(u)
                    emitProgress(10, true, force = true)
                }

                override fun onPageCommitVisible(view: WebView?, url: String?) {
                    super.onPageCommitVisible(view, url)
                    if (!url.isNullOrBlank() && url != "about:blank") {
                        committedUrl = url
                        setContentReady(true)
                        injectHelpersIfNotChallenge(view)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val u = url.orEmpty()
                    if (u.isBlank() || u == "about:blank") return
                    currentUrl = u
                    committedUrl = u
                    isLoading = false
                    setContentReady(true)
                    onUrlChanged(u)
                    emitProgress(100, false, force = true)
                    flushCookies()
                    injectHelpersIfNotChallenge(view)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: android.webkit.WebResourceError?,
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        val desc = error?.description?.toString().orEmpty().ifBlank { "Network error" }
                        onErrorReceived("Load failed (${error?.errorCode}): $desc")
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?,
                ) {
                    super.onReceivedHttpError(view, request, errorResponse)
                    if (request?.isForMainFrame == true) {
                        val code = errorResponse?.statusCode ?: 0
                        val host = request.url?.host.orEmpty()
                        if (MetaChallengeDetector.isChallengeHttpResponse(code, host, errorResponse?.responseHeaders)) {
                            onInfoReceived("Meta verification check running on ${host.ifBlank { "meta.ai" }}...")
                        } else if (code >= 400) {
                            onErrorReceived("HTTP $code on ${host.ifBlank { "page" }}")
                        }
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    val scheme = uri.scheme?.lowercase() ?: return false
                    if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "data") {
                        return false
                    }
                    // Block non-web deep links so automation stays inside WebView
                    return true
                }

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    if (blockMediaProvider()) {
                        val url = request?.url?.toString()?.lowercase().orEmpty()
                        if (url.endsWith(".mp4") || url.endsWith(".webm") || url.endsWith(".mp3") ||
                            url.contains(".mp4?") || url.contains(".webm?") || url.contains(".mp3?")
                        ) {
                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: android.webkit.RenderProcessGoneDetail?,
                ): Boolean {
                    isLoading = false
                    onProgressChanged(0, false)
                    onErrorReceived("WebView renderer restarted")
                    runCatching {
                        (view?.parent as? android.view.ViewGroup)?.removeView(view)
                        view?.destroy()
                    }
                    if (view === webView) {
                        webView = null
                        profile = null
                    }
                    return true
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    super.onProgressChanged(view, newProgress)
                    val u = view?.url.orEmpty()
                    if (u.isBlank() || u == "about:blank") return
                    val loading = newProgress in 1..99
                    isLoading = loading
                    emitProgress(newProgress, loading)
                    if (newProgress >= 45 && !lastContentReady) {
                        probeVisibleContent(view)
                    }
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?,
                ): Boolean {
                    if (filePathCallback == null) return false
                    onFileChooserRequested(filePathCallback)
                    return true
                }
            }
        }

        webView = wv
        return wv
    }

    private fun applyUserAgent(settings: WebSettings, desktop: Boolean) {
        if (desktop) {
            settings.userAgentString =
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        } else {
            // Keep the genuine unmodified system WebView User-Agent so HTTP User-Agent
            // matches Chromium's internal Sec-CH-UA headers (prevents HTTP 403 WAF blocks).
            if (defaultSystemUa.isNotBlank()) {
                settings.userAgentString = defaultSystemUa
            }
        }
    }

    suspend fun refreshUserAgent(desktop: Boolean) = withContext(Dispatchers.Main) {
        webView?.settings?.let { applyUserAgent(it, desktop) }
    }

    suspend fun loadUrl(url: String, stopCurrentFirst: Boolean = true) = withContext(Dispatchers.Main) {
        val wv = getOrCreateWebView()
        if (url.startsWith("http")) {
            hasNavigatedOnce = true
        }
        setContentReady(false)
        currentUrl = url
        isLoading = true
        onUrlChanged(url)
        emitProgress(5, true, force = true)
        if (stopCurrentFirst) {
            runCatching { wv.stopLoading() }
        }
        wv.loadUrl(url)
    }

    suspend fun reload() = withContext(Dispatchers.Main) {
        webView?.reload()
    }

    suspend fun goBack() = withContext(Dispatchers.Main) {
        webView?.let { if (it.canGoBack()) it.goBack() }
    }

    suspend fun getUrl(): String = withContext(Dispatchers.Main) {
        webView?.url?.also { committedUrl = it } ?: committedUrl
    }

    fun isLoadingUrlMatching(hostFragment: String): Boolean {
        val needle = hostFragment.lowercase()
        return isLoading && currentUrl.lowercase().contains(needle)
    }

    fun flushCookies() {
        runCatching { (profile?.cookieManager ?: CookieManager.getInstance()).flush() }
    }

    private fun injectHelpersIfNotChallenge(view: WebView?) {
        if (view == null) return
        runCatching {
            view.evaluateJavascript(MetaChallengeDetector.QUICK_INJECT_GUARD_JS) { raw ->
                val state = raw?.trim()?.trim('"')
                if (state == "inject") {
                    runCatching { view.evaluateJavascript(domHelpersJs, null) }
                }
            }
        }
    }

    suspend fun ensureHelpersInjected(): Boolean {
        val state = evalRaw(
            MetaChallengeDetector.QUICK_INJECT_GUARD_JS,
            timeoutMs = 1200L,
        )?.trim()?.trim('"')
        return when (state) {
            "ready" -> true
            "challenge" -> false
            "inject" -> {
                evalRaw(domHelpersJs, timeoutMs = 2500L)
                true
            }
            else -> false
        }
    }

    suspend fun evalRawJsonObject(expression: String, timeoutMs: Long = 2000L): JSONObject? {
        val raw = evalRaw(expression, timeoutMs) ?: return null
        if (raw == "null" || raw == "undefined") return null
        return runCatching {
            JSONTokener(raw).nextValue() as? JSONObject
        }.getOrNull()
    }

    suspend fun evalRaw(script: String, timeoutMs: Long = 3500L): String? =
        withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.Main) {
                val wv = webView ?: return@withContext null
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        wv.evaluateJavascript(script) { value ->
                            if (cont.isActive) cont.resume(value)
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }

    suspend fun evalJson(expression: String, timeoutMs: Long = 3500L): Any? {
        if (!ensureHelpersInjected()) return null
        val raw = evalRaw(expression, timeoutMs) ?: return null
        if (raw == "null" || raw == "undefined") return null
        return runCatching {
            JSONTokener(raw).nextValue()
        }.getOrNull()
    }

    suspend fun evalJsonObject(expression: String, timeoutMs: Long = 3500L): JSONObject? {
        return evalJson(expression, timeoutMs) as? JSONObject
    }

    suspend fun evalString(expression: String, timeoutMs: Long = 3500L): String? {
        val parsed = evalJson(expression, timeoutMs) ?: return null
        return parsed.toString().takeIf { it != "null" && it.isNotBlank() }
    }

    suspend fun evalBoolean(expression: String, timeoutMs: Long = 3500L): Boolean {
        val raw = evalRaw(expression, timeoutMs)?.trim() ?: return false
        return raw == "true"
    }

    suspend fun wipeSession(
        clearHttpCache: Boolean = false,
        loadBlank: Boolean = true,
    ): Unit = withContext(Dispatchers.Main) {
        if (hasNavigatedOnce) {
            runCatching { evalRaw("window.__MetaAutoDom && window.__MetaAutoDom.clearPageStorage()", 900L) }
        }

        val cm = profile?.cookieManager ?: CookieManager.getInstance()
        withTimeoutOrNull(1200L) {
            suspendCancellableCoroutine { cont ->
                runCatching {
                    cm.removeAllCookies {
                        cm.flush()
                        if (cont.isActive) cont.resume(Unit)
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(Unit)
                }
            }
        }

        val storage = profile?.webStorage ?: WebStorage.getInstance()
        runCatching { storage.deleteAllData() }

        setContentReady(false)
        webView?.apply {
            clearFocus()
            stopLoading()
            if (clearHttpCache) clearCache(true)
            clearFormData()
            clearHistory()
            if (loadBlank) {
                loadDataWithBaseURL(
                    "about:blank",
                    "<!doctype html><html><head><meta name='color-scheme' content='dark'></head><body style='background:#090B10;margin:0'></body></html>",
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        }
        if (loadBlank) {
            currentUrl = "about:blank"
            onUrlChanged("about:blank")
            onProgressChanged(0, false)
        }
        hasNavigatedOnce = false
    }

    fun destroy() {
        webView?.apply {
            clearFocus()
            stopLoading()
            (parent as? android.view.ViewGroup)?.removeView(this)
            destroy()
        }
        webView = null
        profile = null
    }
}
