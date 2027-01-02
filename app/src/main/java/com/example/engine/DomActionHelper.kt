package com.example.engine

import com.example.model.Country2Fa
import com.example.model.DobData
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/**
 * High-level DOM automation actions matching helpers.js, backed by
 * assets/ext/dom_helpers.js executed inside one tab's isolated WebView.
 */
class DomActionHelper(
    private val controller: IsolatedWebViewController,
    private val isAborted: () -> Boolean,
    private val log: (String) -> Unit,
) {
    private fun quote(s: String): String = JSONObject.quote(s)

    private fun toJsArray(items: List<String>): String {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        return arr.toString()
    }

    suspend fun interruptibleDelay(ms: Long): Boolean {
        val end = System.currentTimeMillis() + maxOf(0L, ms)
        while (System.currentTimeMillis() < end) {
            if (isAborted()) return false
            delay(minOf(40L, end - System.currentTimeMillis()))
        }
        return !isAborted()
    }

    /**
     * Waits calmly for Meta's HTTP 403 `__rd_verify_` JS challenge to POST, store
     * `rd_challenge`, run `window.location.reload()`, and load the real `meta.ai` page
     * WITHOUT wiping cookies or injecting heavy DOM scripts mid-challenge.
     */
    suspend fun waitForMetaChallengeAndLoad(timeoutMs: Long = 30_000L): Boolean {
        val start = System.currentTimeMillis()
        val deadline = start + timeoutMs
        var challengeSeenAt = 0L
        var challengeLogged = false
        var challengeReloads = 0
        var netReloads = 0

        while (System.currentTimeMillis() < deadline) {
            if (isAborted()) return false
            val light = controller.evalRawJsonObject(
                MetaChallengeDetector.LIGHT_PAGE_HEALTH_JS,
                timeoutMs = 1500L,
            )
            if (light != null) {
                val isChallenge = light.optBoolean("isChallenge", false)
                val isNetErr = light.optBoolean("isNetworkError", false)
                val ready = light.optString("readyState", "")
                val textLen = light.optInt("textLen", 0)
                val hasInteractive = light.optBoolean("hasInteractive", false)

                if (isChallenge) {
                    val now = System.currentTimeMillis()
                    if (challengeSeenAt == 0L) challengeSeenAt = now
                    if (!challengeLogged) {
                        challengeLogged = true
                        log("Completing Meta browser check (keeping rd_challenge cookie)...")
                    }
                    // Only reload gently (keeping cookies) if the challenge script itself stalls > 12s
                    if (now - challengeSeenAt > 12_000L && challengeReloads < 1) {
                        challengeReloads++
                        challengeSeenAt = now
                        log("Retrying Meta verification check...")
                        controller.reload()
                        if (!interruptibleDelay(600)) return false
                        continue
                    }
                    if (!interruptibleDelay(280)) return false
                    continue
                }

                if (isNetErr && netReloads < 2) {
                    netReloads++
                    log("Network issue detected — refreshing tab ($netReloads/2)...")
                    controller.reload()
                    if (!interruptibleDelay(650)) return false
                    continue
                }

                // Transitioned off challenge page into real Meta AI document
                if (challengeLogged) {
                    controller.flushCookies()
                    challengeLogged = false
                    challengeSeenAt = 0L
                }

                if ((ready == "complete" || ready == "interactive") && (hasInteractive || textLen >= 20)) {
                    controller.flushCookies()
                    return true
                }
            }
            if (!interruptibleDelay(260)) return false
        }
        return false
    }

    suspend fun waitForTabComplete(timeoutMs: Long = 10_000L, expectedHost: String = "") {
        val start = System.currentTimeMillis()
        val deadline = start + timeoutMs
        val hostNeedle = expectedHost.lowercase()
        val hostCutoff = start + minOf(timeoutMs, 7000L)
        var netReloads = 0

        while (System.currentTimeMillis() < deadline) {
            if (isAborted()) return
            val url = controller.getUrl()
            val urlLower = url.lowercase()
            if (hostNeedle.isNotEmpty() && !urlLower.contains(hostNeedle) && System.currentTimeMillis() < hostCutoff) {
                if (!interruptibleDelay(90)) return
                continue
            }
            val light = controller.evalRawJsonObject(
                MetaChallengeDetector.LIGHT_PAGE_HEALTH_JS,
                timeoutMs = 1500L,
            )
            if (light != null) {
                if (light.optBoolean("isChallenge", false)) {
                    if (!interruptibleDelay(260)) return
                    continue
                }
                val isNetErr = light.optBoolean("isNetworkError", false)
                if (isNetErr && netReloads < 2) {
                    netReloads++
                    log("Network issue detected — refreshing tab ($netReloads/2)...")
                    controller.reload()
                    if (!interruptibleDelay(550)) return
                    continue
                }
                val ready = light.optString("readyState", "")
                if (ready == "complete" || (ready == "interactive" && !controller.isLoading)) {
                    return
                }
            } else if (!controller.isLoading && url.isNotBlank()) {
                return
            }
            if (!interruptibleDelay(140)) return
        }
    }

    suspend fun waitForElement(
        targets: List<String>,
        timeoutMs: Long = 11_000L,
        autoScroll: Boolean = true,
        pollIntervalMs: Long = 160L,
    ): String? {
        val jsArr = toJsArray(targets)
        val deadline = System.currentTimeMillis() + timeoutMs
        var poll = 0
        while (true) {
            if (isAborted()) return null
            val hit = controller.evalString("window.__MetaAutoDom && window.__MetaAutoDom.findFirstTarget($jsArr)")
            if (hit == "__META_ACCESS_DENIED__") {
                throw IllegalStateException("ACCESS_DENIED_RESET:You are not allowed to access this page at this time.")
            }
            if (hit == "__META_CHALLENGE__") {
                val rem = deadline - System.currentTimeMillis()
                if (rem <= 0L) break
                if (!interruptibleDelay(minOf(300L, rem))) return null
                continue
            }
            if (!hit.isNullOrBlank()) return hit

            poll++
            if (autoScroll && timeoutMs >= 1000L && poll >= 8 && poll % 8 == 0) {
                controller.evalRaw("window.__MetaAutoDom && window.__MetaAutoDom.scrollSearch(${poll / 8})")
            }
            val rem = deadline - System.currentTimeMillis()
            if (rem <= 0L) break
            if (!interruptibleDelay(minOf(pollIntervalMs, rem))) return null
        }
        return null
    }

    suspend fun clickElement(targets: List<String>, waitForEnabledMs: Long = 3000L): JSONObject {
        val jsArr = toJsArray(targets)
        val deadline = System.currentTimeMillis() + waitForEnabledMs
        var lastErr = "Element not clickable"
        var attempt = 0
        while (true) {
            if (isAborted()) throw IllegalStateException("Aborted")
            val res = controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.clickTarget($jsArr)")
            if (res != null && res.optBoolean("ok", false)) return res
            lastErr = res?.optString("error").orEmpty().ifBlank { lastErr }
            attempt++
            if (attempt % 2 == 1) {
                controller.evalRaw("window.__MetaAutoDom && window.__MetaAutoDom.scrollSearch($attempt)")
            }
            if (System.currentTimeMillis() >= deadline) break
            if (!interruptibleDelay(90)) throw IllegalStateException("Aborted")
        }
        throw IllegalStateException(lastErr)
    }

    suspend fun readInputValues(selector: String): List<String> {
        val arr = controller.evalJson("window.__MetaAutoDom && window.__MetaAutoDom.readInputValues(${quote(selector)})") as? JSONArray
            ?: return emptyList()
        return (0 until arr.length()).map { arr.optString(it, "") }
    }

    suspend fun fillInput(
        selector: String,
        value: String,
        matchDigitsOnly: Boolean = false,
        verifyDelayMs: Long = 60L,
        maxAttempts: Int = 4,
    ): Boolean {
        val targetDigits = if (matchDigitsOnly) value.filter { it.isDigit() } else ""
        var lastErr = "Failed to fill input"
        for (attempt in 0 until maxAttempts) {
            if (isAborted()) throw IllegalStateException("Aborted")
            val useExec = attempt >= 1
            val res = controller.evalJsonObject(
                "window.__MetaAutoDom && window.__MetaAutoDom.fillInput(${quote(selector)}, ${quote(value)}, $useExec)"
            )
            if (res != null && res.optBoolean("ok", false)) {
                if (verifyDelayMs > 0) interruptibleDelay(verifyDelayMs)
                val vals = readInputValues(selector)
                val matches = vals.any { it.trim() == value.trim() } ||
                    (matchDigitsOnly && targetDigits.length >= 6 && vals.any { v ->
                        val d = v.filter { ch -> ch.isDigit() }
                        d == targetDigits || d.endsWith(targetDigits)
                    }) ||
                    (vals.isEmpty() && value.isEmpty())
                if (matches) return true
                lastErr = "Input did not retain value (got=$vals)"
            } else {
                lastErr = res?.optString("error").orEmpty().ifBlank { lastErr }
            }
            if (attempt < maxAttempts - 1) interruptibleDelay(70)
        }
        throw IllegalStateException(lastErr)
    }

    suspend fun fillContactEmail(email: String, hints: List<String>): String {
        val res = controller.evalJsonObject(
            "window.__MetaAutoDom && window.__MetaAutoDom.fillContactEmail(${quote(email)}, ${toJsArray(hints)})"
        )
        if (res != null && res.optBoolean("ok", false)) {
            return res.optString("value", "")
        }
        throw IllegalStateException(res?.optString("error") ?: "Resilient contact email fill failed")
    }

    suspend fun fillPasswordReactSafe(password: String, waitMs: Long = 2600L): Boolean {
        val deadline = System.currentTimeMillis() + waitMs
        while (true) {
            if (isAborted()) return false
            val res = controller.evalJsonObject(
                "window.__MetaAutoDom && window.__MetaAutoDom.fillPassword(${quote(password)})"
            )
            if (res != null && res.optBoolean("found", false) && res.optBoolean("filled", false)) {
                interruptibleDelay(45)
                return true
            }
            if (System.currentTimeMillis() >= deadline) break
            if (!interruptibleDelay(80)) return false
        }
        return false
    }

    suspend fun checkDobContinueConditions(): JSONObject? =
        controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.checkDobContinueConditions()")

    suspend fun fillDobFields(dob: DobData): DobData {
        val months = listOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"
        )
        val year = dob.year.coerceIn(1940, 2006)
        val month = dob.month.coerceIn(1, 12)
        val day = dob.day.coerceIn(1, 28)

        val yearRes = selectDobRole("year", listOf(year.toString()))
        if (yearRes?.optBoolean("missing") == true) {
            throw IllegalStateException("Year field not found on DOB screen")
        }
        val resolvedYear = yearRes?.optInt("extractedYear", year)?.takeIf { it in 1940..2006 } ?: year

        interruptibleDelay(40)
        val mName = months[month - 1]
        runCatching {
            selectDobRole("month", listOf(mName, mName.take(3), month.toString(), month.toString().padStart(2, '0')))
        }
        interruptibleDelay(40)
        runCatching {
            selectDobRole("day", listOf(day.toString(), day.toString().padStart(2, '0')))
        }
        return DobData(month = month, day = day, year = resolvedYear)
    }

    private suspend fun selectDobRole(role: String, candidates: List<String>): JSONObject? {
        val jsArr = toJsArray(candidates)
        val prep = controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.dobPrep(${quote(role)}, $jsArr)")
            ?: throw IllegalStateException("Failed inspecting $role field")
        if (prep.optBoolean("missing")) return prep
        if (!prep.optBoolean("ok")) throw IllegalStateException(prep.optString("error", "Failed preparing $role"))
        if (prep.optBoolean("done")) return prep

        val deadline = System.currentTimeMillis() + 5500L
        var dir = 1
        interruptibleDelay(60)
        while (System.currentTimeMillis() < deadline) {
            if (isAborted()) throw IllegalStateException("Aborted")
            val res = controller.evalJsonObject(
                "window.__MetaAutoDom && window.__MetaAutoDom.dobPickOption(${quote(role)}, $jsArr, $dir)"
            )
            val status = res?.optString("status").orEmpty()
            if (status == "scrolled" && !res!!.optBoolean("moved", true)) dir *= -1
            if (status == "clicked") {
                interruptibleDelay(80)
                return JSONObject().put("ok", true).put("done", true).put("extractedYear", candidates.firstOrNull()?.toIntOrNull() ?: 0)
            }
            interruptibleDelay(60)
        }
        throw IllegalStateException("Could not select $role (${candidates.firstOrNull()}) from DOB picker")
    }

    suspend fun fillOtpCode(code: String, verifyDelayMs: Long = 160L, maxAttempts: Int = 3): Boolean {
        val clean = code.trim()
        var lastErr = "OTP fill failed"
        for (attempt in 0 until maxAttempts) {
            if (isAborted()) throw IllegalStateException("Aborted")
            val res = controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.fillOtpCode(${quote(clean)})")
            if (res != null && res.optBoolean("ok", false)) {
                interruptibleDelay(verifyDelayMs)
                return true
            }
            lastErr = res?.optString("error").orEmpty().ifBlank { lastErr }
            if (attempt < maxAttempts - 1) interruptibleDelay(80)
        }
        throw IllegalStateException(lastErr)
    }

    suspend fun fillDetailsNameAndReadUsername(name: String): String {
        val res = controller.evalJsonObject(
            "window.__MetaAutoDom && window.__MetaAutoDom.fillDetailsNameAndReadUsername(${quote(name)})"
        ) ?: throw IllegalStateException("Failed on Meta details screen")
        if (!res.optBoolean("ok", false)) {
            throw IllegalStateException(res.optString("error", "Failed filling details name"))
        }
        interruptibleDelay(80)
        return res.optString("username", "").ifBlank { "prefilled_user" }
    }

    suspend fun getMuseVerificationState(): JSONObject =
        controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.getMuseVerificationState()")
            ?: JSONObject().put("isLoading", true)

    suspend fun clickWelcomeMuseProfile(): JSONObject =
        controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.clickWelcomeMuseProfile()")
            ?: JSONObject().put("ok", false)

    suspend fun clickCheckpointMenu(): Boolean =
        controller.evalBoolean("Boolean(window.__MetaAutoDom && window.__MetaAutoDom.clickCheckpointMenu())")

    suspend fun uploadSelfieBase64(base64: String, mime: String = "image/jpeg", fileName: String = "selfie.jpg") {
        // Trigger file chooser / button only if no input[type=file] exists
        val hasFile = controller.evalBoolean("document.querySelectorAll('input[type=\"file\"]').length > 0")
        if (!hasFile) {
            runCatching {
                clickElement(listOf("Upload photo", "Upload a photo", "Upload selfie", "Choose file", "Select photo", "Add photo", "Upload"), 1500L)
                interruptibleDelay(250)
            }
        }
        val res = controller.evalJsonObject(
            "window.__MetaAutoDom && window.__MetaAutoDom.uploadSelfieBase64(${quote(base64)}, ${quote(mime)}, ${quote(fileName)})",
            timeoutMs = 8000L,
        )
        if (res == null || !res.optBoolean("ok", false)) {
            throw IllegalStateException(res?.optString("error") ?: "Selfie upload failed")
        }
    }

    suspend fun get2faLandingState(): JSONObject =
        controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.get2faLandingState()")
            ?: JSONObject().put("isLoading", true)

    suspend fun clickAccountsCenterAccountCard(displayName: String, username: String): JSONObject =
        controller.evalJsonObject(
            "window.__MetaAutoDom && window.__MetaAutoDom.clickAccountsCenterAccountCard(${quote(displayName)}, ${quote(username)})"
        ) ?: JSONObject().put("ok", false)

    suspend fun get2faSetupScreenState(): JSONObject =
        controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.get2faSetupScreenState()")
            ?: JSONObject()

    suspend fun extract2faSecretKey(): String? {
        val res = controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.extract2faSecretKey()")
        val key = res?.optString("key").orEmpty()
        return if (res?.optBoolean("ok") == true && key.isNotBlank()) key else null
    }

    suspend fun getContactPhoneSubmitState(initialUrl: String = ""): JSONObject =
        controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.getContactPhoneSubmitState(${quote(initialUrl)})")
            ?: JSONObject().put("isLoading", true)

    suspend fun selectFirstUncheckedAccountCheckbox(): Boolean =
        controller.evalBoolean("Boolean(window.__MetaAutoDom && window.__MetaAutoDom.selectFirstUncheckedAccountCheckbox())")

    suspend fun fillInputNearLabel(labelText: String, selector: String, value: String, useExec: Boolean = false): Boolean {
        val res = controller.evalJsonObject(
            "window.__MetaAutoDom && window.__MetaAutoDom.fillInputNearLabel(${quote(labelText)}, ${quote(selector)}, ${quote(value)}, $useExec)"
        )
        return res?.optBoolean("ok", false) == true
    }

    suspend fun navigateAssignUrl(url: String) {
        controller.evalRaw(
            "(function(){try{window.location.assign(${quote(url)});}catch(e){window.location.href=${quote(url)};}return true;})()",
            timeoutMs = 1200L,
        )
    }

    suspend fun detectRateLimitOrBlock(): JSONObject =
        controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.detectRateLimitOrBlock()")
            ?: JSONObject()

    suspend fun clickExactOkDialogButton(): Boolean {
        val res = controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.clickExactOkDialogButton()")
        return res?.optBoolean("ok", false) == true
    }

    suspend fun hasPhoneOnPage(digits: String): Boolean =
        controller.evalBoolean("Boolean(window.__MetaAutoDom && window.__MetaAutoDom.hasPhoneOnPage(${quote(digits)}))")

    data class CountryPickResult(
        val hasPicker: Boolean,
        val selected: Boolean,
        val verified: Boolean,
        val currentLabel: String = "",
        val mode: String = "",
    )

    private fun countryConfig(country: Country2Fa): JSONObject = JSONObject().apply {
        put("code", country.code)
        put("name", country.displayName)
        put("dialCode", country.dialCode)
        put("searchTerm", country.searchTerm)
    }

    suspend fun isPhoneCountrySelected(country: Country2Fa): Boolean {
        val cfg = countryConfig(country)
        val res = controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.verifyPhoneCountrySelected($cfg)")
        return res?.optBoolean("matched", false) == true
    }

    suspend fun selectPhoneCountry(country: Country2Fa): CountryPickResult {
        val cfg = countryConfig(country)
        val res = controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.selectPhoneCountry($cfg)")
            ?: return CountryPickResult(hasPicker = false, selected = false, verified = false)

        if (res.optBoolean("selected", false)) {
            val verified = res.optBoolean("verified", false) || isPhoneCountrySelected(country)
            return CountryPickResult(
                hasPicker = true,
                selected = true,
                verified = verified,
                currentLabel = res.optString("current", ""),
                mode = res.optString("mode", ""),
            )
        }

        if (res.optBoolean("openedPicker", false)) {
            interruptibleDelay(280L)
            var picked = false
            var pickedLabel = ""
            var needsSave = false
            var wrappedOnce = false
            var stuckAtBottomCount = 0
            for (attempt in 0 until 45) {
                if (isAborted()) {
                    return CountryPickResult(hasPicker = true, selected = false, verified = false)
                }
                val attemptCfg = JSONObject(cfg.toString()).put("allowWrapToTop", !wrappedOnce)
                val pickRes = controller.evalJsonObject(
                    "window.__MetaAutoDom && window.__MetaAutoDom.pickCountryInModal($attemptCfg)"
                )
                if (pickRes?.optBoolean("selected", false) == true) {
                    picked = true
                    pickedLabel = pickRes.optString("label", "")
                    needsSave = pickRes.optBoolean("hasSaveBtn", false)
                    break
                }
                if (pickRes?.optBoolean("wrappedToTop", false) == true) {
                    wrappedOnce = true
                    interruptibleDelay(200L)
                    continue
                }
                if (pickRes?.optBoolean("atBottom", false) == true && wrappedOnce) {
                    stuckAtBottomCount++
                    if (stuckAtBottomCount >= 2) break
                }
                val waitMs = when {
                    pickRes?.optBoolean("typedSearch", false) == true -> 340L
                    pickRes?.optBoolean("scrolled", false) == true -> 140L
                    else -> 200L
                }
                interruptibleDelay(waitMs)
            }
            if (picked) {
                // Give React a moment to mark the radio button selected & enable the Save button
                interruptibleDelay(180L)
                if (needsSave) {
                    for (saveTry in 0 until 3) {
                        val saveRes = controller.evalJsonObject(
                            "window.__MetaAutoDom && window.__MetaAutoDom.clickCountryModalSave()"
                        )
                        if (saveRes?.optBoolean("clicked", false) == true) break
                        interruptibleDelay(160L)
                    }
                } else {
                    // Fallback save attempt in case Save button appeared after clicking row
                    controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.clickCountryModalSave()")
                }

                interruptibleDelay(280L)
                var verified = false
                var currentLabel = pickedLabel
                for (check in 0 until 5) {
                    if (isAborted()) break
                    val verifyRes = controller.evalJsonObject(
                        "window.__MetaAutoDom && window.__MetaAutoDom.verifyPhoneCountrySelected($cfg)"
                    )
                    if (verifyRes?.optBoolean("matched", false) == true) {
                        verified = true
                        currentLabel = verifyRes.optString("current", pickedLabel)
                        break
                    }
                    interruptibleDelay(200L)
                }
                return CountryPickResult(
                    hasPicker = true,
                    selected = true,
                    verified = verified,
                    currentLabel = currentLabel,
                    mode = res.optString("mode", "modal"),
                )
            }
            // Close modal if still open so phone input stays reachable
            runCatching { clickElement(listOf("Close", "Cancel", "Back", "button[aria-label*=\"Close\" i]"), 900L) }
            interruptibleDelay(180L)
            return CountryPickResult(hasPicker = true, selected = false, verified = false, mode = res.optString("mode", ""))
        }

        return CountryPickResult(
            hasPicker = res.optBoolean("hasPicker", false),
            selected = false,
            verified = false,
            currentLabel = res.optString("current", ""),
            mode = res.optString("mode", ""),
        )
    }

    suspend fun clickDeleteEmailConfirm(allowPre: Boolean = true): JSONObject =
        controller.evalJsonObject("window.__MetaAutoDom && window.__MetaAutoDom.clickDeleteEmailConfirm($allowPre)")
            ?: JSONObject().put("clicked", false)
}
