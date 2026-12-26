package com.example

import com.example.engine.AccountsCenterRoutes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountsCenterRoutesTest {

    private val twoFaUrl = "https://accountscenter.meta.com/password_and_security/two_factor"
    private val contactUrl = "https://accountscenter.meta.com/youraccount/contact_points/"

    @Test
    fun detectsWrongAccountsCenterLandingPages() {
        assertTrue(
            AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(
                url = "https://accountscenter.meta.com/",
                targetUrl = twoFaUrl,
            )
        )
        assertTrue(
            AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(
                url = "https://accountscenter.meta.com/password_and_security",
                targetUrl = twoFaUrl,
            )
        )
        assertTrue(
            AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(
                url = "https://accountscenter.meta.com/",
                targetUrl = contactUrl,
            )
        )
        assertFalse(
            AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(
                url = "https://accountscenter.meta.com/password_and_security/two_factor",
                targetUrl = twoFaUrl,
            )
        )
        assertFalse(
            AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(
                url = "https://accountscenter.meta.com/youraccount/contact_points/",
                targetUrl = contactUrl,
            )
        )
    }

    @Test
    fun classifiesMetaFlowAndQuestUrls() {
        assertTrue(AccountsCenterRoutes.isAccountsCenterOrMetaFlowUrl(twoFaUrl))
        assertTrue(AccountsCenterRoutes.isAccountsCenterOrMetaFlowUrl("https://auth.meta.com/checkpoints/"))
        assertFalse(AccountsCenterRoutes.isAccountsCenterOrMetaFlowUrl("https://muse.ai/access"))
        assertFalse(AccountsCenterRoutes.isAccountsCenterOrMetaFlowUrl("about:blank"))
        assertTrue(AccountsCenterRoutes.isMetaQuestUrl("https://www.meta.com/quest/"))
        assertTrue(AccountsCenterRoutes.isTwoFactorUrl(twoFaUrl))
    }
}
