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

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    var mailboxEmail: String = ""
        private set

    @Volatile
    private var mailboxName: String = ""

    @Volatile
    var lastDiagnostic: String = ""
        private set

    fun resetSession() {
        mailboxEmail = ""
        mailboxName = ""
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
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
            .header("Origin", "https://maildrop.cc")
            .header("Referer", "https://maildrop.cc/")
            .header("Cache-Control", "no-store")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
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
        val letters = "abcdefghijklmnopqrstuvwxyz"
        val prefix = buildString {
            append("otp")
            repeat(3) { append(letters[rng.nextInt(letters.length)]) }
        }
        val tabTag = tabLabel.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")
        var email = ""
        for (attempt in 0 until 10) {
            val digits = 100000 + rng.nextInt(900000)
            val mb = if (attempt == 0) "$prefix$tabTag$digits" else "$prefix$digits${rng.nextInt(99)}"
            val candidate = "$mb@$MAILDROP_DOMAIN"
            if (PhoneAndIdentityGenerator.registerTempMail(candidate)) {
                mailboxName = mb
                mailboxEmail = candidate
                email = candidate
                break
            }
        }
        if (email.isBlank()) {
            val fallbackMb = "otp${System.currentTimeMillis() % 10_000_000L}${rng.nextInt(99)}"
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
        var lastPollCount = 0

        while (System.currentTimeMillis() < deadline) {
            if (shouldAbort()) return@withContext null
            lastPollCount++
            try {
                val items = fetchInbox(mb)
                if (lastDiagnostic.isNotBlank() && lastDiagnostic != lastLoggedDiag) {
                    lastLoggedDiag = lastDiagnostic
                    onStatus?.invoke("Maildrop API: $lastDiagnostic")
                } else if (lastPollCount == 12 && items.isEmpty() && lastDiagnostic.isBlank()) {
                    onStatus?.invoke("Maildrop inbox still empty — email may be delayed or filtered by sender.")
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

                    val msg = readFullMessage(mb, item.id)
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
        private const val POLL_INTERVAL_MS = 1000L
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        private const val INBOX_QUERY =
            "query(\$mb:String!){inbox(mailbox:\$mb){id headerfrom subject date}}"
        private const val MESSAGE_QUERY =
            "query(\$mb:String!,\$id:String!){message(mailbox:\$mb,id:\$id){id headerfrom subject date data html}}"
        private const val DELETE_MUTATION =
            "mutation(\$mb:String!,\$id:String!){delete(mailbox:\$mb,id:\$id)}"

        private val PRIMARY_OTP_REGEX = Regex(
            "(?i)(?:otp|one[\\s-]?time|verification|verify|passcode|pin|security\\s+code|login\\s+code|confirmation\\s+code|code|token)[^0-9A-Za-z]{0,24}(?:is\\s*[:\\-]?\\s*)?(\\d{3}[\\s-]\\d{3}|\\d{4,8})"
        )
        private val REVERSE_OTP_REGEX = Regex(
            "(?i)\\b(\\d{3}[\\s-]\\d{3}|\\d{4,8})\\s+(?:is\\s+your\\s+|as\\s+your\\s+)?(?:otp|verification|verify|security|login|confirmation|code|pin)"
        )
        private val FALLBACK_6_TO_8_REGEX = Regex("\\b(\\d{6,8})\\b")
        private val FALLBACK_OTP_REGEX = Regex("\\b(\\d{4,8})\\b")
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
        private val STYLE_SCRIPT_REGEX = Regex("<(style|script)[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE)
        private val HEX_COLOR_REGEX = Regex("#[0-9a-f]{3,8}\\b", RegexOption.IGNORE_CASE)

        fun stripHtml(html: String?): String {
            if (html.isNullOrBlank()) return ""
            return STYLE_SCRIPT_REGEX.replace(html, " ")
                .let { HTML_TAG_REGEX.replace(it, " ") }
                .replace("&nbsp;", " ", ignoreCase = true)
                .replace("&amp;", "&", ignoreCase = true)
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        fun extractOtpCode(subject: String?, data: String?, html: String?): String? {
            val strippedHtml = stripHtml(html)
            val combined = listOf(subject.orEmpty(), data.orEmpty(), strippedHtml)
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .let { HEX_COLOR_REGEX.replace(it, " ") }
            if (combined.isBlank()) return null

            val cleanDigits: (String) -> String = { raw -> raw.filter { it.isDigit() } }

            PRIMARY_OTP_REGEX.find(combined)?.groupValues?.getOrNull(1)?.let { m ->
                val digits = cleanDigits(m)
                if (digits.length in 4..8) return digits
            }
            REVERSE_OTP_REGEX.find(combined)?.groupValues?.getOrNull(1)?.let { m ->
                val digits = cleanDigits(m)
                if (digits.length in 4..8) return digits
            }
            // Prefer 6-8 digit numeric codes before 4-digit fallback (avoids picking years like 2026/2027)
            FALLBACK_6_TO_8_REGEX.find(combined)?.groupValues?.getOrNull(1)?.let { m ->
                val digits = cleanDigits(m)
                if (digits.length in 6..8) return digits
            }
            FALLBACK_OTP_REGEX.findAll(combined).map { cleanDigits(it.groupValues[1]) }
                .firstOrNull { it.length in 4..8 && it !in setOf("2024", "2025", "2026", "2027", "2028", "0000") }
                ?.let { return it }
            return null
        }
    }
}
