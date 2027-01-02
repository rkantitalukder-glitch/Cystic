package com.example.engine

import com.example.model.Country2Fa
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
        return when (country.code.uppercase(Locale.US)) {
            "US" -> {
                val area = US_AREA_CODES[rng.nextInt(US_AREA_CODES.size)]
                var exchange = "${randomInt(2, 9)}${randomInt(0, 9)}${randomInt(0, 9)}"
                if (exchange == "555" || exchange.endsWith("11")) {
                    exchange = "${randomInt(2, 9)}${randomInt(2, 8)}${randomInt(2, 9)}"
                }
                val subscriber = randomInt(1000, 9999).toString()
                "$area$exchange$subscriber"
            }

            "CA" -> {
                val area = CA_AREA_CODES[rng.nextInt(CA_AREA_CODES.size)]
                var exchange = "${randomInt(2, 9)}${randomInt(0, 9)}${randomInt(0, 9)}"
                if (exchange == "555" || exchange.endsWith("11")) {
                    exchange = "${randomInt(2, 9)}${randomInt(2, 8)}${randomInt(2, 9)}"
                }
                val subscriber = randomInt(1000, 9999).toString()
                "$area$exchange$subscriber"
            }

            "JP" -> {
                val prefix = JP_PREFIXES[rng.nextInt(JP_PREFIXES.size)]
                "$prefix${randomInt(10000000, 99999999)}"
            }

            "BD" -> "019${randomInt(10000000, 99999999)}"

            // Major global mobile plans (national format, digits only)
            "GB" -> "7${randomInt(4, 9)}${randomDigits(8)}"
            "IN" -> "${randomInt(6, 9)}${randomDigits(9)}"
            "PK" -> "3${randomInt(0, 4)}${randomDigits(8)}"
            "ID" -> "8${randomInt(1, 5)}${randomDigits(8)}"
            "PH" -> "9${randomInt(1, 9)}${randomDigits(8)}"
            "NG" -> "${listOf("70", "80", "81", "90", "91")[rng.nextInt(5)]}${randomDigits(8)}"
            "EG" -> "1${listOf("0", "1", "2", "5")[rng.nextInt(4)]}${randomDigits(8)}"
            "TR" -> "5${randomInt(0, 5)}${randomDigits(8)}"
            "DE" -> "1${listOf("5", "6", "7")[rng.nextInt(3)]}${randomDigits(9)}"
            "FR" -> "${listOf("6", "7")[rng.nextInt(2)]}${randomDigits(8)}"
            "IT" -> "3${randomInt(2, 9)}${randomDigits(8)}"
            "ES" -> "${listOf("6", "7")[rng.nextInt(2)]}${randomDigits(8)}"
            "BR" -> "${listOf("11", "21", "31", "41", "51", "71", "81")[rng.nextInt(7)]}9${randomDigits(8)}"
            "MX" -> "${listOf("55", "33", "81", "22", "44")[rng.nextInt(5)]}${randomDigits(8)}"
            "AU" -> "4${randomDigits(8)}"
            "NZ" -> "2${listOf("1", "2", "7")[rng.nextInt(3)]}${randomDigits(7)}"
            "SG" -> "${listOf("8", "9")[rng.nextInt(2)]}${randomDigits(7)}"
            "MY" -> "1${listOf("1", "2", "3", "4", "6", "7", "8", "9")[rng.nextInt(8)]}${randomDigits(7)}"
            "TH" -> "${listOf("6", "8", "9")[rng.nextInt(3)]}${randomDigits(8)}"
            "VN" -> "${listOf("3", "5", "7", "8", "9")[rng.nextInt(5)]}${randomDigits(8)}"
            "KR" -> "10${randomDigits(8)}"
            "CN" -> "1${listOf("3", "5", "7", "8", "9")[rng.nextInt(5)]}${randomDigits(9)}"
            "RU", "KZ" -> "9${randomDigits(9)}"
            "SA" -> "5${randomInt(0, 9)}${randomDigits(7)}"
            "AE" -> "5${listOf("0", "2", "4", "5", "6", "8")[rng.nextInt(6)]}${randomDigits(7)}"
            "QA" -> "${listOf("3", "5", "6", "7")[rng.nextInt(4)]}${randomDigits(7)}"
            "KW" -> "${listOf("5", "6", "9")[rng.nextInt(3)]}${randomDigits(7)}"
            "OM" -> "${listOf("7", "9")[rng.nextInt(2)]}${randomDigits(7)}"
            "BH" -> "3${randomDigits(7)}"
            "ZA" -> "${listOf("6", "7", "8")[rng.nextInt(3)]}${randomDigits(8)}"
            "KE" -> "7${randomDigits(8)}"
            "GH" -> "${listOf("20", "24", "26", "50", "54", "55")[rng.nextInt(6)]}${randomDigits(7)}"
            "AR" -> "911${randomDigits(8)}"
            "CO" -> "3${randomInt(0, 2)}${randomDigits(8)}"
            "CL" -> "9${randomDigits(8)}"
            "PE" -> "9${randomDigits(8)}"
            "PL" -> "${listOf("5", "6", "7", "8")[rng.nextInt(4)]}${randomDigits(8)}"
            "NL" -> "6${randomDigits(8)}"
            "BE" -> "4${randomInt(5, 9)}${randomDigits(7)}"
            "SE" -> "7${listOf("0", "2", "3", "6", "9")[rng.nextInt(5)]}${randomDigits(7)}"
            "NO" -> "${listOf("4", "9")[rng.nextInt(2)]}${randomDigits(7)}"
            "DK" -> "${randomInt(2, 9)}${randomDigits(7)}"
            "FI" -> "${listOf("4", "5")[rng.nextInt(2)]}${randomDigits(8)}"
            "CH" -> "7${listOf("5", "6", "7", "8", "9")[rng.nextInt(5)]}${randomDigits(7)}"
            "AT" -> "6${listOf("50", "60", "64", "76", "77", "80", "99")[rng.nextInt(7)]}${randomDigits(7)}"
            "PT" -> "9${listOf("1", "2", "3", "6")[rng.nextInt(4)]}${randomDigits(7)}"
            "GR" -> "69${randomDigits(8)}"
            "RO" -> "7${randomDigits(8)}"
            "CZ" -> "${listOf("6", "7")[rng.nextInt(2)]}${randomDigits(8)}"
            "HU" -> "${listOf("20", "30", "70")[rng.nextInt(3)]}${randomDigits(7)}"
            "UA" -> "${listOf("50", "63", "66", "67", "68", "93", "95", "97", "99")[rng.nextInt(9)]}${randomDigits(7)}"
            "NP" -> "98${randomDigits(8)}"
            "LK" -> "7${randomInt(0, 8)}${randomDigits(7)}"
            "MM" -> "9${randomDigits(8)}"
            "KH" -> "${listOf("1", "7", "8", "9")[rng.nextInt(4)]}${randomDigits(8)}"
            "TW" -> "9${randomDigits(8)}"
            "HK" -> "${listOf("5", "6", "9")[rng.nextInt(3)]}${randomDigits(7)}"
            "MO" -> "6${randomDigits(7)}"
            "IL" -> "5${randomInt(0, 8)}${randomDigits(7)}"
            "JO" -> "7${listOf("7", "8", "9")[rng.nextInt(3)]}${randomDigits(7)}"
            "IQ" -> "7${listOf("5", "7", "8", "9")[rng.nextInt(4)]}${randomDigits(8)}"
            "IR" -> "9${randomDigits(9)}"
            "MA" -> "${listOf("6", "7")[rng.nextInt(2)]}${randomDigits(8)}"
            "DZ" -> "${listOf("5", "6", "7")[rng.nextInt(3)]}${randomDigits(8)}"
            "TN" -> "${listOf("2", "5", "9")[rng.nextInt(3)]}${randomDigits(7)}"
            "IE" -> "8${listOf("3", "5", "6", "7", "9")[rng.nextInt(5)]}${randomDigits(7)}"
            "UZ" -> "9${randomInt(0, 9)}${randomDigits(7)}"
            "AZ" -> "${listOf("50", "51", "55", "70", "77")[rng.nextInt(5)]}${randomDigits(7)}"
            "GE" -> "5${randomDigits(8)}"
            "BY" -> "${listOf("25", "29", "33", "44")[rng.nextInt(4)]}${randomDigits(7)}"
            "ET" -> "9${randomDigits(8)}"
            "TZ" -> "${listOf("6", "7")[rng.nextInt(2)]}${randomDigits(8)}"
            "UG" -> "7${randomDigits(8)}"
            "SN" -> "7${listOf("0", "6", "7", "8")[rng.nextInt(4)]}${randomDigits(7)}"
            "CM" -> "6${randomDigits(8)}"
            "CI" -> "0${listOf("1", "5", "7")[rng.nextInt(3)]}${randomDigits(8)}"

            // Clean global fallback for all remaining ISO territories (10-digit for +1 NANP, 9-digit otherwise)
            else -> {
                if (country.dialCode == "+1") {
                    "${randomInt(2, 9)}${randomDigits(2)}${randomInt(2, 9)}${randomDigits(6)}"
                } else {
                    val len = if (country.dialCode.length >= 4) 8 else 9
                    "${randomInt(2, 9)}${randomDigits(len - 1)}"
                }
            }
        }
    }

    private fun randomDigits(count: Int): String = buildString(count) {
        repeat(count) { append(rng.nextInt(10)) }
    }
}
