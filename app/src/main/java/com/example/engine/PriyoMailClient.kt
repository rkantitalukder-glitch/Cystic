package com.example.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Isolated per-tab Priyo Mail Livewire client (exact port of mail.js).
 *
 * CRITICAL FOR MULTI-TAB BUG PREVENTION:
 * Each tab (T1, T2, T3, T4) gets its own PriyoMailClient instance with a
 * private in-memory CookieJar so priyo.email sessions NEVER leak or collide
 * across parallel tabs!
 */
class PriyoMailClient(val tabLabel: String) {
    private val rng = SecureRandom()

    // Strict per-tab isolated cookie store
    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()
    private val isolatedCookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val host = url.host.lowercase(Locale.US)
            val list = cookieStore.getOrPut(host) { mutableListOf() }
            synchronized(list) {
                for (cookie in cookies) {
                    list.removeAll { it.name == cookie.name && it.path == cookie.path }
                    if (cookie.expiresAt > System.currentTimeMillis()) {
                        list.add(cookie)
                    }
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            val host = url.host.lowercase(Locale.US)
            val matching = mutableListOf<Cookie>()
            cookieStore.forEach { (storedHost, cookies) ->
                if (host == storedHost || host.endsWith(".$storedHost")) {
                    synchronized(cookies) {
                        cookies.removeAll { it.expiresAt <= now }
                        matching.addAll(cookies)
                    }
                }
            }
            return matching
        }
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(isolatedCookieJar)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var csrf: String = ""

    @Volatile
    private var randomSnapshot: String = ""

    @Volatile
    private var changeSnapshot: String = ""

    @Volatile
    private var inboxSnapshot: String = ""

    @Volatile
    var mailboxEmail: String = ""
        private set

    @Volatile
    private var homepageEmail: String = ""

    fun resetSession() {
        cookieStore.clear()
        csrf = ""
        randomSnapshot = ""
        changeSnapshot = ""
        inboxSnapshot = ""
        mailboxEmail = ""
        homepageEmail = ""
    }

    data class MailMessage(
        val id: String,
        val subject: String,
        val from: String,
        val fromName: String,
        val fromMail: String,
        val text: String,
        val html: String,
    )

    private fun decodeSnapshotAttr(raw: String): String =
        raw.replace("&quot;", "\"").replace("&amp;", "&")

    private fun stripHtml(html: String?): String {
        if (html.isNullOrBlank()) return ""
        return html
            .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<[^>]*>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun decodeBasicEntities(str: String): String {
        var out = str.replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
        out = Regex("&#(\\d+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
        }
        return out
    }

    private fun loadHomepage(): Boolean {
        val request = Request.Builder()
            .url("$PRIYO_BASE_URL/")
            .get()
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Cache-Control", "no-store")
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
            )
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return false
                val html = response.body?.string().orEmpty()

                Regex("""csrf=["']([^"']+)["']""").find(html)?.groupValues?.getOrNull(1)?.let {
                    csrf = it
                }

                randomSnapshot = ""
                changeSnapshot = ""
                inboxSnapshot = ""
                homepageEmail = ""

                val snapRegex = Regex("""wire:snapshot=["']([^"']+)["']""")
                for (match in snapRegex.findAll(html)) {
                    val decoded = decodeSnapshotAttr(match.groupValues[1])
                    val parsed = runCatching { JSONObject(decoded) }.getOrNull() ?: continue
                    val name = parsed.optJSONObject("memo")?.optString("name").orEmpty()
                    when {
                        name.contains("random-account") -> randomSnapshot = decoded
                        name.contains("change-account") -> changeSnapshot = decoded
                        name.contains("inbox-message") -> {
                            inboxSnapshot = decoded
                            val email = parsed.optJSONObject("data")?.optString("email").orEmpty()
                            homepageEmail = email
                            if (email.isNotBlank()) mailboxEmail = email
                        }
                    }
                }
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun livewirePost(payload: JSONObject): JSONObject {
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val request = Request.Builder()
            .url("$PRIYO_BASE_URL/livewire/update")
            .post(payload.toString().toRequestBody(mediaType))
            .header("Content-Type", "application/json")
            .header("x-livewire", "1")
            .header("Cache-Control", "no-store")
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
            )
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            }
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun createRandomEmailOnce(): String {
        if (!loadHomepage()) {
            throw IllegalStateException("Priyo Mail homepage load failed")
        }
        if (randomSnapshot.isBlank()) {
            throw IllegalStateException("Priyo Mail random-account snapshot not found")
        }

        val payload = JSONObject().apply {
            put("_token", csrf)
            put(
                "components",
                JSONArray().put(
                    JSONObject().apply {
                        put("snapshot", randomSnapshot)
                        put("updates", JSONObject())
                        put(
                            "calls",
                            JSONArray().put(
                                JSONObject().apply {
                                    put("method", "random")
                                    put("params", JSONArray())
                                    put("metadata", JSONObject())
                                }
                            )
                        )
                    }
                )
            )
        }

        val data = livewirePost(payload)
        runCatching {
            val snap = data.optJSONArray("components")?.optJSONObject(0)?.optString("snapshot").orEmpty()
            if (snap.isNotBlank()) {
                val parsed = JSONObject(snap)
                val email = parsed.optJSONObject("data")?.optString("email").orEmpty()
                if (email.isNotBlank()) mailboxEmail = email
            }
        }

        loadHomepage()
        return mailboxEmail
    }

    private fun setCustomEmail(fullEmail: String): String {
        val at = fullEmail.indexOf('@')
        if (at <= 0) return ""
        val username = fullEmail.substring(0, at).trim()
        val domain = fullEmail.substring(at + 1).trim()
        val wanted = "$username@$domain"

        if (!loadHomepage() || changeSnapshot.isBlank()) return ""

        val payload = JSONObject().apply {
            put("_token", csrf)
            put(
                "components",
                JSONArray().put(
                    JSONObject().apply {
                        put("snapshot", changeSnapshot)
                        put(
                            "updates",
                            JSONObject().apply {
                                put("username", username)
                                put("domain", domain)
                            }
                        )
                        put(
                            "calls",
                            JSONArray().put(
                                JSONObject().apply {
                                    put("method", "changeEmailAddress")
                                    put("params", JSONArray())
                                    put("metadata", JSONObject())
                                }
                            )
                        )
                    }
                )
            )
        }

        val data = livewirePost(payload)
        val postOk = (data.optJSONArray("components")?.length() ?: 0) > 0
        loadHomepage()

        if (homepageEmail.equals(wanted, ignoreCase = true)) {
            mailboxEmail = wanted
            return mailboxEmail
        }
        if (homepageEmail.isNotBlank() && !homepageEmail.equals(wanted, ignoreCase = true)) {
            return ""
        }
        if (postOk) {
            mailboxEmail = wanted
            return mailboxEmail
        }
        return ""
    }

    private fun ensureMailbox(email: String): Boolean {
        val target = email.trim()
        if (target.isBlank()) return false
        if (mailboxEmail.equals(target, ignoreCase = true) && inboxSnapshot.isNotBlank()) {
            return true
        }
        loadHomepage()
        if (mailboxEmail.equals(target, ignoreCase = true)) return true
        val rebound = setCustomEmail(target)
        return rebound.equals(target, ignoreCase = true)
    }

    private fun fetchMessages(): List<MailMessage> {
        if (inboxSnapshot.isBlank()) loadHomepage()
        if (inboxSnapshot.isBlank()) return emptyList()

        val payload = JSONObject().apply {
            put("_token", csrf)
            put(
                "components",
                JSONArray().put(
                    JSONObject().apply {
                        put("snapshot", inboxSnapshot)
                        put("updates", JSONObject())
                        put(
                            "calls",
                            JSONArray().put(
                                JSONObject().apply {
                                    put("method", "__dispatch")
                                    put(
                                        "params",
                                        JSONArray().put("fetchMessages").put(JSONObject())
                                    )
                                    put("metadata", JSONObject())
                                }
                            )
                        )
                    }
                )
            )
        }

        val data = livewirePost(payload)
        val nextSnap = data.optJSONArray("components")?.optJSONObject(0)?.optString("snapshot").orEmpty()
        if (nextSnap.isNotBlank()) inboxSnapshot = nextSnap

        val out = mutableListOf<MailMessage>()
        runCatching {
            val parsed = JSONObject(inboxSnapshot)
            val raw = parsed.optJSONObject("data")?.optJSONArray("messages") ?: return out
            val items = if (raw.length() > 0 && raw.optJSONArray(0) != null) raw.getJSONArray(0) else raw
            for (i in 0 until items.length()) {
                val obj = when {
                    items.optJSONArray(i) != null -> items.getJSONArray(i).optJSONObject(0)
                    items.optJSONObject(i) != null -> items.optJSONObject(i)
                    else -> null
                } ?: continue
                val id = obj.opt("id")?.toString() ?: continue
                if (id == "null" || id.isBlank()) continue
                val subject = obj.optString("subject", "")
                val senderName = obj.optString("sender_name", "")
                val senderEmail = obj.optString("sender_email", "")
                val body = obj.optString("content", "").ifBlank { obj.optString("body", "") }
                out.add(
                    MailMessage(
                        id = id,
                        subject = subject,
                        from = if (senderName.isNotBlank()) "$senderName <$senderEmail>" else "<$senderEmail>",
                        fromName = senderName,
                        fromMail = senderEmail,
                        text = stripHtml(body),
                        html = body,
                    )
                )
            }
        }
        return out
    }

    suspend fun generateRandomEmail(): String = withContext(Dispatchers.IO) {
        resetSession()
        var lastError: Exception? = null
        for (attempt in 0 until 3) {
            try {
                val email = createRandomEmailOnce()
                if (email.isBlank()) {
                    throw IllegalStateException("Priyo Mail did not return an email address")
                }
                if (PhoneAndIdentityGenerator.registerTempMail(email)) {
                    return@withContext email
                }
                // Collision with another tab — regenerate fresh isolated session!
                resetSession()
            } catch (e: Exception) {
                lastError = e
                delay(900)
            }
        }
        // If collision persisted, allow returning the latest valid email rather than stalling
        val fallback = mailboxEmail.ifBlank { createRandomEmailOnce() }
        PhoneAndIdentityGenerator.registerTempMail(fallback)
        if (fallback.isNotBlank()) return@withContext fallback
        throw (lastError ?: IllegalStateException("Failed to create Priyo Mail inbox"))
    }

    suspend fun getInboxMailIds(email: String): List<String> = withContext(Dispatchers.IO) {
        if (email.isBlank()) return@withContext emptyList()
        if (!ensureMailbox(email)) return@withContext emptyList()
        fetchMessages().map { it.id }
    }

    private fun isMuseSpecificMail(mail: MailMessage): Boolean {
        val combined = listOf(mail.from, mail.fromMail, mail.fromName, mail.subject, mail.text, stripHtml(mail.html))
            .joinToString(" ").lowercase(Locale.US)
        return combined.contains("muse ai") || combined.contains("muse.ai") || Regex("\\bmuse\\b").containsMatchIn(combined)
    }

    private fun isTargetServiceMail(mail: MailMessage): Boolean {
        val combined = listOf(mail.from, mail.fromMail, mail.fromName, mail.subject, mail.text, stripHtml(mail.html))
            .joinToString(" ").lowercase(Locale.US)
        return combined.contains("meta ai") ||
            combined.contains("meta.ai") ||
            combined.contains("muse ai") ||
            combined.contains("muse.ai") ||
            combined.contains("facebook") ||
            combined.contains("facebookmail") ||
            combined.contains("accountscenter") ||
            combined.contains("verification") ||
            combined.contains("code") ||
            Regex("\\bmeta\\b").containsMatchIn(combined) ||
            Regex("\\bmuse\\b").containsMatchIn(combined)
    }

    private fun extractSixDigitCode(mail: MailMessage): String? {
        val candidates = listOf(mail.subject, mail.text, stripHtml(mail.html))
        val contextualRegex = Regex(
            "(?:code(?:\\s+is)?|otp|verification|confirm(?:ation)?|fb[-:\\s]|pin)[:\\s#-]*(\\d{6})\\b",
            RegexOption.IGNORE_CASE
        )
        val plainRegex = Regex("\\b\\d{6}\\b")
        val hexColorRegex = Regex("#[0-9a-f]{6}\\b", RegexOption.IGNORE_CASE)

        for (raw in candidates) {
            if (raw.isBlank()) continue
            val field = decodeBasicEntities(raw)
            contextualRegex.find(field)?.groupValues?.getOrNull(1)?.let { return it }
            val stripped = hexColorRegex.replace(field, " ")
            plainRegex.find(stripped)?.value?.let { return it }
        }
        return null
    }

    suspend fun waitForCode(
        email: String,
        timeoutMs: Long = 120_000L,
        excludeIds: Set<String> = emptySet(),
        excludeCodes: Set<String> = emptySet(),
        preferMuse: Boolean = false,
        shouldAbort: () -> Boolean = { false },
    ): String? = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val deadline = startedAt + timeoutMs
        val museGraceUntil = startedAt + 5500L
        val checkedNoCodeIds = mutableSetOf<String>()
        var mailboxReady = false

        while (System.currentTimeMillis() < deadline) {
            if (shouldAbort()) return@withContext null

            try {
                if (!mailboxReady) mailboxReady = ensureMailbox(email)
                val mailList = if (mailboxReady) fetchMessages() else emptyList()
                val freshItems = mailList.filter { it.id !in excludeIds && it.id !in checkedNoCodeIds }

                if (preferMuse) {
                    for (mail in freshItems) {
                        if (isMuseSpecificMail(mail)) {
                            val code = extractSixDigitCode(mail)
                            if (code != null && code !in excludeCodes) return@withContext code
                        }
                    }
                }

                val allowGeneric = !preferMuse || System.currentTimeMillis() >= museGraceUntil
                if (allowGeneric) {
                    for (mail in freshItems) {
                        if (isTargetServiceMail(mail)) {
                            val code = extractSixDigitCode(mail)
                            if (code != null && code !in excludeCodes) return@withContext code
                        }
                    }
                    for (mail in freshItems) {
                        val fallback = extractSixDigitCode(mail)
                        if (fallback != null && fallback !in excludeCodes) return@withContext fallback
                        if (fallback == null) checkedNoCodeIds.add(mail.id)
                    }
                }
            } catch (_: Exception) {
            }

            val rem = deadline - System.currentTimeMillis()
            if (rem <= 0L) break
            val waitMs = minOf(DEFAULT_POLL_INTERVAL_MS + rng.nextInt(250).toLong(), rem)
            var slept = 0L
            while (slept < waitMs) {
                if (shouldAbort()) return@withContext null
                val step = minOf(90L, waitMs - slept)
                delay(step)
                slept += step
            }
        }
        null
    }

    companion object {
        private const val PRIYO_BASE_URL = "https://priyo.email"
        private const val DEFAULT_POLL_INTERVAL_MS = 750L
    }
}
