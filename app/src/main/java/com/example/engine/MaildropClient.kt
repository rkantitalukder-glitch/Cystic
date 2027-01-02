package com.example.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Isolated per-tab Maildrop (maildrop.cc) GraphQL client.
 *
 * Base URL: https://api.maildrop.cc/graphql
 * Domain:   maildrop.cc
 * Auth:     None required
 */
class MaildropClient(val tabLabel: String) {
    private val rng = SecureRandom()

    @Volatile
    var mailboxEmail: String = ""
        private set

    @Volatile
    private var mailboxName: String = ""

    @Volatile
    private var altMailboxName: String = ""

    @Volatile
    var lastDiagnostic: String = ""
        private set

    fun resetSession() {
        mailboxEmail = ""
        mailboxName = ""
        altMailboxName = ""
        lastDiagnostic = ""
    }

    data class InboxItem(
        val id: String,
        val headerFrom: String,
        val subject: String,
        val date: String,
    )

    data class MailMessage(
        val id: String,
        val headerFrom: String,
        val subject: String,
        val date: String,
        val data: String,
        val html: String,
    )

    private fun extractMailbox(emailOrMailbox: String): String {
        val trimmed = emailOrMailbox.trim().lowercase(Locale.US)
        val at = trimmed.indexOf('@')
        return if (at > 0) trimmed.substring(0, at) else trimmed
    }

