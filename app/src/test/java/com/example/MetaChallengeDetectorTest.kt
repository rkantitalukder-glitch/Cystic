package com.example

import com.example.engine.MetaChallengeDetector
import com.example.engine.PhoneAndIdentityGenerator
import com.example.engine.TotpHelper
import com.example.model.Country2Fa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetaChallengeDetectorTest {

    private val realChallengeHtml = """
        <!DOCTYPE html><html><head><title>Meta AI</title></head><body><script>(function() {
          if (document.readyState !== 'loading') { executeChallenge(); }
          function executeChallenge() {
            fetch('/__rd_verify_Q_6hBQXYJR993bp0zsEPPCJv__wzHekVdXk-NE7D8E4l2AqNvg?challenge=3', { method: 'POST' })
            .finally(() => window.location.reload());
          }
        })();</script></body></html>
    """.trimIndent()

    @Test
    fun detectsMeta403ChallengeByHeaderOrHost() {
        assertTrue(
            MetaChallengeDetector.isChallengeHttpResponse(
                statusCode = 403,
                host = "www.meta.ai",
                responseHeaders = mapOf("x-fb-rd" to "1"),
            )
        )
        assertTrue(
            MetaChallengeDetector.isChallengeHttpResponse(
                statusCode = 403,
                host = "www.meta.ai",
                responseHeaders = emptyMap(),
            )
        )
        assertTrue(
            MetaChallengeDetector.isChallengeHttpResponse(
                statusCode = 403,
                host = "edge.example.com",
                responseHeaders = mapOf("X-FB-RD" to "1"),
            )
        )
        assertFalse(
            MetaChallengeDetector.isChallengeHttpResponse(
                statusCode = 404,
                host = "www.meta.ai",
                responseHeaders = mapOf("x-fb-rd" to "1"),
            )
        )
        assertFalse(
            MetaChallengeDetector.isChallengeHttpResponse(
                statusCode = 403,
                host = "example.com",
                responseHeaders = emptyMap(),
            )
        )
    }

    @Test
    fun detectsMetaChallengeHtmlAccurately() {
        assertTrue(MetaChallengeDetector.isChallengeHtml(realChallengeHtml, bodyText = ""))
        assertFalse(
            MetaChallengeDetector.isChallengeHtml(
                html = "<html><body><button>Log in</button></body></html>",
                bodyText = "Log in",
            )
        )
        assertFalse(
            MetaChallengeDetector.isChallengeHtml(
                html = "<html><script>executeChallenge()</script></html>",
                bodyText = "Ask Meta AI",
            )
        )
    }

    @Test
    fun neverWipesCookiesOnOpenMetaRetry() {
        assertFalse(
            MetaChallengeDetector.shouldWipeSessionOnError(
                currentStep = "open_meta",
                errorMessage = "meta.ai Log in / Sign up controls did not render",
            )
        )
        assertFalse(
            MetaChallengeDetector.shouldWipeSessionOnError(
                currentStep = "starting",
                errorMessage = "Timeout",
            )
        )
        assertTrue(
            MetaChallengeDetector.shouldWipeSessionOnError(
                currentStep = "open_meta",
                errorMessage = "ACCESS_DENIED_RESET:blocked",
            )
        )
        assertTrue(
            MetaChallengeDetector.shouldWipeSessionOnError(
                currentStep = "fill_dob_password",
                errorMessage = "PASSWORD_HIDE_RESET:1",
            )
        )
        assertTrue(
            MetaChallengeDetector.shouldWipeSessionOnError(
                currentStep = "click_login",
                errorMessage = "Visible Login button not found",
            )
        )
    }

    @Test
    fun totpAndIdentityHelpersStayHealthy() {
        val code = TotpHelper.generateTotpCode("JBSWY3DPEHPK3PXP", timestampMs = 59_000L)
        assertEquals(6, code.length)
        assertTrue(code.all { it.isDigit() })
        val phone = PhoneAndIdentityGenerator.generatePhoneNumberForCountry(Country2Fa.US)
        assertEquals(10, phone.length)
        assertTrue(phone.all { it.isDigit() })
    }
}
