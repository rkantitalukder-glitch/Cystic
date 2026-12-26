package com.example.engine

/**
 * Pure Kotlin URL classification helpers ported directly from the user's Chrome extension
 * (`background.js`) so Accounts Center redirects (`Home`, `Login and security`, `Quest`)
 * are detected accurately and re-routed cleanly.
 */
object AccountsCenterRoutes {

    fun isAccountsCenterOrMetaFlowUrl(url: String): Boolean {
        val u = url.lowercase()
        if (u.isBlank() || u == "about:blank") return false
        if (u.contains("muse.ai/access")) return false
        return u.contains("accountscenter.meta.com") ||
            u.contains("auth.meta.com") ||
            u.contains("facebook.com") ||
            u.contains("meta.com")
    }

    fun isTwoFactorUrl(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("accountscenter.meta.com") && u.contains("two_factor")
    }

    fun isMetaQuestUrl(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("meta.com/quest") || u.contains("horizon.meta.com")
    }

    fun isWrongAccountsCenterPageForTarget(url: String, targetUrl: String): Boolean {
        val u = url.lowercase()
        val t = targetUrl.lowercase()
        if (!u.contains("accountscenter.meta.com")) return false
        if (t.contains("two_factor")) return !u.contains("two_factor")
        if (t.contains("contact_points")) return !u.contains("contact_points")
        return false
    }
}
