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
    private val usedGmails: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val usedTempMails: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private var emailNonce = 0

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
        emailNonce = (emailNonce + 1) % 1_679_616
        val prefix = GMAIL_PREFIXES[rng.nextInt(GMAIL_PREFIXES.size)]
        val letters = "abcdefghijklmnopqrstuvwxyz"
        val c1 = letters[rng.nextInt(letters.length)]
        val c2 = letters[rng.nextInt(letters.length)]
        val digits = (1000 + rng.nextInt(9000)).toString()
        val noncePart = emailNonce.toString(36).takeLast(2)
        var candidate = "$prefix$c1$c2$digits$noncePart@gmail.com"
        var guard = 0
        while (usedGmails.contains(candidate.lowercase(Locale.US)) && guard < 20) {
            val extra = (100 + rng.nextInt(900)).toString()
            candidate = "$prefix$c1$extra$digits@gmail.com"
            guard++
        }
        usedGmails.add(candidate.lowercase(Locale.US))
        return candidate
    }

    fun registerTempMail(email: String): Boolean {
        return usedTempMails.add(email.trim().lowercase(Locale.US))
    }

    fun isTempMailUsed(email: String): Boolean {
        return usedTempMails.contains(email.trim().lowercase(Locale.US))
    }

    fun generateRandomHumanName(): String {
        val first = FIRST_NAMES[rng.nextInt(FIRST_NAMES.size)]
        val last = LAST_NAMES[rng.nextInt(LAST_NAMES.size)]
        return "$first $last"
    }

    fun generatePhoneNumberForCountry(country: Country2Fa): String {
        return when (country) {
            Country2Fa.US -> {
                val area = US_AREA_CODES[rng.nextInt(US_AREA_CODES.size)]
                var exchange = "${randomInt(2, 9)}${randomInt(0, 9)}${randomInt(0, 9)}"
                if (exchange == "555" || exchange.endsWith("11")) {
                    exchange = "${randomInt(2, 9)}${randomInt(2, 8)}${randomInt(2, 9)}"
                }
                val subscriber = randomInt(1000, 9999).toString()
                "$area$exchange$subscriber"
            }

            Country2Fa.CA -> {
                val area = CA_AREA_CODES[rng.nextInt(CA_AREA_CODES.size)]
                var exchange = "${randomInt(2, 9)}${randomInt(0, 9)}${randomInt(0, 9)}"
                if (exchange == "555" || exchange.endsWith("11")) {
                    exchange = "${randomInt(2, 9)}${randomInt(2, 8)}${randomInt(2, 9)}"
                }
                val subscriber = randomInt(1000, 9999).toString()
                "$area$exchange$subscriber"
            }

            Country2Fa.JP -> {
                val prefix = JP_PREFIXES[rng.nextInt(JP_PREFIXES.size)]
                "$prefix${randomInt(10000000, 99999999)}"
            }

            Country2Fa.BD -> {
                "019${randomInt(10000000, 99999999)}"
            }
        }
    }
}
