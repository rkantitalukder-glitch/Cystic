package com.example.engine

/**
 * Pure Kotlin helpers for classifying Meta AI edge verification (`__rd_verify_`)
 * responses and page snapshots without touching cookies or blocking the WebView.
 */
object MetaChallengeDetector {

    /**
     * Inline lightweight JS probe (< 500 bytes) that avoids injecting the full
     * 56KB dom_helpers.js bundle while Meta's verification challenge is executing.
     */
    val QUICK_INJECT_GUARD_JS: String = """
        (function(){
          var t = document.body ? (document.body.innerText || '').trim() : '';
          if (t.length === 0) {
            var h = document.documentElement ? document.documentElement.innerHTML : '';
            if (h.indexOf('__rd_verify_') !== -1 || h.indexOf('executeChallenge') !== -1) {
              return 'challenge';
            }
          }
          if (window.__MetaAutoDom && window.__MetaAutoDom.__version === 1) {
            return 'ready';
          }
          return 'inject';
        })()
    """.trimIndent()

    /**
     * Tiny inline page-readiness probe used while waiting for Meta's challenge
     * redirect/reload and initial SPA hydration.
     */
    val LIGHT_PAGE_HEALTH_JS: String = """
        (function(){
          var b = document.body;
          var t = b ? (b.innerText || '').replace(/\s+/g, ' ').trim() : '';
          var isCh = false;
          if (t.length === 0) {
            var h = document.documentElement ? document.documentElement.innerHTML : '';
            isCh = h.indexOf('__rd_verify_') !== -1 || h.indexOf('executeChallenge') !== -1;
          }
          var tl = t.length <= 2400 ? t.toLowerCase() : '';
          var hasInter = Boolean(document.querySelector('a, button, input, select, textarea, [role="button"]'));
          var netPhrases = [
            "this site can't be reached","this page isn't working","there is no internet connection",
            "err_internet_disconnected","err_name_not_resolved","err_connection_timed_out",
            "err_connection_reset","err_connection_refused","err_network_changed","err_timed_out",
            "dns_probe_finished","took too long to respond","502 bad gateway","503 service unavailable"
          ];
          var netErr = (tl.length > 0 && netPhrases.some(function(p){ return tl.indexOf(p) !== -1; })) ||
            (typeof navigator !== 'undefined' && navigator.onLine === false && t.length === 0 && !hasInter && !isCh);
          return {
            url: location.href || '',
            readyState: String(document.readyState || ''),
            isChallenge: isCh,
            isNetworkError: netErr,
            textLen: t.length,
            hasInteractive: hasInter
          };
        })()
    """.trimIndent()

    fun isChallengeHttpResponse(
        statusCode: Int,
        host: String,
        responseHeaders: Map<String, String>?,
    ): Boolean {
        if (statusCode != 403) return false
        val normalizedHost = host.lowercase()
        val hasMetaRdHeader = responseHeaders?.entries?.any { (k, v) ->
            k.equals("x-fb-rd", ignoreCase = true) && v.isNotBlank()
        } == true
        return hasMetaRdHeader || normalizedHost == "meta.ai" || normalizedHost.endsWith(".meta.ai")
    }

    fun isChallengeHtml(html: String, bodyText: String = ""): Boolean {
        if (html.contains("__rd_verify_")) return true
        return html.contains("executeChallenge") && bodyText.isBlank()
    }

    /**
     * Never wipe cookies when retrying inside `open_meta`, because wiping destroys
     * the `rd_challenge` HttpOnly cookie earned from `/__rd_verify_` and traps the
     * WebView in an infinite white HTTP 403 challenge loop.
     */
    fun shouldWipeSessionOnError(currentStep: String, errorMessage: String): Boolean {
        if (errorMessage.startsWith("ACCESS_DENIED_RESET:") ||
            errorMessage.startsWith("PASSWORD_HIDE_RESET:")
        ) {
            return true
        }
        return currentStep != "open_meta" && currentStep != "starting"
    }
}
