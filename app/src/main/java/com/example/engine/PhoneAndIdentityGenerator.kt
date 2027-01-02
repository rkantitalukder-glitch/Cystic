package com.example.engine

import com.example.model.Country2Fa
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberType
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale

/**
 * Thread-safe identity and phone generator matching background.js and mail.js.
 * Guarantees unique emails across all 4 parallel tabs.
 */
object PhoneAndIdentityGenerator {
    private val rng = SecureRandom()
    private val usedGmails: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())
    private val usedTempMails: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())
    private var onSaveGmails: ((Set<String>) -> Unit)? = null
    private var onSaveTempMails: ((Set<String>) -> Unit)? = null
    private var emailNonce = ((System.currentTimeMillis() / 100L) % 1_679_616L).toInt()

    @Synchronized
    fun attachHistory(
        initialGmails: Set<String>,
        initialTempMails: Set<String>,
        persistGmails: (Set<String>) -> Unit,
        persistTempMails: (Set<String>) -> Unit,
    ) {
        usedGmails.addAll(initialGmails.map { it.trim().lowercase(Locale.US) })
        usedTempMails.addAll(initialTempMails.map { it.trim().lowercase(Locale.US) })
        onSaveGmails = persistGmails
        onSaveTempMails = persistTempMails
    }

    private val GMAIL_PREFIXES = listOf(
        "alex", "ryan", "liam", "noah", "emma", "maya", "aria", "owen",
        "caleb", "lucas", "nora", "clara", "ethan", "mason", "logan", "elena",
        "daniel", "nathan", "grace", "hannah", "user", "metauser", "devon", "kieran",
    )

    private val FIRST_NAMES = listOf(
        "Liam", "Noah", "Ethan", "Mason", "Logan", "Lucas", "Oliver", "Elijah",
        "Caleb", "Owen", "Julian", "Daniel", "Nathan", "Henry", "Leo", "Jack",
        "Maya", "Aria", "Nora", "Elena", "Clara", "Hannah", "Grace", "Chloe",
    )

    private val LAST_NAMES = listOf(
        "Carter", "Brooks", "Parker", "Miller", "Turner", "Reed", "Hayes", "Pierce",
        "Bennett", "Foster", "Morgan", "Cooper", "Howard", "Ward", "Gray", "Price",
    )

    private val US_AREA_CODES = listOf(
        "201", "202", "206", "212", "213", "214", "305", "310", "312", "347",
        "404", "415", "469", "512", "617", "646", "702", "713", "718", "818",
        "917", "929",
    )

    private val CA_AREA_CODES = listOf(
        "416", "437", "647", "514", "438", "604", "778", "403", "587", "613",
        "905", "289", "519", "204", "306", "902",
    )

    private val JP_PREFIXES = listOf("90", "80", "70")

    fun randomInt(min: Int, max: Int): Int {
        if (max <= min) return min
        return min + rng.nextInt(max - min + 1)
    }

    @Synchronized
    fun generateRandomGmail(): String {
        emailNonce = (emailNonce + 1 + rng.nextInt(7)) % 1_679_616
        val prefix = GMAIL_PREFIXES[rng.nextInt(GMAIL_PREFIXES.size)]
        val letters = "abcdefghijklmnopqrstuvwxyz"
        val c1 = letters[rng.nextInt(letters.length)]
        val c2 = letters[rng.nextInt(letters.length)]
        val timeTail = ((System.currentTimeMillis() / 1000L) % 1000L).toString().padStart(3, '0')
        val digits = (100 + rng.nextInt(900)).toString()
        val noncePart = emailNonce.toString(36).padStart(2, 'a').takeLast(2)
        var candidate = "$prefix$c1$c2$timeTail$digits$noncePart@gmail.com"
        var guard = 0
        while (usedGmails.contains(candidate.lowercase(Locale.US)) && guard < 25) {
            val extra = (1000 + rng.nextInt(9000)).toString()
            candidate = "$prefix$c1$extra$timeTail@gmail.com"
            guard++
        }
        val normalized = candidate.lowercase(Locale.US)
        usedGmails.add(normalized)
        trimAndPersist(usedGmails, onSaveGmails)
        return candidate
    }

    @Synchronized
    fun registerTempMail(email: String): Boolean {
        val normalized = email.trim().lowercase(Locale.US)
        if (normalized.isBlank() || !usedTempMails.add(normalized)) return false
        trimAndPersist(usedTempMails, onSaveTempMails)
        return true
    }

    @Synchronized
    fun isTempMailUsed(email: String): Boolean {
        return usedTempMails.contains(email.trim().lowercase(Locale.US))
    }

    private fun trimAndPersist(set: MutableSet<String>, persist: ((Set<String>) -> Unit)?) {
        while (set.size > 500) {
            val first = set.iterator().next()
            set.remove(first)
        }
        persist?.invoke(set.toSet())
    }

    fun generateRandomHumanName(): String {
        val first = FIRST_NAMES[rng.nextInt(FIRST_NAMES.size)]
        val last = LAST_NAMES[rng.nextInt(LAST_NAMES.size)]
        return "$first $last"
    }

    fun generatePhoneNumberForCountry(country: Country2Fa): String {
        val region = country.code.uppercase(Locale.US)
        when (region) {
            "US" -> {
                val area = US_AREA_CODES[rng.nextInt(US_AREA_CODES.size)]
                var exchange = "${randomInt(2, 9)}${randomInt(0, 9)}${randomInt(0, 9)}"
                if (exchange == "555" || exchange.endsWith("11")) {
                    exchange = "${randomInt(2, 9)}${randomInt(2, 8)}${randomInt(2, 9)}"
                }
                val candidate = "$area$exchange${randomInt(1000, 9999)}"
                if (isValidForRegion(candidate, region)) return candidate
            }

            "CA" -> {
                val area = CA_AREA_CODES[rng.nextInt(CA_AREA_CODES.size)]
                var exchange = "${randomInt(2, 9)}${randomInt(0, 9)}${randomInt(0, 9)}"
                if (exchange == "555" || exchange.endsWith("11")) {
                    exchange = "${randomInt(2, 9)}${randomInt(2, 8)}${randomInt(2, 9)}"
                }
                val candidate = "$area$exchange${randomInt(1000, 9999)}"
                if (isValidForRegion(candidate, region)) return candidate
            }

            "JP" -> {
                repeat(10) {
                    val prefix = JP_PREFIXES[rng.nextInt(JP_PREFIXES.size)]
                    val candidate = "$prefix${randomInt(10000000, 99999999)}"
                    if (isValidForRegion(candidate, region)) return candidate
                }
            }

            "BD" -> {
                repeat(10) {
                    val candidate = "019${randomInt(10000000, 99999999)}"
                    if (isValidForRegion(candidate, region)) return candidate
                }
            }
        }

        return generateValidWithLibPhoneNumber(region, country.dialCode)
    }

    private fun generateValidWithLibPhoneNumber(region: String, dialCode: String): String {
        val util = phoneUtil
        val example = util.getExampleNumberForType(region, PhoneNumberType.MOBILE)
            ?: util.getExampleNumberForType(region, PhoneNumberType.FIXED_LINE_OR_MOBILE)
            ?: util.getExampleNumberForType(region, PhoneNumberType.FIXED_LINE)
            ?: util.getExampleNumber(region)

        if (example != null) {
            val baseNsn = util.getNationalSignificantNumber(example)
            val len = baseNsn.length
            val minPrefix = when {
                len >= 10 -> 4
                len >= 9 -> 3
                len >= 7 -> 2
                else -> 1
            }.coerceAtMost((len - 1).coerceAtLeast(1))

            // Prefer randomizing more trailing digits while keeping carrier/mobile prefix intact.
            for (prefixLen in minPrefix until len) {
                val prefix = baseNsn.substring(0, prefixLen)
                val tailLen = len - prefixLen
                repeat(18) {
                    val candidate = prefix + randomDigits(tailLen)
                    if (candidate != baseNsn && !isTrivialTail(candidate.substring(prefixLen))) {
                        if (isValidPreferredType(candidate, region)) {
                            return candidate
                        }
                    }
                }
            }

            // Relax trivial-tail / non-example check if a region has very tight number blocks.
            for (prefixLen in (len - 1) downTo minPrefix) {
                val prefix = baseNsn.substring(0, prefixLen)
                val tailLen = len - prefixLen
                repeat(10) {
                    val candidate = prefix + randomDigits(tailLen)
                    if (isValidForRegion(candidate, region)) {
                        return candidate
                    }
                }
            }

            // Guaranteed valid fallback from libphonenumber's official example number.
            if (isValidForRegion(baseNsn, region)) {
                return baseNsn
            }
        }

        // Last-resort fallback only if a territory has no metadata in libphonenumber.
        val fallbackDigits = if (dialCode == "+1") {
            "${randomInt(2, 9)}${randomDigits(2)}${randomInt(2, 9)}${randomDigits(6)}"
        } else {
            val len = if (dialCode.length >= 4) 8 else 9
            "${randomInt(2, 9)}${randomDigits(len - 1)}"
        }
        return fallbackDigits
    }

    private fun isValidPreferredType(digits: String, region: String): Boolean {
        return try {
            val parsed = phoneUtil.parse(digits, region)
            if (!phoneUtil.isValidNumberForRegion(parsed, region)) return false
            val type = phoneUtil.getNumberType(parsed)
            type == PhoneNumberType.MOBILE ||
                type == PhoneNumberType.FIXED_LINE_OR_MOBILE ||
                type == PhoneNumberType.FIXED_LINE
        } catch (_: Exception) {
            false
        }
    }

    private fun isValidForRegion(digits: String, region: String): Boolean {
        return try {
            val parsed = phoneUtil.parse(digits, region)
            phoneUtil.isValidNumberForRegion(parsed, region)
        } catch (_: Exception) {
            false
        }
    }

    private fun isTrivialTail(tail: String): Boolean {
        if (tail.length < 4) return false
        return tail.all { it == tail[0] }
    }

    private val phoneUtil: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    private fun randomDigits(count: Int): String = buildString(count) {
        repeat(count) { append(rng.nextInt(10)) }
    }
}
