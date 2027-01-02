package com.example

import com.example.engine.MaildropClient
import com.example.engine.PhoneAndIdentityGenerator
import com.example.model.Country2Fa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MaildropAndCountryTest {

    @Test
    fun maildropExtractOtpHandlesPrimaryReverseFallbackAndHtml() {
        assertEquals(
            "482910",
            MaildropClient.extractOtpCode(
                subject = "Your verification code",
                data = "Use verification code: 482910 to continue",
                html = null,
            )
        )
        assertEquals(
            "731904",
            MaildropClient.extractOtpCode(
                subject = "Meta security",
                data = "731 904 is your login code",
                html = null,
            )
        )
        assertEquals(
            "915320",
            MaildropClient.extractOtpCode(
                subject = "Confirm",
                data = "",
                html = "<style>.a{color:#123456;}</style><div>Your OTP is <b>915-320</b></div>",
            )
        )
        assertEquals(
            "54321",
            MaildropClient.extractOtpCode(
                subject = "Security notice",
                data = "54321",
                html = null,
            )
        )
        assertEquals(
            "839204",
            MaildropClient.extractOtpCode(
                subject = "Copyright 2027",
                data = "Meta 2027 notice 839204",
                html = null,
            )
        )
        assertEquals(
            "649201",
            MaildropClient.extractOtpCode(
                subject = "FB-649201 is your confirmation code",
                data = "Use this code to verify.",
                html = null,
            )
        )
        assertEquals(
            "654321",
            MaildropClient.extractOtpCode(
                subject = "Action needed",
                data = "Visit https://meta.com/track/999888777 — 654321 is your Meta AI code",
                html = null,
            )
        )
        assertEquals(
            "266209",
            MaildropClient.extractOtpCode(
                subject = "Confirm your email address for your new Meta account",
                data = "Received: from 66-220-155-137.mail-mail.facebook.com\r\nDKIM-Signature: t=1798854534; s=s2048-2022-q3;\r\n\r\n<td style=3D\"color:#141823\">Confirmation code 266209</td>",
                html = "<div>Please confirm your email address. Confirmation code 266209</div>",
            )
        )
        assertNull(
            MaildropClient.extractOtpCode(
                subject = "Welcome",
                data = "Thanks for joining!",
                html = "<div style=\"color:#654321\">Hello</div>",
            )
        )
    }

    @Test
    fun countryCatalogSupportsAllRegionsAndUniqueCodes() {
        val all = Country2Fa.entries
        assertTrue("Expected >= 190 countries, got ${all.size}", all.size >= 190)

        val codes = all.map { it.code.uppercase() }
        assertEquals("Country ISO codes must be unique", codes.size, codes.toSet().size)

        for (c in all) {
            assertEquals("ISO code length must be 2 for ${c.displayName}", 2, c.code.length)
            assertTrue("Dial code must start with + for ${c.code}", c.dialCode.startsWith("+"))
            assertTrue("Dial code must contain digits for ${c.code}", c.dialCode.drop(1).all { it.isDigit() })
            assertEquals(c.code, Country2Fa.normalize(c.code.lowercase()).code)
        }

        // Verify key countries resolve properly
        assertEquals("+1", Country2Fa.normalize("US").dialCode)
        assertEquals("+1", Country2Fa.normalize("CA").dialCode)
        assertEquals("+880", Country2Fa.normalize("BD").dialCode)
        assertEquals("+81", Country2Fa.normalize("JP").dialCode)
        assertEquals("+44", Country2Fa.normalize("GB").dialCode)
        assertEquals("+91", Country2Fa.normalize("IN").dialCode)
        assertEquals("+92", Country2Fa.normalize("PK").dialCode)
        assertEquals("+966", Country2Fa.normalize("SA").dialCode)
        assertEquals("+971", Country2Fa.normalize("AE").dialCode)
        assertEquals("+49", Country2Fa.normalize("DE").dialCode)
        assertEquals("+55", Country2Fa.normalize("BR").dialCode)
        assertEquals("+234", Country2Fa.normalize("NG").dialCode)
    }

    @Test
    fun phoneGeneratorProducesValidDigitsForEveryCountry() {
        val phoneUtil = com.google.i18n.phonenumbers.PhoneNumberUtil.getInstance()
        val failures = mutableListOf<String>()

        for (country in Country2Fa.entries) {
            repeat(5) { sample ->
                val phone = PhoneAndIdentityGenerator.generatePhoneNumberForCountry(country)
                if (!phone.all { it.isDigit() }) {
                    failures.add("${country.code} sample #$sample non-digit: $phone")
                    return@repeat
                }
                val parsed = runCatching { phoneUtil.parse(phone, country.code) }.getOrNull()
                if (parsed == null || !phoneUtil.isValidNumberForRegion(parsed, country.code)) {
                    failures.add("${country.code} (${country.dialCode}) sample #$sample invalid: $phone")
                }
            }
        }

        assertTrue(
            "Invalid generated numbers (${failures.size}):\n${failures.take(30).joinToString("\n")}",
            failures.isEmpty(),
        )

        assertEquals(10, PhoneAndIdentityGenerator.generatePhoneNumberForCountry(Country2Fa.US).length)
        assertEquals(10, PhoneAndIdentityGenerator.generatePhoneNumberForCountry(Country2Fa.CA).length)
        assertEquals(11, PhoneAndIdentityGenerator.generatePhoneNumberForCountry(Country2Fa.BD).length)
        assertEquals(10, PhoneAndIdentityGenerator.generatePhoneNumberForCountry(Country2Fa.JP).length)
        assertTrue(PhoneAndIdentityGenerator.generatePhoneNumberForCountry(Country2Fa.normalize("GB")).startsWith("7"))
        assertTrue(PhoneAndIdentityGenerator.generatePhoneNumberForCountry(Country2Fa.normalize("BD")).startsWith("019"))
        // Regression test for reported Zimbabwe (+263) invalid 8-digit fallback (e.g. 97782994)
        val zw = PhoneAndIdentityGenerator.generatePhoneNumberForCountry(Country2Fa.normalize("ZW"))
        assertEquals("Zimbabwe national mobile number must be 9 digits: $zw", 9, zw.length)
        assertTrue("Zimbabwe mobile number must start with 7: $zw", zw.startsWith("7"))
    }

    @Test
    fun emailHistoryPersistsAndPreventsDuplicates() {
        val savedTemp = mutableSetOf<String>()
        val savedGmail = mutableSetOf<String>()
        PhoneAndIdentityGenerator.attachHistory(
            initialGmails = setOf("oldtest123@gmail.com"),
            initialTempMails = setOf("oldmail123@maildrop.cc"),
            persistGmails = { savedGmail.clear(); savedGmail.addAll(it) },
            persistTempMails = { savedTemp.clear(); savedTemp.addAll(it) },
        )
        assertTrue(PhoneAndIdentityGenerator.isTempMailUsed("oldmail123@maildrop.cc"))
        assertEquals(false, PhoneAndIdentityGenerator.registerTempMail("OLDMAIL123@maildrop.cc"))
        assertEquals(true, PhoneAndIdentityGenerator.registerTempMail("newunique987654@maildrop.cc"))
        assertTrue(savedTemp.contains("newunique987654@maildrop.cc"))

        val g1 = PhoneAndIdentityGenerator.generateRandomGmail()
        val g2 = PhoneAndIdentityGenerator.generateRandomGmail()
        assertTrue(g1 != g2)
        assertTrue(savedGmail.contains(g1.lowercase()))
        assertTrue(savedGmail.contains(g2.lowercase()))
    }
}