    private fun graphqlPost(query: String, variables: JSONObject): JSONObject? {
        val body = JSONObject().apply {
            put("query", query)
            put("variables", variables)
        }.toString()
        val request = Request.Builder()
            .url(MAILDROP_GRAPHQL_URL)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("Cache-Control", "no-store")
            .build()

        return try {
            sharedClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    lastDiagnostic = "HTTP ${response.code}"
                    return null
                }
                if (raw.isBlank()) {
                    lastDiagnostic = "Empty response"
                    return null
                }
                val parsed = JSONObject(raw)
                val errors = parsed.optJSONArray("errors")
                if (errors != null && errors.length() > 0) {
                    lastDiagnostic = errors.optJSONObject(0)?.optString("message").orEmpty().ifBlank { "GraphQL error" }
                } else {
                    lastDiagnostic = ""
                }
                parsed
            }
        } catch (e: Exception) {
            lastDiagnostic = e.message?.take(60) ?: e.javaClass.simpleName
            null
        }
    }

    suspend fun generateRandomEmail(): String = withContext(Dispatchers.IO) {
        resetSession()
        val firstName = MAILBOX_NAMES[rng.nextInt(MAILBOX_NAMES.size)]
        val letters = "abcdefghijklmnopqrstuvwxyz"
        val timeTail = ((System.currentTimeMillis() / 100L) % 1000L).toString().padStart(3, '0')
        var email = ""
        for (attempt in 0 until 15) {
            val rndDigits = (100 + rng.nextInt(900)).toString()
            val c1 = letters[rng.nextInt(letters.length)]
            val c2 = if (attempt == 0) "" else "${letters[rng.nextInt(letters.length)]}"
            val mb = "$firstName$c1$c2$timeTail$rndDigits"
            val candidate = "$mb@$MAILDROP_DOMAIN"
            if (PhoneAndIdentityGenerator.registerTempMail(candidate)) {
                mailboxName = mb
                mailboxEmail = candidate
                email = candidate
                break
            }
        }
        if (email.isBlank()) {
            val fallbackMb = "user${System.currentTimeMillis() % 1_000_000_000L}${rng.nextInt(99)}"
            val candidate = "$fallbackMb@$MAILDROP_DOMAIN"
            PhoneAndIdentityGenerator.registerTempMail(candidate)
            mailboxName = fallbackMb
            mailboxEmail = candidate
            email = candidate
        }
        email
    }

    private fun fetchInbox(mailbox: String): List<InboxItem> {
        val vars = JSONObject().put("mb", mailbox)
        val root = graphqlPost(INBOX_QUERY, vars) ?: return emptyList()
        val arr = root.optJSONObject("data")?.optJSONArray("inbox") ?: return emptyList()
        val out = mutableListOf<InboxItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            if (id.isBlank()) continue
            out.add(
                InboxItem(
                    id = id,
                    headerFrom = obj.optString("headerfrom", ""),
                    subject = obj.optString("subject", ""),
                    date = obj.optString("date", ""),
                )
            )
        }
        return out
    }

    private fun fetchAltInboxName(mailbox: String): String {
        val vars = JSONObject().put("mb", mailbox)
        val root = graphqlPost(ALT_INBOX_QUERY, vars) ?: return ""
        return root.optJSONObject("data")?.optString("altinbox", "").orEmpty().trim()
    }

    private fun readFullMessage(mailbox: String, id: String): MailMessage? {
        val vars = JSONObject().put("mb", mailbox).put("id", id)
        val root = graphqlPost(MESSAGE_QUERY, vars) ?: return null
        val obj = root.optJSONObject("data")?.optJSONObject("message") ?: return null
        val msgId = obj.optString("id", id).trim()
        if (msgId.isBlank()) return null
        return MailMessage(
            id = msgId,
            headerFrom = obj.optString("headerfrom", ""),
            subject = obj.optString("subject", ""),
            date = obj.optString("date", ""),
            data = obj.optString("data", ""),
            html = obj.optString("html", ""),
        )
    }

    suspend fun deleteMessage(email: String, id: String): Boolean = withContext(Dispatchers.IO) {
        val mb = extractMailbox(email.ifBlank { mailboxName })
        if (mb.isBlank() || id.isBlank()) return@withContext false
        val vars = JSONObject().put("mb", mb).put("id", id)
        val root = graphqlPost(DELETE_MUTATION, vars) ?: return@withContext false
        root.optJSONObject("data")?.optBoolean("delete", false) == true
    }

    suspend fun getInboxMailIds(email: String): List<String> = withContext(Dispatchers.IO) {
        val mb = extractMailbox(email.ifBlank { mailboxName })
        if (mb.isBlank()) return@withContext emptyList()
        fetchInbox(mb).map { it.id }
    }

    suspend fun waitForCode(
        email: String,
        timeoutMs: Long = 120_000L,
        excludeIds: Set<String> = emptySet(),
        excludeCodes: Set<String> = emptySet(),
        shouldAbort: () -> Boolean = { false },
        onStatus: ((String) -> Unit)? = null,
    ): String? = withContext(Dispatchers.IO) {
        val mb = extractMailbox(email.ifBlank { mailboxName })
        if (mb.isBlank()) return@withContext null

        val deadline = System.currentTimeMillis() + timeoutMs
        val checkedNoCodeIds = mutableSetOf<String>()
        var lastLoggedDiag = ""
        var pollCount = 0
        var resolvedAlt = if (mb == mailboxName) altMailboxName else ""
        var checkedAltOnce = false

        while (System.currentTimeMillis() < deadline) {
            if (shouldAbort()) return@withContext null
            pollCount++
            try {
                var targetMb = mb
                var items = fetchInbox(mb)

                if (lastDiagnostic.isNotBlank() && lastDiagnostic != lastLoggedDiag) {
                    lastLoggedDiag = lastDiagnostic
                    onStatus?.invoke("Maildrop API: $lastDiagnostic")
                }

                // Lightweight fallback check against Maildrop's altinbox alias if main inbox stays empty
                if (items.isEmpty() && pollCount >= 6 && pollCount % 6 == 0) {
                    if (!checkedAltOnce && resolvedAlt.isBlank()) {
                        checkedAltOnce = true
                        resolvedAlt = fetchAltInboxName(mb)
                        if (mb == mailboxName && resolvedAlt.isNotBlank()) {
                            altMailboxName = resolvedAlt
                        }
                    }
                    if (resolvedAlt.isNotBlank() && !resolvedAlt.equals(mb, ignoreCase = true)) {
                        val altItems = fetchInbox(resolvedAlt)
                        if (altItems.isNotEmpty()) {
                            targetMb = resolvedAlt
                            items = altItems
                        }
                    }
                }

                if (pollCount == 8 && items.isEmpty() && lastDiagnostic.isBlank()) {
                    onStatus?.invoke("Maildrop inbox ($mb) still empty — waiting for Meta email...")
                }

                // Check newest messages first
                val fresh = items.asReversed().filter { it.id !in excludeIds && it.id !in checkedNoCodeIds }
                for (item in fresh) {
                    if (shouldAbort()) return@withContext null

                    // Fast path: extract directly from subject line (saves an extra GraphQL call)
                    val subjectCode = extractOtpCode(item.subject, "", "")
                    if (!subjectCode.isNullOrBlank() && subjectCode !in excludeCodes && subjectCode.length in 5..8) {
                        return@withContext subjectCode
                    }

                    val msg = readFullMessage(targetMb, item.id)
                    val code = if (msg != null) {
                        extractOtpCode(msg.subject, msg.data, msg.html)
                    } else {
                        subjectCode
                    }
                    if (!code.isNullOrBlank() && code !in excludeCodes) {
                        return@withContext code
                    }
                    if (msg != null) {
                        checkedNoCodeIds.add(item.id)
                    }
                }
            } catch (_: Exception) {
            }

            val rem = deadline - System.currentTimeMillis()
            if (rem <= 0L) break
            val waitMs = minOf(POLL_INTERVAL_MS + rng.nextInt(400).toLong(), rem)
            var slept = 0L
            while (slept < waitMs) {
                if (shouldAbort()) return@withContext null
                val step = minOf(100L, waitMs - slept)
                delay(step)
                slept += step
            }
        }
        null
    }

    companion object {
        const val MAILDROP_GRAPHQL_URL = "https://api.maildrop.cc/graphql"
        const val MAILDROP_DOMAIN = "maildrop.cc"
        private const val POLL_INTERVAL_MS = 1200L
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(12, TimeUnit.SECONDS)
                .followRedirects(true)
                .retryOnConnectionFailure(true)
                .build()
        }

        private val MAILBOX_NAMES = listOf(
            "alex", "ryan", "liam", "noah", "emma", "maya", "aria", "owen",
            "caleb", "lucas", "nora", "clara", "ethan", "mason", "logan", "elena",
            "daniel", "nathan", "grace", "hannah", "devon", "kieran", "chloe", "henry",
            "jack", "oliver", "julian", "leo", "elijah", "sam", "mia", "zoe",
        )

        private const val INBOX_QUERY =
            "query(\$mb:String!){inbox(mailbox:\$mb){id headerfrom subject date}}"
        private const val ALT_INBOX_QUERY =
            "query(\$mb:String!){altinbox(mailbox:\$mb)}"
        private const val MESSAGE_QUERY =
            "query(\$mb:String!,\$id:String!){message(mailbox:\$mb,id:\$id){id headerfrom subject date data html}}"
        private const val DELETE_MUTATION =
            "mutation(\$mb:String!,\$id:String!){delete(mailbox:\$mb,id:\$id)}"

        private val FB_CODE_REGEX = Regex("(?i)\\bFB[-\\s]?(\\d{5,8})\\b")
        private val PRIMARY_OTP_REGEX = Regex(
            "(?i)(?:otp|one[\\s-]?time|verification|verify|passcode|pin|security\\s+code|login\\s+code|confirmation\\s+code|code|token)[^0-9A-Za-z]{0,24}(?:is\\s*[:\\-]?\\s*)?(\\d{3}[\\s-]\\d{3}|\\d{4,8})"
        )
        private val REVERSE_OTP_REGEX = Regex(
            "(?i)\\b(\\d{3}[\\s-]\\d{3}|\\d{4,8})\\s+(?:is\\s+your\\s+|as\\s+your\\s+)(?:[a-z]+\\s+){0,3}(?:otp|verification|verify|security|login|confirmation|code|pin)"
        )
        private val FALLBACK_6_TO_8_REGEX = Regex("\\b(\\d{6,8})\\b")
        private val FALLBACK_OTP_REGEX = Regex("\\b(\\d{4,8})\\b")
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
        private val STYLE_SCRIPT_REGEX = Regex("<(style|script)[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE)
        private val URL_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
        private val HEX_COLOR_REGEX = Regex("#[0-9a-f]{3,8}\\b", RegexOption.IGNORE_CASE)
        private val IGNORED_FALLBACK_CODES = setOf("2024", "2025", "2026", "2027", "2028", "0000")

        fun stripHtml(html: String?): String {
            if (html.isNullOrBlank()) return ""
            return STYLE_SCRIPT_REGEX.replace(html, " ")
                .let { HTML_TAG_REGEX.replace(it, " ") }
                .replace("&nbsp;", " ", ignoreCase = true)
                .replace("&amp;", "&", ignoreCase = true)
                .replace("&lt;", "<", ignoreCase = true)
                .replace("&gt;", ">", ignoreCase = true)
                .replace("&#064;", "@")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        private fun cleanRawEmailData(rawData: String?): String {
            if (rawData.isNullOrBlank()) return ""
            val trimmed = rawData.trimStart()
            // Maildrop returns full RFC-822 SMTP source in `data`; drop SMTP/MIME headers if present
            val bodyOnly = if (
                trimmed.startsWith("Received:", ignoreCase = true) ||
                trimmed.startsWith("DKIM-Signature:", ignoreCase = true) ||
                trimmed.startsWith("Return-Path:", ignoreCase = true)
            ) {
                val crlfIdx = rawData.indexOf("\r\n\r\n")
                val lfIdx = rawData.indexOf("\n\n")
                val splitAt = when {
                    crlfIdx >= 0 -> crlfIdx + 4
                    lfIdx >= 0 -> lfIdx + 2
                    else -> 0
                }
                rawData.substring(splitAt)
            } else {
                rawData
            }
            val decodedQp = bodyOnly
                .replace("=\r\n", "")
                .replace("=\n", "")
                .replace("=3D", "=", ignoreCase = true)
            return stripHtml(decodedQp)
                .let { URL_REGEX.replace(it, " ") }
                .let { HEX_COLOR_REGEX.replace(it, " ") }
        }

        private fun matchFromText(text: String): String? {
            if (text.isBlank()) return null
            val cleanDigits: (String) -> String = { raw -> raw.filter { it.isDigit() } }

            FB_CODE_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { m ->
                val digits = cleanDigits(m)
                if (digits.length in 5..8) return digits
            }
            PRIMARY_OTP_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { m ->
                val digits = cleanDigits(m)
                if (digits.length in 4..8) return digits
            }
            REVERSE_OTP_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { m ->
                val digits = cleanDigits(m)
                if (digits.length in 4..8) return digits
            }
            return null
        }

        private fun fallbackFromText(text: String): String? {
            if (text.isBlank()) return null
            val cleanDigits: (String) -> String = { raw -> raw.filter { it.isDigit() } }
            FALLBACK_6_TO_8_REGEX.find(text)?.groupValues?.getOrNull(1)?.let { m ->
                val digits = cleanDigits(m)
                if (digits.length in 6..8) return digits
            }
            return FALLBACK_OTP_REGEX.findAll(text)
                .map { cleanDigits(it.groupValues[1]) }
                .firstOrNull { it.length in 4..8 && it !in IGNORED_FALLBACK_CODES }
        }

        fun extractOtpCode(subject: String?, data: String?, html: String?): String? {
            val cleanSubject = subject.orEmpty()
                .let { URL_REGEX.replace(it, " ") }
                .let { HEX_COLOR_REGEX.replace(it, " ") }
                .trim()
            val cleanHtml = stripHtml(html)
                .let { URL_REGEX.replace(it, " ") }
                .let { HEX_COLOR_REGEX.replace(it, " ") }
            val cleanData = cleanRawEmailData(data)

            // Primary/reverse/FB match priority: subject -> cleaned HTML -> header-stripped data
            matchFromText(cleanSubject)?.let { return it }
            matchFromText(cleanHtml)?.let { return it }
            matchFromText(cleanData)?.let { return it }

            // Fallback numeric match priority: cleaned HTML -> subject -> header-stripped data
            fallbackFromText(cleanHtml)?.let { return it }
            fallbackFromText(cleanSubject)?.let { return it }
            fallbackFromText(cleanData)?.let { return it }
            return null
        }
    }
}
