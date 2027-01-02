package com.example.engine

import com.example.data.SelfieRepository
import com.example.data.VaultAccountEntity
import com.example.model.AutomationSteps
import com.example.model.Country2Fa
import com.example.model.DobData
import com.example.model.LogEntry
import com.example.model.TabRunStatus
import com.example.model.TabUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicLong

/**
 * Exact 29-step state machine ported faithfully from the user's background.js.
 *
 * Each tab owns its own TabAutomationEngine instance, its own isolated
 * MaildropClient (isolated maildrop.cc mailbox), its own
 * IsolatedWebViewController (separate Chromium profile when MULTI_PROFILE
 * is supported), and its own independent TabContext & logs.
 */
class TabAutomationEngine(
    val tabIndex: Int,
    val tabLabel: String,
    private val scope: CoroutineScope,
    val controller: IsolatedWebViewController,
    private val mailClient: MaildropClient,
    private val selfieRepository: SelfieRepository,
    private val passwordProvider: () -> String,
    private val countryProvider: () -> Country2Fa,
    private val onAccountSaved: suspend (VaultAccountEntity) -> Unit,
    private val onGlobalLog: (LogEntry) -> Unit,
) {
    private val _state = MutableStateFlow(
        TabUiState(
            index = tabIndex,
            label = tabLabel,
            isMultiProfileIsolated = controller.isMultiProfileSupported,
        )
    )
    val state: StateFlow<TabUiState> = _state.asStateFlow()

    private var runJob: Job? = null
    @Volatile
    private var runToken: Long = 0L
    @Volatile
    private var isRunningFlag: Boolean = false
    private val logSeq = AtomicLong(0L)

    private val dom = DomActionHelper(
        controller = controller,
        isAborted = { !isRunningFlag },
        log = { msg -> recordLog(msg) },
    )

    private data class TabContext(
        var token: Long,
        var initialGmail: String = "",
        var gmailGenerated: Boolean = false,
        var email: String = "",
        var emailGenerated: Boolean = false,
        var password: String = "",
        var country: Country2Fa = Country2Fa.US,
        var username: String = "",
        var displayName: String = "",
        var dob: DobData? = null,
        var metaOtpCode: String = "",
        val triedMetaCodes: MutableSet<String> = mutableSetOf(),
        val metaMailExcludeIds: MutableSet<String> = mutableSetOf(),
        val preMetaMailIds: MutableSet<String> = mutableSetOf(),
        var phone2fa: String = "",
        var phone2faNational: String = "",
        var phone2faCountry: Country2Fa = Country2Fa.US,
        var contactPhoneAdded: Boolean = false,
        var twoFaKey: String = "",
        var passwordFilledOnDob: Boolean = false,
        var isStandaloneDobPage: Boolean = false,
        var sessionPrepared: Boolean = false,
        var passwordHideResets: Int = 0,
        var preservingPasswordHideCount: Boolean = false,
        var museUsedSavedProfile: Boolean = false,
        var inLogoutRecovery: Boolean = false,
        var consecutiveRateLimits: Int = 0,
    )

    fun onUrlUpdated(url: String) {
        _state.update { it.copy(currentUrl = url) }
    }

    fun onProgressUpdated(progress: Int, loading: Boolean) {
        _state.update { it.copy(pageProgress = progress, isPageLoading = loading) }
    }

    fun onWebViewError(message: String) {
        recordLog(message, isError = true)
    }

    fun onWebViewInfo(message: String) {
        recordLog(message, isError = false)
    }

    fun onContentReadyUpdated(ready: Boolean) {
        _state.update { it.copy(hasRenderedContent = ready) }
    }

    fun start() {
        if (isRunningFlag) return
        val pw = passwordProvider()
        if (pw.length < 6) {
            recordLog("Please enter an account password (min 6 characters).", isError = true)
            _state.update { it.copy(status = TabRunStatus.Error, lastMessage = "Password min 6 chars") }
            return
        }
        val country = countryProvider()
        val myToken = ++runToken
        isRunningFlag = true
        _state.update {
            it.copy(
                isRunning = true,
                status = TabRunStatus.Running,
                currentStep = "starting",
                stepIndex = 0,
                lastMessage = "Starting (${country.chipLabel})",
            )
        }
        recordLog("Worker started (2FA Country: ${country.displayName} ${country.dialCode}).")

        runJob = scope.launch {
            runStateMachine(myToken, pw, country)
        }
    }

    fun stop() {
        runToken++
        isRunningFlag = false
        runJob?.cancel()
        runJob = null
        _state.update {
            it.copy(
                isRunning = false,
                status = TabRunStatus.Ready,
                currentStep = "idle",
                lastMessage = "Stopped by user",
            )
        }
        recordLog("Worker stopped by user.")
    }

    fun wipeManual() {
        scope.launch {
            if (isRunningFlag) stop()
            mailClient.resetSession()
            controller.wipeSession(clearHttpCache = true)
            _state.update {
                it.copy(
                    status = TabRunStatus.Ready,
                    currentStep = "idle",
                    stepIndex = 0,
                    initialGmail = "",
                    tempMail = "",
                    username = "",
                    phone2fa = "",
                    twoFaKey = "",
                    lastMessage = "Ready to automate",
                )
            }
            recordLog("Wiped isolated browser cookies, storage, and Maildrop session.")
        }
    }

    private fun recordLog(message: String, isError: Boolean = false) {
        val entry = LogEntry(
            id = logSeq.incrementAndGet(),
            tabLabel = tabLabel,
            timestamp = LogEntry.formatNow(),
            step = _state.value.currentStep,
            message = message,
            isError = isError,
        )
        _state.update { cur ->
            val trimmed = (cur.logs + entry).takeLast(80)
            cur.copy(logs = trimmed, lastMessage = message.take(64))
        }
        onGlobalLog(entry)
    }

    private fun setStep(step: String, index: Int = -1, status: TabRunStatus = TabRunStatus.Running) {
        _state.update {
            it.copy(
                currentStep = step,
                stepIndex = if (index >= 0) index else it.stepIndex,
                status = status,
                lastMessage = AutomationSteps.friendlyLabel(step),
            )
        }
    }

    private suspend fun interruptibleSleep(ms: Long, token: Long, countdownPrefix: String = ""): Boolean {
        val endAt = System.currentTimeMillis() + maxOf(0L, ms)
        var lastSec = -1
        while (System.currentTimeMillis() < endAt) {
            if (!isRunningFlag || runToken != token) return false
            val rem = endAt - System.currentTimeMillis()
            if (countdownPrefix.isNotEmpty()) {
                val sec = maxOf(1, ((rem + 999L) / 1000L).toInt())
                if (sec != lastSec) {
                    lastSec = sec
                    val label = "$countdownPrefix (${sec}s)"
                    val st = if (countdownPrefix.contains("Cool", true) || countdownPrefix.contains("backoff", true)) {
                        TabRunStatus.Cooldown
                    } else {
                        TabRunStatus.UploadingSelfie
                    }
                    setStep(label, status = st)
                }
            }
            delay(minOf(250L, rem))
        }
        return isRunningFlag && runToken == token
    }

    private fun resetCycleContext(ctx: TabContext, preserveHideCount: Boolean = false) {
        ctx.initialGmail = ""
        ctx.gmailGenerated = false
        ctx.email = ""
        ctx.emailGenerated = false
        ctx.username = ""
        ctx.displayName = ""
        ctx.metaOtpCode = ""
        ctx.triedMetaCodes.clear()
        ctx.metaMailExcludeIds.clear()
        ctx.preMetaMailIds.clear()
        ctx.phone2fa = ""
        ctx.phone2faNational = ""
        ctx.contactPhoneAdded = false
        ctx.twoFaKey = ""
        ctx.dob = null
        ctx.passwordFilledOnDob = false
        ctx.isStandaloneDobPage = false
        ctx.sessionPrepared = false
        ctx.museUsedSavedProfile = false
        ctx.inLogoutRecovery = false
        if (!preserveHideCount) ctx.passwordHideResets = 0
        _state.update {
            it.copy(initialGmail = "", tempMail = "", username = "", phone2fa = "", twoFaKey = "")
        }
    }

    private suspend fun runStateMachine(token: Long, initialPassword: String, initialCountry: Country2Fa) {
        val ctx = TabContext(
            token = token,
            password = initialPassword,
            country = initialCountry,
        )

        while (isRunningFlag && runToken == token) {
            ctx.password = passwordProvider().ifBlank { initialPassword }
            ctx.country = countryProvider()
            resetCycleContext(ctx, preserveHideCount = ctx.preservingPasswordHideCount)
            ctx.preservingPasswordHideCount = false

            try {
                for ((idx, stepName) in AutomationSteps.ALL.withIndex()) {
                    if (!isRunningFlag || runToken != token) return
                    setStep(stepName, idx, TabRunStatus.Running)
                    executeStepWithRetry(stepName, ctx)
                    if (!isRunningFlag || runToken != token) return
                    dom.interruptibleDelay(25L)
                }
            } catch (e: Exception) {
                val msg = e.message ?: e.toString()
                if (!isRunningFlag || runToken != token || msg == "Aborted") {
                    recordLog("Automation stopped.")
                    return
                }
                when {
                    msg.startsWith("PASSWORD_HIDE_RESET:") -> {
                        recordLog("Password hidden on DOB page — restarting clean cycle immediately...")
                        interruptibleSleep(450L, token, "Restarting clean session")
                    }

                    msg.startsWith("ACCESS_DENIED_RESET:") -> {
                        recordLog("Meta showed Access Denied — wiping tab & reloading Meta...")
                        controller.wipeSession()
                        mailClient.resetSession()
                        interruptibleSleep(300L, token, "Reloading fresh session")
                    }

                    msg.startsWith("CARD_CHECK_RESET:") -> {
                        recordLog("Card verification screen detected — wiping cookies/session & restarting from meta.ai...")
                        controller.wipeSession(clearHttpCache = true)
                        mailClient.resetSession()
                        interruptibleSleep(250L, token, "Restarting fresh session")
                    }

                    isRateLimitError(msg) -> {
                        ctx.consecutiveRateLimits++
                        val backoff = minOf(90_000L, 25_000L * ctx.consecutiveRateLimits)
                        recordLog("Rate limit detected ($msg) — backing off ${backoff / 1000}s...", isError = true)
                        controller.wipeSession()
                        interruptibleSleep(backoff, token, "Rate-limit backoff")
                    }

                    else -> {
                        val stepNow = _state.value.currentStep
                        recordLog("Error at [$stepNow]: $msg", isError = true)
                        _state.update { it.copy(status = TabRunStatus.Error) }
                        if (MetaChallengeDetector.shouldWipeSessionOnError(stepNow, msg)) {
                            controller.wipeSession()
                            mailClient.resetSession()
                        } else {
                            // Keep rd_challenge cookie during open_meta retries so we don't loop on HTTP 403.
                            recordLog("Keeping verification cookie and retrying meta.ai cleanly...")
                        }
                        interruptibleSleep(1500L, token, "Recovering & restarting")
                    }
                }
            }
        }
    }

    private fun isRateLimitError(msg: String): Boolean =
        Regex(
            "rate limit|429|temporarily blocked|too many requests|requested emails too many times|error updating email|trouble updating your email|action blocked",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(msg)

    private suspend fun executeStepWithRetry(stepName: String, ctx: TabContext) {
        var lastError: Exception? = null
        for (attempt in 0..MAX_STEP_RETRIES) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            try {
                if (attempt > 0) {
                    val waitMs = 240L * attempt + PhoneAndIdentityGenerator.randomInt(30, 90)
                    recordLog("Retrying step \"$stepName\" ($attempt/$MAX_STEP_RETRIES)...")
                    dom.interruptibleDelay(waitMs)
                }

                if (stepName != "open_meta" && stepName != "clear_and_next") {
                    val rate = dom.detectRateLimitOrBlock()
                    if (rate.optBoolean("cardVerification")) {
                        throw IllegalStateException("CARD_CHECK_RESET:${rate.optString("reason")}")
                    }
                    if (rate.optBoolean("accessDenied")) {
                        throw IllegalStateException("ACCESS_DENIED_RESET:${rate.optString("reason")}")
                    }
                    if (rate.optBoolean("limited")) {
                        throw IllegalStateException("Rate limit detected (${rate.optString("reason")})")
                    }
                }

                runStep(stepName, ctx)
                ctx.consecutiveRateLimits = 0
                return
            } catch (e: Exception) {
                lastError = e
                val msg = e.message ?: e.toString()
                if (!isRunningFlag || runToken != ctx.token || msg == "Aborted" ||
                    msg.startsWith("PASSWORD_HIDE_RESET:") || msg.startsWith("ACCESS_DENIED_RESET:") ||
                    msg.startsWith("CARD_CHECK_RESET:") || isRateLimitError(msg)
                ) {
                    throw e
                }
                recordLog("Step \"$stepName\" attempt ${attempt + 1} issue: $msg")
            }
        }
        throw (lastError ?: IllegalStateException("Step $stepName failed"))
    }

    private suspend fun runStep(stepName: String, ctx: TabContext) {
        when (stepName) {
            "open_meta" -> stepOpenMeta(ctx)
            "click_login" -> stepClickLogin()
            "click_mobile_option" -> stepClickMobileOption()
            "fill_random_gmail" -> stepFillRandomGmail(ctx)
            "click_continue_meta" -> stepClickContinueMeta(ctx)
            "fill_dob_password" -> stepFillDobPassword(ctx)
            "click_continue_meta2" -> stepClickContinueMeta2(ctx)
            "fill_username" -> stepFillUsername(ctx)
            "click_continue_meta3" -> stepClickContinueMeta3()
            "meta_otp_switch_tempmail" -> stepMetaOtpSwitchTempMail(ctx)
            "fill_meta_code" -> stepFillMetaCode(ctx)
            "handle_verification_and_selfie" -> stepHandleVerificationAndSelfie(ctx)
            "meta_home_check" -> stepMetaHomeCheck(ctx)
            "open_2fa_url" -> stepOpen2faUrl()
            "click_get_started" -> stepClickGetStarted(ctx)
            "click_sms_whatsapp" -> stepClickSmsWhatsapp()
            "click_continue_2fa" -> stepClickContinue2fa(ctx)
            "fill_phone_2fa" -> stepFillPhone2fa(ctx)
            "click_next_2fa" -> stepNext2fa()
            "open_contact_points" -> stepOpenContactPoints()
            "click_add_contact" -> stepClickAddContact(ctx)
            "click_add_mobile" -> stepClickAddMobile(ctx)
            "fill_phone_contact" -> stepFillPhoneContact(ctx)
            "open_2fa_auth_url" -> stepOpen2faAuthUrl()
            "setup_2fa_authenticator" -> stepSetup2faAuthenticator(ctx)
            "open_contact_points_delete" -> stepOpenContactPointsDelete()
            "delete_contact_email" -> stepDeleteContactEmail(ctx)
            "save_credentials" -> stepSaveCredentials(ctx)
            "clear_and_next" -> stepClearAndNext(ctx)
        }
    }

    private suspend fun stepOpenMeta(ctx: TabContext) {
        if (!ctx.sessionPrepared) {
            if (controller.hasNavigatedOnce) {
                controller.wipeSession(clearHttpCache = false, loadBlank = false)
            }
            mailClient.resetSession()
            ctx.sessionPrepared = true
        }
        recordLog("Opening https://www.meta.ai/ (clean isolated session)...")
        for (loadTry in 0 until 2) {
            controller.loadUrl(META_AI_URL)
            val loaded = dom.waitForMetaChallengeAndLoad(timeoutMs = if (loadTry == 0) 28_000L else 36_000L)
            if (!loaded) {
                recordLog("Meta AI still downloading or checking browser — waiting for Log in...")
            }
            val ready = dom.waitForElement(
                targets = listOf("Log in", "Login", "Sign in", "a[href*=\"auth.meta.com\"]", "a[href*=\"login\"]", "Sign up"),
                timeoutMs = if (loadTry == 0) 18_000L else 24_000L,
                autoScroll = true,
                pollIntervalMs = 260L,
            )
            if (ready != null) {
                onContentReadyUpdated(true)
                controller.flushCookies()
                recordLog("Loaded meta.ai ($ready).")
                return
            }
            if (loadTry == 0) {
                // CRITICAL: Do NOT wipe cookies on retry — wiping destroys Meta's `rd_challenge`
                // cookie earned from `/__rd_verify_` and traps the tab in an infinite white 403 loop.
                recordLog("Retrying meta.ai load (keeping verification cookie)...")
                controller.reload()
                dom.interruptibleDelay(400L)
            }
        }
        throw IllegalStateException("meta.ai Log in / Sign up controls did not render")
    }

    private suspend fun stepClickLogin() {
        val nextTargets = listOf(
            "Use mobile number or email address", "Use mobile number or email",
            "Continue with email", "Sign up with email", "Use email",
            "input[type=\"email\"]", "input[name=\"email\"]", "Continue with Facebook",
            "Log in or sign up", "Get started on Meta AI",
        )
        if (dom.waitForElement(nextTargets, 250L) != null) return

        val loginTargets = listOf(
            "a[href*=\"auth.meta.com\"]", "button[aria-label*=\"Log in\" i]",
            "[role=\"button\"][aria-label*=\"Log in\" i]", "Log in", "Login", "Sign in", "a[href*=\"login\"]",
        )
        val matched = dom.waitForElement(loginTargets, 11_000L)
            ?: throw IllegalStateException("Visible Login button not found on meta.ai")
        val clickInfo = dom.clickElement(listOf(matched) + loginTargets)
        recordLog("Clicked Login ($matched).")

        dom.waitForTabComplete(7000L)
        if (dom.waitForElement(nextTargets, 4000L) != null) return
        val href = clickInfo.optString("href")
        if (href.startsWith("http") && (href.contains("auth.meta.com") || href.contains("/login"))) {
            controller.loadUrl(href)
            dom.waitForTabComplete(8000L)
        }
        if (dom.waitForElement(nextTargets, 8000L) == null) {
            throw IllegalStateException("Login screen did not open after clicking Login")
        }
    }

    private suspend fun stepClickMobileOption() {
        val emailCheck = listOf("input[type=\"email\"]", "input[name=\"email\"]", "input[aria-label*=\"mobile number or email\" i]")
        if (dom.waitForElement(emailCheck, 250L) != null) return
        val targets = listOf(
            "Use mobile number or email address", "Use mobile number or email",
            "Continue with mobile number or email", "Sign up with mobile number or email",
            "Sign up with email", "Continue with email", "Use email address", "Use email", "Use phone or email",
        )
        val matched = dom.waitForElement(targets, 11_000L)
            ?: throw IllegalStateException("Option not found: Use mobile number or email address")
        dom.clickElement(listOf(matched))
        dom.waitForElement(EMAIL_SELECTORS, 11_000L)
            ?: throw IllegalStateException("Email input screen did not open")
        recordLog("Selected \"$matched\".")
    }

    private suspend fun ensureEmailSeated(email: String) {
        val sel = dom.waitForElement(EMAIL_SELECTORS, 10_000L)
        if (sel != null) {
            val ok = runCatching { dom.fillInput(sel, email, verifyDelayMs = 60L, maxAttempts = 3) }.isSuccess
            if (ok) return
        }
        dom.fillContactEmail(email, listOf("Mobile number or email", "Mobile number or email address", "email"))
    }

    private suspend fun stepFillRandomGmail(ctx: TabContext) {
        if (!ctx.gmailGenerated || ctx.initialGmail.isBlank()) {
            ctx.initialGmail = PhoneAndIdentityGenerator.generateRandomGmail()
            ctx.gmailGenerated = true
            _state.update { it.copy(initialGmail = ctx.initialGmail) }
        }
        ensureEmailSeated(ctx.initialGmail)
        recordLog("Started Meta signup with Random Gmail: ${ctx.initialGmail}")
    }

    private suspend fun stepClickContinueMeta(ctx: TabContext) {
        val nextTargets = listOf(
            "Get started on Meta AI", "We'll create your Meta account", "What's your birthday?",
            "select[aria-label*=\"Year\" i]", "[role=\"combobox\"][aria-label*=\"Year\" i]",
            "input[type=\"password\"]",
        ) + CODE_SCREEN_TARGETS
        if (dom.waitForElement(nextTargets, 250L) != null) return
        dom.clickElement(listOf("Continue", "Next", "button[type=\"submit\"]"))
        dom.waitForTabComplete(6000L)
        if (dom.waitForElement(nextTargets, 12_000L) == null) {
            throw IllegalStateException("Timed out waiting for DOB / password screen")
        }
    }

    private suspend fun stepFillDobPassword(ctx: TabContext) {
        val dob = ctx.dob ?: DobData(month = 6, day = 15, year = PhoneAndIdentityGenerator.randomInt(1996, 2004)).also {
            ctx.dob = it
        }
        if (dom.waitForElement(DETAILS_OR_CONFIRM_TARGETS + CODE_SCREEN_TARGETS, 200L) != null) return

        val dobTargets = listOf("Get started on Meta AI", "We'll create your Meta account", "select[aria-label*=\"Year\" i]", "Year", "[role=\"combobox\"]", "select")
        val dobReady = dom.waitForElement(dobTargets, 2500L)
        if (dobReady == null) {
            if (dom.fillPasswordReactSafe(ctx.password, 2600L)) {
                ctx.passwordFilledOnDob = true
                recordLog("Filled password on standalone password screen.")
                return
            }
            dom.waitForElement(dobTargets, 10_000L) ?: throw IllegalStateException("DOB fields not found")
        }
        ctx.dob = dom.fillDobFields(dob)
        if (dom.fillPasswordReactSafe(ctx.password, 2600L)) {
            ctx.passwordFilledOnDob = true
            ctx.isStandaloneDobPage = false
            recordLog("Selected Year ${ctx.dob?.year} and filled password.")
            return
        }
        val isCombined = dom.waitForElement(listOf("Get started on Meta AI", "We'll create your Meta account"), 250L) != null
        val isStandalone = !isCombined && dom.waitForElement(listOf("What's your birthday?"), 250L) != null
        if (isStandalone) {
            ctx.isStandaloneDobPage = true
            recordLog("Standalone birthday page detected; continuing...")
            return
        }
        ctx.passwordHideResets++
        if (ctx.passwordHideResets <= MAX_PASSWORD_HIDE_RESETS) {
            ctx.preservingPasswordHideCount = true
            controller.wipeSession()
            throw IllegalStateException("PASSWORD_HIDE_RESET:${ctx.passwordHideResets}")
        }
        throw IllegalStateException("Password input remained hidden after $MAX_PASSWORD_HIDE_RESETS resets")
    }

    private suspend fun stepClickContinueMeta2(ctx: TabContext) {
        if (dom.waitForElement(DETAILS_OR_CONFIRM_TARGETS + CODE_SCREEN_TARGETS, 200L) != null) return
        val cond = dom.checkDobContinueConditions()
        if (cond != null) {
            if (!cond.optBoolean("yearOk") && ctx.dob != null) runCatching { dom.fillDobFields(ctx.dob!!) }
            if (cond.optBoolean("hasPwdInput") && !cond.optBoolean("pwdOk")) dom.fillPasswordReactSafe(ctx.password, 1500L)
        }
        dom.clickElement(listOf("Continue", "Next", "button[type=\"submit\"]"))
        val targets = DETAILS_OR_CONFIRM_TARGETS + CODE_SCREEN_TARGETS + listOf("input[type=\"password\"]", "Create a password")
        val hit = dom.waitForElement(targets, 14_000L)
            ?: throw IllegalStateException("Timed out waiting for Meta AI details or password")
        if (dom.waitForElement(DETAILS_OR_CONFIRM_TARGETS + CODE_SCREEN_TARGETS, 200L) == null) {
            if (dom.fillPasswordReactSafe(ctx.password, 1800L)) {
                dom.clickElement(listOf("Continue", "Next", "button[type=\"submit\"]"))
                dom.waitForElement(DETAILS_OR_CONFIRM_TARGETS + CODE_SCREEN_TARGETS, 12_000L)
                    ?: throw IllegalStateException("Timed out waiting for details after split password")
            }
        }
        recordLog("Reached \"$hit\".")
    }

    private suspend fun stepFillUsername(ctx: TabContext) {
        if (dom.waitForElement(listOf("Confirm Your account", "Confirm your account", "Enter the confirmation code", "Edit mobile number or email"), 250L) != null) return
        dom.waitForElement(listOf("Edit your Meta AI details", "input[aria-label*=\"Name\" i]", "input[type=\"text\"]"), 11_000L)
            ?: throw IllegalStateException("Meta AI details fields not found")
        val name = ctx.displayName.ifBlank { PhoneAndIdentityGenerator.generateRandomHumanName().also { ctx.displayName = it } }
        val username = dom.fillDetailsNameAndReadUsername(name)
        ctx.username = username
        _state.update { it.copy(username = username) }
        recordLog("Username: $username | Name: $name")
    }

    private suspend fun stepClickContinueMeta3() {
        val nextTargets = listOf(
            "Confirm Your account", "Confirm your account", "Enter the confirmation code",
            "Enter your code", "Check your email", "Edit mobile number or email",
        )
        if (dom.waitForElement(nextTargets, 250L) != null) return
        dom.clickElement(listOf("Confirm", "Continue", "Next", "Finish", "Create account", "button[type=\"submit\"]"))
        val hit = dom.waitForElement(nextTargets, 14_000L)
            ?: throw IllegalStateException("Timed out waiting for Meta OTP / Confirm screen")
        recordLog("Reached \"$hit\".")
    }

    private suspend fun stepMetaOtpSwitchTempMail(ctx: TabContext) {
        val editTargets = listOf(
            "Edit mobile number or email", "Edit Mobile Number or Email",
            "Edit email address", "Edit email", "Change email", "Update email", "Edit contact",
        )
        dom.waitForElement(editTargets + CODE_SCREEN_TARGETS, 11_000L)
            ?: throw IllegalStateException("Meta OTP / Edit email screen not detected")
        val editHit = dom.waitForElement(editTargets, 6000L)
            ?: throw IllegalStateException("Edit Mobile Number or Email button not found")
        dom.clickElement(listOf(editHit) + editTargets)
        dom.waitForElement(EMAIL_SELECTORS, 11_000L)
            ?: throw IllegalStateException("Email edit input did not open")

        if (!ctx.emailGenerated || ctx.email.isBlank()) {
            ctx.email = mailClient.generateRandomEmail()
            ctx.emailGenerated = true
            ctx.preMetaMailIds.clear()
            ctx.preMetaMailIds.addAll(mailClient.getInboxMailIds(ctx.email))
            _state.update { it.copy(tempMail = ctx.email) }
            recordLog("Generated isolated Maildrop inbox: ${ctx.email}")
        }
        ensureEmailSeated(ctx.email)
        val submitTargets = listOf("Continue", "Next", "Save", "Send code", "button[type=\"submit\"]")
        dom.clickElement(submitTargets)
        val landed = dom.waitForElement(CODE_SCREEN_TARGETS, 6500L)
        val postSubmitRate = dom.detectRateLimitOrBlock()
        if (postSubmitRate.optBoolean("limited")) {
            throw IllegalStateException("Rate limit detected (${postSubmitRate.optString("reason")})")
        }
        if (landed == null && dom.waitForElement(EMAIL_SELECTORS, 250L, autoScroll = false) != null) {
            runCatching { dom.clickElement(submitTargets, 2500L) }
            dom.waitForElement(CODE_SCREEN_TARGETS, 5500L)
            val retryRate = dom.detectRateLimitOrBlock()
            if (retryRate.optBoolean("limited")) {
                throw IllegalStateException("Rate limit detected (${retryRate.optString("reason")})")
            }
        }
        recordLog("Switched to Maildrop (${ctx.email}) — waiting for OTP...")
    }

    private suspend fun dismissResendOkPopup(waitMs: Long = 2200L): Boolean {
        val deadline = System.currentTimeMillis() + waitMs
        while (true) {
            if (!isRunningFlag) return false
            val rate = dom.detectRateLimitOrBlock()
            if (rate.optBoolean("limited")) {
                throw IllegalStateException("Rate limit detected (${rate.optString("reason")})")
            }
            if (dom.clickExactOkDialogButton()) {
                dom.interruptibleDelay(200L)
                recordLog("Clicked OK on \"Confirmation code sent\" popup.")
                return true
            }
            if (System.currentTimeMillis() >= deadline) return false
            dom.interruptibleDelay(180L)
        }
    }

    private suspend fun stepFillMetaCode(ctx: TabContext) {
        val pre = dom.getMuseVerificationState()
        if (pre.optBoolean("onMetaHome") || pre.optBoolean("onHumanVerification") || pre.optBoolean("onSelfieUpload")) return

        val resendTargets = listOf("Send code again", "Resend code", "Send new code", "Resend")
        val totalTimeoutMs = 240_000L

        for (otpAttempt in 1..2) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            val cur = dom.getMuseVerificationState()
            if (cur.optBoolean("onMetaHome") || cur.optBoolean("onHumanVerification") || cur.optBoolean("onSelfieUpload")) return
            val curRate = dom.detectRateLimitOrBlock()
            if (curRate.optBoolean("limited")) {
                throw IllegalStateException("Rate limit detected (${curRate.optString("reason")})")
            }

            var code = if (otpAttempt == 1) ctx.metaOtpCode else ""
            if (code.isBlank() || code in ctx.triedMetaCodes) {
                val waitStart = System.currentTimeMillis()
                val waitDeadline = waitStart + totalTimeoutMs
                var resendCount = 0
                var received: String? = null
                recordLog("Polling Maildrop for OTP (${ctx.email}) — auto-resend every 3–4s until arrived...")

                while (System.currentTimeMillis() < waitDeadline) {
                    if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")

                    // Wait 3-4 seconds checking Maildrop inbox continuously
                    val windowMs = PhoneAndIdentityGenerator.randomInt(3000, 4000).toLong()
                    val remainingMs = (waitDeadline - System.currentTimeMillis()).coerceAtLeast(1L)
                    received = mailClient.waitForCode(
                        email = ctx.email,
                        timeoutMs = minOf(windowMs, remainingMs),
                        excludeIds = ctx.preMetaMailIds + ctx.metaMailExcludeIds,
                        excludeCodes = ctx.triedMetaCodes,
                        shouldAbort = { !isRunningFlag || runToken != ctx.token },
                        onStatus = { statusMsg -> recordLog(statusMsg) },
                    )
                    if (!received.isNullOrBlank()) break

                    val midState = dom.getMuseVerificationState()
                    if (midState.optBoolean("onMetaHome") || midState.optBoolean("onHumanVerification") || midState.optBoolean("onSelfieUpload")) {
                        return
                    }
                    val midRate = dom.detectRateLimitOrBlock()
                    if (midRate.optBoolean("limited")) {
                        throw IllegalStateException("Rate limit detected (${midRate.optString("reason")})")
                    }

                    // If a "Confirmation code sent" dialog is already open, clear it first
                    dismissResendOkPopup(waitMs = 250L)

                    val resendHit = dom.waitForElement(resendTargets, 700L, autoScroll = false)
                    if (resendHit != null) {
                        val clickedResend = runCatching {
                            dom.clickElement(listOf(resendHit) + resendTargets, 1600L)
                        }.isSuccess
                        if (clickedResend) {
                            resendCount++
                            val elapsedSec = ((System.currentTimeMillis() - waitStart) / 1000L).coerceAtLeast(1L)
                            recordLog("No OTP yet (${elapsedSec}s) — clicked \"$resendHit\" (#$resendCount)...")
                            dom.interruptibleDelay(350L)
                            val afterResendRate = dom.detectRateLimitOrBlock()
                            if (afterResendRate.optBoolean("limited")) {
                                throw IllegalStateException("Rate limit detected (${afterResendRate.optString("reason")})")
                            }
                            dismissResendOkPopup(waitMs = 2600L)
                        }
                    }
                }
                code = received ?: throw IllegalStateException("Meta OTP not received within ${totalTimeoutMs / 1000L}s")
                ctx.metaOtpCode = code
                recordLog("Received Meta OTP: $code")
            }

            // Ensure any lingering "Confirmation code sent" modal is dismissed before filling Code
            dismissResendOkPopup(waitMs = 250L)
            dom.fillOtpCode(code)
            dom.interruptibleDelay(200L)
            val afterFill = dom.getMuseVerificationState()
            if (afterFill.optBoolean("hasEnabledSubmitBtn") && !afterFill.optBoolean("isLoading")) {
                runCatching { dom.clickElement(listOf("Continue", "Confirm", "Verify", "Next", "button[type=\"submit\"]"), 1800L) }
            }

            val deadline = System.currentTimeMillis() + 25_000L
            var rejected = false
            while (System.currentTimeMillis() < deadline) {
                if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
                val st = dom.getMuseVerificationState()
                if (st.optBoolean("onMetaHome") || st.optBoolean("onHumanVerification") || st.optBoolean("onSelfieUpload")) return
                if (st.optBoolean("hasError")) {
                    ctx.triedMetaCodes.add(code)
                    ctx.metaOtpCode = ""
                    rejected = true
                    recordLog("Meta rejected OTP (${st.optString("errorText")}) — checking newer mail...")
                    break
                }
                dom.interruptibleDelay(200L)
            }
            if (!rejected) return
            ctx.metaMailExcludeIds.addAll(mailClient.getInboxMailIds(ctx.email))
            val rateBeforeRetry = dom.detectRateLimitOrBlock()
            if (rateBeforeRetry.optBoolean("limited")) {
                throw IllegalStateException("Rate limit detected (${rateBeforeRetry.optString("reason")})")
            }
            val resend = dom.waitForElement(resendTargets, 1500L)
            if (resend != null) {
                runCatching { dom.clickElement(listOf(resend) + resendTargets, 1800L) }
                dom.interruptibleDelay(350L)
                dismissResendOkPopup(waitMs = 2200L)
            }
        }
        throw IllegalStateException("Meta OTP failed after 2 attempts")
    }

    private suspend fun stepHandleVerificationAndSelfie(ctx: TabContext) {
        val deadline = System.currentTimeMillis() + 300_000L
        var uploadedSelfie = false
        var clickedConfirm = false
        var loggedCaptcha = false
        var checkpointClicks = 0

        while (System.currentTimeMillis() < deadline) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            val st = dom.getMuseVerificationState()
            if (st.optBoolean("onCardVerification")) {
                throw IllegalStateException("CARD_CHECK_RESET:confirm_with_card")
            }
            if (st.optBoolean("onMetaHome")) {
                recordLog("Meta AI Home detected — proceeding to 2FA!")
                return
            }
            if (st.optBoolean("onWelcomeMuse") || st.optBoolean("onPasswordLogin")) {
                if (st.optBoolean("onWelcomeMuse")) dom.clickWelcomeMuseProfile()
                if (st.optBoolean("onPasswordLogin")) {
                    dom.fillPasswordReactSafe(ctx.password, 2500L)
                    runCatching { dom.clickElement(listOf("Log in", "Continue", "Next"), 2000L) }
                }
                dom.interruptibleDelay(300L)
                continue
            }
            if (st.optBoolean("onHumanVerification")) {
                if (st.optBoolean("hasCaptchaActive")) {
                    setStep("Waiting: solve Captcha manually", status = TabRunStatus.WaitingCaptcha)
                    if (!loggedCaptcha) {
                        loggedCaptcha = true
                        recordLog("Captcha detected — tap Zoom to solve manually and press Confirm.")
                    }
                    dom.interruptibleDelay(350L)
                    continue
                }
                if (st.optBoolean("hasConfirmBtn") || st.optBoolean("hasEnabledContinueBtn")) {
                    if (checkpointClicks >= 3) {
                        if (dom.clickCheckpointMenu()) {
                            dom.interruptibleDelay(350L)
                            runCatching { dom.clickElement(listOf("Log out", "Sign out"), 2500L) }
                        }
                        checkpointClicks = 0
                    } else {
                        val btns = if (st.optBoolean("hasConfirmBtn")) listOf("Confirm", "Continue") else listOf("Continue", "Confirm")
                        runCatching { dom.clickElement(btns, 1200L) }
                        checkpointClicks++
                        recordLog("Human checkpoint — clicked action ($checkpointClicks/3).")
                    }
                }
                dom.interruptibleDelay(400L)
                continue
            }
            if (st.optBoolean("onSelfieUpload")) {
                setStep("Selfie upload", status = TabRunStatus.UploadingSelfie)
                if (!uploadedSelfie) {
                    val preDelay = PhoneAndIdentityGenerator.randomInt(1800, 3200).toLong()
                    recordLog("Selfie Upload detected — human delay ${String.format(Locale.US, "%.1f", preDelay / 1000.0)}s...")
                    if (!interruptibleSleep(preDelay, ctx.token, "Selfie human delay")) throw IllegalStateException("Aborted")

                    val b64 = selfieRepository.getActiveSelfieBase64()
                    dom.uploadSelfieBase64(b64, "image/jpeg", "selfie.jpg")
                    uploadedSelfie = true

                    val postDelay = PhoneAndIdentityGenerator.randomInt(2200, 3800).toLong()
                    recordLog("Selfie injected — human delay ${String.format(Locale.US, "%.1f", postDelay / 1000.0)}s before Confirm...")
                    if (!interruptibleSleep(postDelay, ctx.token, "Confirm human delay")) throw IllegalStateException("Aborted")
                }
                if (!clickedConfirm) {
                    val btn = dom.waitForElement(listOf("Confirm", "Submit", "Continue", "Next"), 3500L)
                    if (btn != null) {
                        dom.clickElement(listOf("Confirm", "Submit", "Continue", "Next"), 2500L)
                        clickedConfirm = true
                        recordLog("Selfie uploaded & Confirmed — waiting naturally for Meta AI Home...")
                    }
                }
                dom.interruptibleDelay(400L)
                continue
            }
            dom.interruptibleDelay(300L)
        }
        throw IllegalStateException("Timed out during Verification / Selfie Upload")
    }

    private suspend fun stepMetaHomeCheck(ctx: TabContext) {
        val st = dom.getMuseVerificationState()
        if (st.optBoolean("onHumanVerification") || st.optBoolean("onSelfieUpload")) {
            stepHandleVerificationAndSelfie(ctx)
        }
        if (dom.getMuseVerificationState().optBoolean("onMetaHome")) return
        dom.waitForElement(META_HOME_TARGETS, 16_000L)
            ?: throw IllegalStateException("Meta AI logged-in home screen not detected")
        recordLog("Meta AI Home verified!")
    }

    private suspend fun hasTargetAccountsCenterControls(targetUrl: String): Boolean {
        val t = targetUrl.lowercase()
        if (t.contains("two_factor")) {
            val landing = dom.get2faLandingState()
            return landing.optBoolean("hasSmsOption") ||
                landing.optBoolean("hasAuthAppOption") ||
                landing.optBoolean("hasGetStartedBtn") ||
                landing.optBoolean("hasAddMethodBtn") ||
                landing.optBoolean("onPasswordPrompt")
        }
        if (t.contains("contact_points")) {
            val hit = dom.waitForElement(
                listOf("Add new contact info", "Add new contact", "Add Contact", "Add mobile number", "input[type=\"password\"]"),
                timeoutMs = 220L,
                autoScroll = false,
            )
            return hit != null
        }
        return true
    }

    private suspend fun tryNavigateAccountsCenterTo2faViaUi(): Boolean {
        val twoFaLink = dom.waitForElement(listOf("Two-factor authentication", "Two factor authentication"), 280L, autoScroll = false)
        if (twoFaLink != null) {
            runCatching { dom.clickElement(listOf(twoFaLink, "Two-factor authentication"), 1600L) }
            dom.interruptibleDelay(250L)
            return true
        }
        val pwSecLink = dom.waitForElement(listOf("Password and security"), 280L, autoScroll = false)
        if (pwSecLink != null) {
            runCatching { dom.clickElement(listOf(pwSecLink, "Password and security"), 1600L) }
            dom.interruptibleDelay(320L)
            val twoFaAfter = dom.waitForElement(listOf("Two-factor authentication", "Two factor authentication"), 2000L, autoScroll = false)
            if (twoFaAfter != null) {
                runCatching { dom.clickElement(listOf(twoFaAfter, "Two-factor authentication"), 1600L) }
                dom.interruptibleDelay(250L)
                return true
            }
        }
        return false
    }

    private suspend fun tryNavigateAccountsCenterToContactPointsViaUi(): Boolean {
        val contactLink = dom.waitForElement(listOf("Contact info", "Contact points", "Personal details"), 280L, autoScroll = false)
        if (contactLink != null) {
            runCatching { dom.clickElement(listOf(contactLink), 1600L) }
            dom.interruptibleDelay(320L)
            val innerContact = dom.waitForElement(listOf("Contact info", "Add new contact info"), 1800L, autoScroll = false)
            if (innerContact != null && innerContact.equals("Contact info", ignoreCase = true)) {
                runCatching { dom.clickElement(listOf(innerContact), 1600L) }
                dom.interruptibleDelay(260L)
            }
            return true
        }
        return false
    }

    private suspend fun ensureNavigatedToAccountsCenter(targetUrl: String, label: String): String {
        val isTwoFactorTarget = targetUrl.lowercase().contains("two_factor")
        val isContactTarget = targetUrl.lowercase().contains("contact_points")

        // If the tab is already loading accountscenter.meta.com, wait calmly instead of cancelling it!
        val initialUrl = controller.getUrl()
        if (!AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(initialUrl, targetUrl) &&
            AccountsCenterRoutes.isAccountsCenterOrMetaFlowUrl(initialUrl) &&
            !AccountsCenterRoutes.isMetaQuestUrl(initialUrl) &&
            hasTargetAccountsCenterControls(targetUrl)
        ) {
            return initialUrl
        }
        val targetSegment = when {
            isTwoFactorTarget -> "two_factor"
            isContactTarget -> "contact_points"
            else -> targetUrl.lowercase()
        }
        if (controller.isLoadingUrlMatching(targetSegment) ||
            controller.isLoadingUrlMatching("auth.meta.com")
        ) {
            dom.waitForTabComplete(9000L, "accountscenter.meta.com")
            val settled = controller.getUrl()
            if (AccountsCenterRoutes.isAccountsCenterOrMetaFlowUrl(settled) &&
                !AccountsCenterRoutes.isMetaQuestUrl(settled) &&
                !AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(settled, targetUrl)
            ) {
                return settled
            }
        }

        for (navAttempt in 0 until 3) {
            controller.loadUrl(targetUrl, stopCurrentFirst = navAttempt == 0)
            dom.waitForTabComplete(11_000L, "accountscenter.meta.com")
            dom.interruptibleDelay(320L)

            val actualUrl = controller.getUrl()
            if (AccountsCenterRoutes.isAccountsCenterOrMetaFlowUrl(actualUrl)) {
                if (AccountsCenterRoutes.isMetaQuestUrl(actualUrl)) {
                    recordLog("Meta Quest intercepted on $label — forcing $targetUrl...")
                    continue
                }
                if (AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(actualUrl, targetUrl)) {
                    dom.interruptibleDelay(400L)
                    val settledUrl = controller.getUrl()
                    if (!AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(settledUrl, targetUrl) ||
                        hasTargetAccountsCenterControls(targetUrl)
                    ) {
                        return settledUrl
                    }
                    recordLog("Landed on Accounts Center ($settledUrl) instead of $label — forcing $targetUrl...")
                    dom.navigateAssignUrl(targetUrl)
                    dom.waitForTabComplete(8500L, "accountscenter.meta.com")
                    dom.interruptibleDelay(300L)
                    val afterAssignUrl = controller.getUrl()
                    if (!AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(afterAssignUrl, targetUrl) ||
                        hasTargetAccountsCenterControls(targetUrl)
                    ) {
                        return afterAssignUrl
                    }
                    if (isTwoFactorTarget) {
                        if (tryNavigateAccountsCenterTo2faViaUi()) {
                            dom.waitForTabComplete(5500L, "accountscenter.meta.com")
                            val afterUi = controller.getUrl()
                            if (!AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(afterUi, targetUrl) ||
                                hasTargetAccountsCenterControls(targetUrl)
                            ) {
                                return afterUi
                            }
                        }
                    } else if (isContactTarget) {
                        if (tryNavigateAccountsCenterToContactPointsViaUi()) {
                            dom.waitForTabComplete(5500L, "accountscenter.meta.com")
                            val afterUi = controller.getUrl()
                            if (!AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(afterUi, targetUrl) ||
                                hasTargetAccountsCenterControls(targetUrl)
                            ) {
                                return afterUi
                            }
                        }
                    }
                    continue
                }
                return actualUrl
            }
            recordLog("Tab still on \"$actualUrl\" — re-navigating to $targetUrl...")
            dom.navigateAssignUrl(targetUrl)
            dom.waitForTabComplete(8500L, "accountscenter.meta.com")
        }
        return controller.getUrl().ifBlank { targetUrl }
    }

    private suspend fun stepOpen2faUrl() {
        recordLog("Opening $TWO_FACTOR_URL ...")
        var landedUrl = ensureNavigatedToAccountsCenter(TWO_FACTOR_URL, "2FA settings")
        val mState = dom.getMuseVerificationState()
        if (mState.optBoolean("onMetaQuest")) {
            recordLog("Re-opening 2FA URL after Quest redirect...")
            landedUrl = ensureNavigatedToAccountsCenter(TWO_FACTOR_URL, "2FA settings")
        } else if (mState.optBoolean("onWelcomeMuse") || mState.optBoolean("onEnterPasswordInstead") || mState.optBoolean("onPasswordLogin")) {
            if (mState.optBoolean("onWelcomeMuse")) dom.clickWelcomeMuseProfile()
            if (mState.optBoolean("onPasswordLogin")) {
                dom.fillPasswordReactSafe(passwordProvider(), 2500L)
                runCatching { dom.clickElement(listOf("Log in", "Continue", "Next"), 2000L) }
            }
            dom.interruptibleDelay(400L)
            if (!AccountsCenterRoutes.isTwoFactorUrl(controller.getUrl())) {
                landedUrl = ensureNavigatedToAccountsCenter(TWO_FACTOR_URL, "2FA settings")
            }
        }
        recordLog("Loaded 2FA settings ($landedUrl).")
    }

    private suspend fun stepClickGetStarted(ctx: TabContext) {
        val deadline = System.currentTimeMillis() + 26_000L
        var lastActionAt = 0L
        var lastNavRecoveryAt = 0L
        var clickedCard = false
        var direct2faNavRetries = 0

        while (System.currentTimeMillis() < deadline) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            val landing = dom.get2faLandingState()
            if (landing.optBoolean("hasSmsOption")) {
                recordLog("2FA method selection screen ready (SMS option visible).")
                return
            }
            val smsHit = dom.waitForElement(
                listOf("Text message (SMS) or WhatsApp", "SMS or WhatsApp", "Text message (SMS)", "SMS"),
                timeoutMs = 150L,
                autoScroll = false,
            )
            if (smsHit != null) {
                recordLog("2FA method selection ready (\"$smsHit\").")
                return
            }

            val curUrlLower = landing.optString("url").ifBlank { controller.getUrl() }.lowercase()
            val now = System.currentTimeMillis()
            val loadingAc = controller.isLoadingUrlMatching("accountscenter.meta.com") ||
                controller.isLoadingUrlMatching("auth.meta.com")

            if (!AccountsCenterRoutes.isAccountsCenterOrMetaFlowUrl(curUrlLower) && !loadingAc && now - lastNavRecoveryAt >= 5500L) {
                lastNavRecoveryAt = now
                recordLog("Tab still on \"$curUrlLower\" — navigating directly to $TWO_FACTOR_URL...")
                ensureNavigatedToAccountsCenter(TWO_FACTOR_URL, "2FA settings")
                clickedCard = false
                dom.interruptibleDelay(240L)
                continue
            }

            val onWrongAccountsCenter = curUrlLower.contains("accountscenter.meta.com") &&
                !curUrlLower.contains("two_factor") &&
                !landing.optBoolean("isLoading") &&
                !landing.optBoolean("hasSmsOption") &&
                !landing.optBoolean("hasAuthAppOption") &&
                !landing.optBoolean("hasGetStartedBtn") &&
                !landing.optBoolean("hasAddMethodBtn") &&
                !landing.optBoolean("onPasswordPrompt")

            if (onWrongAccountsCenter && now - lastNavRecoveryAt >= 3500L) {
                lastNavRecoveryAt = now
                direct2faNavRetries++
                recordLog("Landed on Accounts Center ($curUrlLower) instead of 2FA — navigating to $TWO_FACTOR_URL...")
                ensureNavigatedToAccountsCenter(TWO_FACTOR_URL, "2FA settings")
                val afterWrong = controller.getUrl().lowercase()
                if (afterWrong.contains("accountscenter.meta.com") && !afterWrong.contains("two_factor") && direct2faNavRetries >= 2) {
                    tryNavigateAccountsCenterTo2faViaUi()
                }
                clickedCard = false
                dom.interruptibleDelay(220L)
                continue
            }

            if (landing.optBoolean("onPasswordPrompt") && now - lastActionAt >= 450L) {
                lastActionAt = now
                dom.fillPasswordReactSafe(ctx.password, 2600L)
                dom.interruptibleDelay(180L)
                runCatching { dom.clickElement(listOf("Continue", "Next", "Submit", "Log in", "button[type=\"submit\"]"), 1800L) }
                recordLog("Submitted Accounts Center password confirmation.")
                dom.interruptibleDelay(350L)
                continue
            }
            if (landing.optBoolean("hasGetStartedBtn") && now - lastActionAt >= 400L) {
                lastActionAt = now
                runCatching { dom.clickElement(listOf("Get started", "Set up two-factor authentication"), 1800L) }
                recordLog("Clicked \"Get started\" on 2FA page.")
                dom.interruptibleDelay(350L)
                continue
            }
            if (landing.optBoolean("hasAddMethodBtn") && now - lastActionAt >= 400L) {
                lastActionAt = now
                runCatching { dom.clickElement(listOf("Add another method", "Add method"), 1800L) }
                recordLog("Clicked \"Add another method\" on 2FA page.")
                dom.interruptibleDelay(350L)
                continue
            }
            if (landing.optBoolean("onAccountPicker") && !clickedCard && now - lastActionAt >= 400L) {
                val res = dom.clickAccountsCenterAccountCard(ctx.displayName, ctx.username)
                if (res.optBoolean("ok")) {
                    clickedCard = true
                    lastActionAt = now
                    recordLog("Selected Meta account on 2FA page (\"${res.optString("label")}\").")
                    dom.interruptibleDelay(380L)
                    continue
                }
            }
            if (landing.optBoolean("hasContinueBtn") && now - lastActionAt >= 550L) {
                lastActionAt = now
                runCatching { dom.clickElement(listOf("Continue", "Next"), 1600L) }
                recordLog("Clicked \"Continue\" on 2FA landing screen.")
                dom.interruptibleDelay(350L)
                continue
            }
            dom.interruptibleDelay(250L)
        }
        throw IllegalStateException("2FA method selection screen did not load")
    }

    private suspend fun stepClickSmsWhatsapp() {
        val targets = listOf("Text message (SMS) or WhatsApp", "SMS or WhatsApp", "Text message (SMS)", "Text message or WhatsApp", "SMS")
        val hit = dom.waitForElement(targets, 14_000L)
            ?: throw IllegalStateException("Option not found: SMS or WhatsApp")
        dom.clickElement(listOf(hit))
        dom.interruptibleDelay(180L)
        recordLog("Selected \"$hit\".")
    }

    private suspend fun stepClickContinue2fa(ctx: TabContext) {
        if (dom.waitForElement(PHONE_SELECTORS, 250L, autoScroll = false) != null) return
        dom.waitForElement(listOf("Continue", "Next", "button[type=\"submit\"]"), 12_000L)
            ?: throw IllegalStateException("\"Continue\" button not found on 2FA method screen")
        dom.clickElement(listOf("Continue", "Next", "button[type=\"submit\"]"))
        val deadline = System.currentTimeMillis() + 14_000L
        var handledPwPrompt = false
        while (System.currentTimeMillis() < deadline) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            if (dom.waitForElement(PHONE_SELECTORS, 180L, autoScroll = false) != null) {
                recordLog("2FA phone number screen loaded.")
                return
            }
            if (!handledPwPrompt && dom.fillPasswordReactSafe(ctx.password, 180L)) {
                handledPwPrompt = true
                runCatching { dom.clickElement(listOf("Continue", "Next", "Submit", "button[type=\"submit\"]"), 1600L) }
                recordLog("Confirmed password after 2FA method selection.")
            }
            dom.interruptibleDelay(180L)
        }
        throw IllegalStateException("Phone number entry screen did not load")
    }

    private suspend fun ensureCountrySelected(country: Country2Fa, stageLabel: String): DomActionHelper.CountryPickResult {
        var last = DomActionHelper.CountryPickResult(hasPicker = false, selected = false, verified = false)
        for (attempt in 1..3) {
            last = runCatching { dom.selectPhoneCountry(country) }
                .getOrDefault(DomActionHelper.CountryPickResult(hasPicker = false, selected = false, verified = false))
            if (last.selected && last.verified) {
                recordLog("$stageLabel country verified: ${country.displayName} (${country.dialCode}) [${last.currentLabel.ifBlank { last.mode }}]")
                return last
            }
            if (last.selected && runCatching { dom.isPhoneCountrySelected(country) }.getOrDefault(false)) {
                recordLog("$stageLabel country matched after pick: ${country.displayName} (${country.dialCode})")
                return last.copy(verified = true)
            }
            if (attempt < 3) {
                recordLog("$stageLabel country check attempt $attempt/3 for ${country.code} ${country.dialCode} (picker=${last.hasPicker}, cur=\"${last.currentLabel}\") — retrying...")
                dom.interruptibleDelay(320L * attempt)
            }
        }
        return last
    }

    private suspend fun stepFillPhone2fa(ctx: TabContext) {
        val country = countryProvider()
        ctx.country = country
        val national = ctx.phone2faNational.ifBlank { PhoneAndIdentityGenerator.generatePhoneNumberForCountry(country) }
        var sel = dom.waitForElement(PHONE_SELECTORS, 14_000L)
            ?: throw IllegalStateException("2FA phone input field not found")
        val countryRes = ensureCountrySelected(country, "2FA")
        val hasPicker = countryRes.hasPicker
        if (hasPicker && !countryRes.verified) {
            throw IllegalStateException("Country picker did not switch to ${country.displayName} (${country.dialCode})")
        }
        if (hasPicker) {
            dom.interruptibleDelay(200L)
            sel = dom.waitForElement(PHONE_SELECTORS, 2500L, autoScroll = false) ?: sel
        }
        val phoneToFill = if (hasPicker) national else "${country.dialCode}$national"
        val canonical = "${country.dialCode}$national"
        ctx.phone2fa = canonical
        ctx.phone2faNational = national
        ctx.phone2faCountry = country
        _state.update { it.copy(phone2fa = canonical) }

        dom.fillInput(sel, phoneToFill, matchDigitsOnly = true)
        dom.interruptibleDelay(180L)
        recordLog("Entered 2FA phone (${country.code} ${country.dialCode}, picker=$hasPicker, verified=${countryRes.verified}): $phoneToFill")

        val initialUrl = controller.getUrl()
        val nextTargets = listOf("Next", "Continue", "button[type=\"submit\"]")
        dom.waitForElement(nextTargets, 12_000L)
            ?: throw IllegalStateException("\"Next\" / \"Continue\" button not found on 2FA phone screen")
        dom.clickElement(nextTargets)

        val confirmTargets = listOf(
            "Enter confirmation code", "Enter the 6-digit code", "Enter the code",
            "Confirmation code", "Check your messages", "We sent a code",
            "input[autocomplete=\"one-time-code\"]", "input[name*=\"code\" i]",
        )
        val deadline = System.currentTimeMillis() + 14_000L
        while (System.currentTimeMillis() < deadline) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            val subState = dom.getContactPhoneSubmitState(initialUrl)
            if (subState.optBoolean("hasError")) {
                throw IllegalStateException("2FA phone error: ${subState.optString("errorText")}")
            }
            val hasTelInput = subState.optBoolean("hasTelInput")
            if (subState.optBoolean("onConfirmScreen") ||
                (!hasTelInput && !subState.optBoolean("isLoading") && subState.optBoolean("urlChanged"))
            ) {
                return
            }
            if (!hasTelInput && dom.waitForElement(confirmTargets, 150L, autoScroll = false) != null) {
                return
            }
            dom.interruptibleDelay(180L)
        }
        throw IllegalStateException("2FA confirmation screen did not appear after clicking Next")
    }

    private suspend fun stepNext2fa() {
        dom.interruptibleDelay(180L)
        val hit = dom.waitForElement(listOf("Continue", "Next", "Done"), 450L, autoScroll = false)
        if (hit != null) {
            runCatching { dom.clickElement(listOf(hit)) }
            dom.interruptibleDelay(200L)
            recordLog("Confirmed 2FA SMS screen (\"$hit\").")
        }
    }

    private suspend fun stepOpenContactPoints() {
        recordLog("Opening $CONTACT_POINTS_URL ...")
        val landedUrl = ensureNavigatedToAccountsCenter(CONTACT_POINTS_URL, "Contact Points")
        recordLog("Loaded Contact Points ($landedUrl).")
    }

    private suspend fun resolveContactMobileIntermediates(ctx: TabContext): Boolean {
        if (dom.fillPasswordReactSafe(ctx.password, 160L)) {
            runCatching { dom.clickElement(listOf("Continue", "Next", "Submit", "button[type=\"submit\"]"), 1600L) }
            recordLog("Confirmed password during Add mobile number flow.")
            dom.interruptibleDelay(320L)
            return true
        }
        val chooseAcct = dom.waitForElement(
            listOf("[role=\"checkbox\"]", "input[type=\"checkbox\"]", "Choose accounts", "Select accounts"),
            timeoutMs = 140L,
            autoScroll = false,
        )
        if (chooseAcct != null) {
            dom.selectFirstUncheckedAccountCheckbox()
            dom.interruptibleDelay(150L)
            runCatching { dom.clickElement(listOf("Next", "Continue", "button[type=\"submit\"]"), 1500L) }
            recordLog("Selected account checkbox for Contact Point.")
            dom.interruptibleDelay(320L)
            return true
        }
        return false
    }

    private suspend fun isContactPhoneAlreadyListed(ctx: TabContext): Boolean {
        if (ctx.contactPhoneAdded) return true
        val digits = ctx.phone2faNational.ifBlank { ctx.phone2fa }.filter { it.isDigit() }
        if (digits.length < 7) return false
        val onPage = dom.hasPhoneOnPage(digits)
        if (onPage) {
            ctx.contactPhoneAdded = true
            recordLog("Contact phone (${ctx.phone2fa}) already listed — proceeding to Authenticator 2FA!")
        }
        return onPage
    }

    private suspend fun stepClickAddContact(ctx: TabContext) {
        if (isContactPhoneAlreadyListed(ctx)) return
        val sheetOrPhoneTargets = PHONE_SELECTORS + listOf(
            "Add mobile number", "Add a mobile number", "Mobile number", "Mobile Number",
            "Add email address", "Add email",
        )
        if (dom.waitForElement(sheetOrPhoneTargets, 220L, autoScroll = false) != null) return

        val targets = listOf(
            "Add new contact info", "Add new contact", "Add a new contact",
            "Add Contact", "Add contact", "Add number", "Add a number",
            "Add mobile number", "Add phone number", "Add phone number or email",
        )
        val matched = dom.waitForElement(targets, 14_000L)
            ?: throw IllegalStateException("Button not found: \"Add new contact info\"")
        if (isContactPhoneAlreadyListed(ctx)) return

        for (clickTry in 0 until 4) {
            runCatching { dom.clickElement(listOf(matched) + targets, 2200L) }
            val appeared = dom.waitForElement(
                sheetOrPhoneTargets,
                if (clickTry < 3) 1400L else 10_000L,
            )
            if (appeared != null) {
                recordLog("Clicked \"$matched\".")
                return
            }
            dom.interruptibleDelay(220L)
        }
        throw IllegalStateException("\"Add mobile number\" option did not appear after clicking Add new contact info")
    }

    private suspend fun stepClickAddMobile(ctx: TabContext) {
        if (ctx.contactPhoneAdded || isContactPhoneAlreadyListed(ctx)) return
        if (dom.waitForElement(PHONE_SELECTORS, 220L, autoScroll = false) != null) return

        val addContactTargets = listOf("Add new contact info", "Add new contact", "Add a new contact", "Add Contact")
        val mobileTargets = listOf(
            "Add mobile number", "Add a mobile number", "Mobile Number", "Mobile number",
            "Add number", "Add a number", "Add phone number", "Add phone",
        )

        for (clickTry in 0 until 5) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            if (dom.waitForElement(PHONE_SELECTORS, 180L, autoScroll = false) != null) return

            var mobOpt = dom.waitForElement(mobileTargets, 550L, autoScroll = false)
            if (mobOpt == null) {
                val addHit = dom.waitForElement(addContactTargets, 1100L)
                if (addHit != null) {
                    runCatching { dom.clickElement(listOf(addHit) + addContactTargets, 1800L) }
                    dom.interruptibleDelay(320L)
                }
                mobOpt = dom.waitForElement(mobileTargets, 12_000L)
                    ?: throw IllegalStateException("Option not found: \"Add mobile number\"")
            }

            runCatching { dom.clickElement(listOf(mobOpt) + mobileTargets, 2000L) }
            val appeared = dom.waitForElement(
                PHONE_SELECTORS + listOf("Enter mobile number", "Enter a mobile number"),
                if (clickTry < 4) 1400L else 10_000L,
            )
            if (appeared != null && dom.waitForElement(PHONE_SELECTORS, 800L, autoScroll = false) != null) {
                recordLog("Selected \"$mobOpt\".")
                return
            }
            resolveContactMobileIntermediates(ctx)
            dom.interruptibleDelay(220L)
        }
        throw IllegalStateException("Mobile number input screen did not appear")
    }

    private suspend fun stepFillPhoneContact(ctx: TabContext) {
        if (ctx.contactPhoneAdded || isContactPhoneAlreadyListed(ctx)) return
        val country = ctx.phone2faCountry
        val national = ctx.phone2faNational.ifBlank { ctx.phone2fa }
        if (national.isBlank()) throw IllegalStateException("No 2FA phone saved for Contact Points")

        val findDeadline = System.currentTimeMillis() + 16_000L
        var matchedTarget: String? = null
        var lastRecoveryAt = 0L
        while (System.currentTimeMillis() < findDeadline) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            if (isContactPhoneAlreadyListed(ctx)) return
            matchedTarget = dom.waitForElement(PHONE_SELECTORS, 180L, autoScroll = false)
            if (matchedTarget != null) break

            val now = System.currentTimeMillis()
            if (now - lastRecoveryAt >= 500L) {
                lastRecoveryAt = now
                val mobOpt = dom.waitForElement(listOf("Add mobile number", "Add a mobile number", "Mobile Number", "Mobile number", "Add number"), 160L, autoScroll = false)
                if (mobOpt != null) {
                    runCatching { dom.clickElement(listOf(mobOpt, "Add mobile number"), 1600L) }
                    dom.interruptibleDelay(320L)
                    continue
                }
                val addOpt = dom.waitForElement(listOf("Add new contact info", "Add new contact", "Add Contact"), 160L, autoScroll = false)
                if (addOpt != null) {
                    runCatching { dom.clickElement(listOf(addOpt, "Add new contact info"), 1600L) }
                    dom.interruptibleDelay(320L)
                    continue
                }
                if (resolveContactMobileIntermediates(ctx)) continue
                val curUrl = controller.getUrl()
                if (AccountsCenterRoutes.isWrongAccountsCenterPageForTarget(curUrl, CONTACT_POINTS_URL)) {
                    ensureNavigatedToAccountsCenter(CONTACT_POINTS_URL, "Contact Points")
                    dom.interruptibleDelay(320L)
                    continue
                }
            }
            dom.interruptibleDelay(200L)
        }
        val sel = matchedTarget ?: throw IllegalStateException("Contact Point phone input not found")

        val countryRes = ensureCountrySelected(country, "Contact Points")
        val hasPicker = countryRes.hasPicker
        if (hasPicker && !countryRes.verified) {
            throw IllegalStateException("Contact Points country picker did not switch to ${country.displayName} (${country.dialCode})")
        }
        val fillVal = if (hasPicker) national else "${country.dialCode}$national"
        val combinedSel = PHONE_SELECTORS.joinToString(", ")

        val filled = runCatching {
            dom.fillInput("$sel, $combinedSel", fillVal, matchDigitsOnly = true)
        }.isSuccess
        if (!filled) {
            val okNear = dom.fillInputNearLabel("Enter mobile number", "$combinedSel, input[type=\"text\"]", fillVal)
            if (!okNear) throw IllegalStateException("Could not fill Contact Point phone input")
        }
        dom.interruptibleDelay(220L)

        val initialUrl = controller.getUrl()
        val saveTargets = listOf("Next", "Save", "Continue", "button[type=\"submit\"]")
        dom.waitForElement(saveTargets, 12_000L)
            ?: throw IllegalStateException("\"Next\" / \"Save\" button not found on Contact Point phone screen")
        dom.clickElement(saveTargets)
        recordLog("Submitted Contact Point phone (${country.code}): $fillVal")

        val deadline = System.currentTimeMillis() + 20_000L
        var lastClickAt = System.currentTimeMillis()
        var retriedSave = false
        var homeStableCount = 0
        var urlMovedStableCount = 0
        while (System.currentTimeMillis() < deadline) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            if (isContactPhoneAlreadyListed(ctx)) return
            val st = dom.getContactPhoneSubmitState(initialUrl)
            if (st.optBoolean("onConfirmScreen") || st.optBoolean("movedOff") || st.optBoolean("returnedToContactInfo")) {
                ctx.contactPhoneAdded = true
                recordLog("Contact Point phone saved.")
                return
            }
            if (st.optBoolean("hasError")) {
                homeStableCount = 0
                urlMovedStableCount = 0
                val errText = st.optString("errorText")
                if (errText.contains("already", ignoreCase = true) || isContactPhoneAlreadyListed(ctx)) {
                    ctx.contactPhoneAdded = true
                    recordLog("Contact phone already associated — continuing to Authenticator 2FA.")
                    return
                }
                throw IllegalStateException("Contact phone error: $errText")
            }
            val hasTelInput = st.optBoolean("hasTelInput")
            val isLoading = st.optBoolean("isLoading")
            if (!hasTelInput && !isLoading && st.optBoolean("onAccountsCenterHome")) {
                homeStableCount += 1
                if (homeStableCount >= 2) {
                    ctx.contactPhoneAdded = true
                    recordLog("Redirected to Accounts Center Home after phone submit — continuing immediately.")
                    return
                }
            } else {
                homeStableCount = 0
            }
            val curUrl = st.optString("url")
            if (!hasTelInput && !isLoading && st.optBoolean("urlChanged") &&
                curUrl.contains("accountscenter.meta.com", ignoreCase = true)
            ) {
                urlMovedStableCount += 1
                if (urlMovedStableCount >= 3) {
                    ctx.contactPhoneAdded = true
                    recordLog("Moved to Accounts Center after phone submit — continuing immediately.")
                    return
                }
            } else {
                urlMovedStableCount = 0
            }
            if (!isLoading && !retriedSave &&
                System.currentTimeMillis() - lastClickAt >= 3000L &&
                hasTelInput && st.optBoolean("hasEnabledNextBtn")
            ) {
                retriedSave = true
                lastClickAt = System.currentTimeMillis()
                runCatching { dom.clickElement(saveTargets, 1600L) }
            }
            dom.interruptibleDelay(220L)
        }
        throw IllegalStateException("Timed out waiting for Contact Point phone save confirmation")
    }

    private suspend fun stepOpen2faAuthUrl() {
        recordLog("Re-opening $TWO_FACTOR_URL for Authenticator App setup...")
        ensureNavigatedToAccountsCenter(TWO_FACTOR_URL, "Authenticator 2FA")
    }

    private suspend fun stepSetup2faAuthenticator(ctx: TabContext) {
        val authTargets = listOf("Authentication app", "Authenticator app", "Authentication App", "Google Authenticator")

        // Ensure we reach the 2FA method selection screen even if Accounts Center redirects to Home
        for (navTry in 0 until 8) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            val curUrlLower = controller.getUrl().lowercase()
            val landing = dom.get2faLandingState()
            val onWrongAccountsCenter = curUrlLower.contains("accountscenter.meta.com") &&
                !curUrlLower.contains("two_factor") &&
                !landing.optBoolean("isLoading") &&
                !landing.optBoolean("hasAuthAppOption") &&
                !landing.optBoolean("hasGetStartedBtn") &&
                !landing.optBoolean("hasAddMethodBtn") &&
                !landing.optBoolean("onPasswordPrompt")

            if (!AccountsCenterRoutes.isAccountsCenterOrMetaFlowUrl(curUrlLower) || onWrongAccountsCenter) {
                if (controller.isLoadingUrlMatching("two_factor") ||
                    controller.isLoadingUrlMatching("auth.meta.com")
                ) {
                    dom.interruptibleDelay(280L)
                    continue
                }
                ensureNavigatedToAccountsCenter(TWO_FACTOR_URL, "Authenticator 2FA")
                dom.interruptibleDelay(220L)
                continue
            }
            if (landing.optBoolean("hasAuthAppOption") || dom.waitForElement(authTargets, 220L, autoScroll = false) != null) {
                break
            }
            if (landing.optBoolean("onPasswordPrompt")) {
                dom.fillPasswordReactSafe(ctx.password, 2500L)
                dom.interruptibleDelay(180L)
                runCatching { dom.clickElement(listOf("Continue", "Next", "Submit", "button[type=\"submit\"]"), 1800L) }
                dom.interruptibleDelay(380L)
                continue
            }
            if (landing.optBoolean("hasAddMethodBtn")) {
                runCatching { dom.clickElement(listOf("Add another method", "Add method"), 1800L) }
                dom.interruptibleDelay(350L)
                continue
            }
            if (landing.optBoolean("hasGetStartedBtn")) {
                runCatching { dom.clickElement(listOf("Get started"), 1800L) }
                dom.interruptibleDelay(350L)
                continue
            }
            if (landing.optBoolean("onAccountPicker")) {
                val card = dom.clickAccountsCenterAccountCard(ctx.displayName, ctx.username)
                if (card.optBoolean("ok")) {
                    dom.interruptibleDelay(400L)
                    continue
                }
            }
            val gateway = dom.waitForElement(listOf("Add another method", "Add method", "Get started", "Continue"), 450L, autoScroll = false)
            if (gateway != null) {
                runCatching { dom.clickElement(listOf(gateway), 1500L) }
            }
            dom.interruptibleDelay(300L)
        }

        var secretKey = ""
        for (copyAttempt in 0 until 3) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            val authOption = dom.waitForElement(authTargets, 14_000L)
                ?: throw IllegalStateException("Authentication app option not found")
            runCatching { dom.clickElement(listOf(authOption) + authTargets, 2000L) }
            dom.interruptibleDelay(280L)

            val preState = dom.get2faSetupScreenState()
            if (!preState.optBoolean("onInstructionsScreen")) {
                val cont = dom.waitForElement(listOf("Continue", "Next"), 600L, autoScroll = false)
                if (cont != null) {
                    runCatching { dom.clickElement(listOf("Continue", "Next"), 1500L) }
                    dom.interruptibleDelay(380L)
                }
            }

            val keyDeadline = System.currentTimeMillis() + 14_000L
            var nonLoadingMissStart = 0L
            while (System.currentTimeMillis() < keyDeadline) {
                if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
                val setupSt = dom.get2faSetupScreenState()
                if (setupSt.optBoolean("hasError")) break
                if (setupSt.optBoolean("isKeyLoading") && !setupSt.optBoolean("hasCopyKeyBtn")) {
                    nonLoadingMissStart = 0L
                    dom.interruptibleDelay(260L)
                    continue
                }
                val extracted = dom.extract2faSecretKey()
                if (!extracted.isNullOrBlank()) {
                    secretKey = extracted
                    break
                }
                if (nonLoadingMissStart == 0L) nonLoadingMissStart = System.currentTimeMillis()
                else if (System.currentTimeMillis() - nonLoadingMissStart >= 1800L) break
                dom.interruptibleDelay(250L)
            }
            if (secretKey.isNotBlank()) break

            recordLog("2FA key copy attempt ${copyAttempt + 1}/3 failed — retrying...")
            val backBtn = dom.waitForElement(listOf("Back", "button[aria-label*=\"Back\" i]", "[role=\"button\"][aria-label*=\"Back\" i]"), 800L)
            if (backBtn != null) {
                runCatching { dom.clickElement(listOf(backBtn), 1500L) }
            } else {
                ensureNavigatedToAccountsCenter(TWO_FACTOR_URL, "Authenticator 2FA")
            }
            dom.interruptibleDelay(300L)
        }

        if (secretKey.isBlank()) throw IllegalStateException("Failed to extract 2FA Secret Key")
        ctx.twoFaKey = secretKey
        _state.update { it.copy(twoFaKey = secretKey) }
        recordLog("Extracted 2FA Secret Key (${secretKey.take(6)}...).")

        val nextOrSetup = dom.waitForElement(listOf("Enter code", "Setup", "Set up", "Next", "Continue"), 2500L)
        if (nextOrSetup != null) {
            runCatching { dom.clickElement(listOf("Enter code", "Setup", "Set up", "Next", "Continue"), 1800L) }
            dom.interruptibleDelay(260L)
        }

        val connectTargets = listOf(
            "Connect device", "Name this device", "Name your device", "Device name",
            "input[name*=\"device\" i]", "input[placeholder*=\"device\" i]",
        )
        val codeTargets = listOf(
            "Get your code", "Enter the 6-digit code", "Enter confirmation code",
            "input[autocomplete=\"one-time-code\"]", "input[name*=\"code\" i]",
            "input[maxlength=\"6\"]", "input[maxlength=\"1\"]", "input[inputmode=\"numeric\"]",
        )
        val combinedHit = dom.waitForElement(connectTargets + codeTargets, 14_000L)
            ?: throw IllegalStateException("\"Connect device\" or 6-digit OTP screen did not appear")

        if (connectTargets.contains(combinedHit)) {
            val deviceSel = "input[placeholder*=\"name\" i], input[aria-label*=\"name\" i], input[name*=\"device\" i], input[type=\"text\"]"
            for (devTry in 0 until 3) {
                runCatching { dom.fillInput(deviceSel, "ojantha", maxAttempts = 3) }
                dom.interruptibleDelay(180L)
                runCatching { dom.clickElement(listOf("Next", "Continue", "Get your code", "button[type=\"submit\"]"), 2000L) }
                if (dom.waitForElement(codeTargets, if (devTry < 2) 2200L else 12_000L) != null) break
            }
        }

        val codeInputSel = listOf(
            "input[autocomplete=\"one-time-code\"]", "input[name*=\"code\" i]",
            "input[placeholder*=\"code\" i]", "input[maxlength=\"6\"]",
            "input[maxlength=\"1\"]", "input[inputmode=\"numeric\"]",
        )
        if (dom.waitForElement(codeInputSel, 220L, autoScroll = false) == null) {
            runCatching { dom.clickElement(listOf("Get your code", "Next", "Continue"), 1800L) }
            dom.waitForElement(codeInputSel, 12_000L)
                ?: throw IllegalStateException("6-digit Authenticator OTP input field did not appear")
        }

        val otpCode = TotpHelper.generateTotpCode(secretKey)
        recordLog("Generated 6-digit TOTP OTP: $otpCode")
        dom.fillOtpCode(otpCode)
        dom.interruptibleDelay(180L)
        dom.clickElement(listOf("Next", "Continue", "Confirm", "Verify", "button[type=\"submit\"]"))
        val doneReady = dom.waitForElement(
            listOf("Your two-factor authentication has been set up", "Two-factor authentication is on", "two-factor authentication has been set up", "Done"),
            16_000L,
        ) ?: throw IllegalStateException("Authenticator 2FA setup confirmation did not appear")
        recordLog("Authenticator setup confirmed (\"$doneReady\").")
        val doneBtn = dom.waitForElement(listOf("Done", "Finish", "Close", "OK"), 3500L)
        if (doneBtn != null) runCatching { dom.clickElement(listOf("Done", "Finish", "Close", "OK")) }
        recordLog("Authenticator 2FA enabled!")
    }

    private suspend fun stepOpenContactPointsDelete() {
        recordLog("Opening $CONTACT_POINTS_URL to delete email...")
        ensureNavigatedToAccountsCenter(CONTACT_POINTS_URL, "Contact Points delete")
    }

    private suspend fun stepDeleteContactEmail(ctx: TabContext) {
        val emails = listOf(ctx.email, ctx.initialGmail).filter { it.isNotBlank() }
        val successTargets = listOf(
            "Email address deleted", "Email deleted", "Removed email address",
            "Email address removed", "Your email address has been deleted",
        )
        val modalTargets = listOf("Delete email address?", "You'll no longer be able to use this email address")

        if (dom.waitForElement(successTargets, 220L, autoScroll = false) != null) return

        var alreadyInModal = dom.waitForElement(modalTargets, 180L, autoScroll = false) != null
        if (!alreadyInModal) {
            val emailTargets = emails + listOf("button[aria-label*=\"@\" i]", "[role=\"button\"][aria-label*=\"@\" i]", "a[href*=\"email\" i]", "@")
            val row = dom.waitForElement(emailTargets, 14_000L)
            if (row == null) {
                if (dom.waitForElement(successTargets, 300L, autoScroll = false) != null) return
                alreadyInModal = dom.waitForElement(modalTargets, 180L, autoScroll = false) != null
                if (!alreadyInModal) throw IllegalStateException("Email entry not found on Contact Points")
            } else {
                dom.clickElement(emails + listOf(row))
                dom.interruptibleDelay(280L)
                if (dom.waitForElement(modalTargets, 260L, autoScroll = false) == null) {
                    val deleteTargets = listOf("Delete email", "Delete Email", "Delete email address", "Remove email", "Remove", "Delete")
                    val deleteBtn = dom.waitForElement(deleteTargets, 12_000L)
                        ?: throw IllegalStateException("\"Delete Email\" / \"Remove\" button not found")
                    val preRes = dom.clickDeleteEmailConfirm(allowPre = true)
                    if (!preRes.optBoolean("clicked")) {
                        runCatching { dom.clickElement(listOf(deleteBtn) + deleteTargets) }
                    }
                    dom.interruptibleDelay(280L)
                }
            }
        }

        val deadline = System.currentTimeMillis() + 18_000L
        var lastActionAt = 0L
        var submittedDelete = false
        while (System.currentTimeMillis() < deadline) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            val hit = dom.waitForElement(successTargets, 180L, autoScroll = false)
            if (hit != null) {
                recordLog("Deleted contact email (\"$hit\")!")
                return
            }
            val now = System.currentTimeMillis()
            if (now - lastActionAt >= 400L) {
                if (dom.waitForElement(listOf("input[type=\"password\"]"), 140L, autoScroll = false) != null &&
                    dom.fillPasswordReactSafe(ctx.password, 350L)
                ) {
                    lastActionAt = now
                    submittedDelete = true
                    runCatching { dom.clickElement(listOf("Continue", "Confirm", "Delete", "Remove", "Submit", "button[type=\"submit\"]"), 2200L) }
                    dom.interruptibleDelay(320L)
                    continue
                }
                val confirmRes = dom.clickDeleteEmailConfirm(allowPre = true)
                if (confirmRes.optBoolean("clicked")) {
                    lastActionAt = now
                    submittedDelete = true
                    recordLog("Clicked \"${confirmRes.optString("label")}\" to confirm email deletion.")
                    dom.interruptibleDelay(320L)
                    continue
                }
            }
            if (submittedDelete && dom.waitForElement(modalTargets, 120L, autoScroll = false) == null) {
                val stillHasEmail = emails.isNotEmpty() && dom.waitForElement(emails, 140L, autoScroll = false) != null
                val backOnAc = dom.waitForElement(listOf("Meta Security Checkup", "Add new contact info", "Add new contact"), 140L, autoScroll = false) != null
                if (backOnAc && !stillHasEmail) {
                    recordLog("Deleted email confirmed on Accounts Center!")
                    return
                }
            }
            dom.interruptibleDelay(220L)
        }
        throw IllegalStateException("Timed out waiting for \"Email address deleted\" confirmation")
    }

    private suspend fun stepSaveCredentials(ctx: TabContext) {
        if (ctx.phone2fa.isBlank() || ctx.twoFaKey.isBlank()) {
            throw IllegalStateException("Cannot save Vault record: phone or 2FA key missing")
        }
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
        val dob = ctx.dob ?: DobData()
        val entity = VaultAccountEntity(
            dedupKey = "${ctx.phone2fa}|${ctx.twoFaKey}",
            phone = ctx.phone2fa,
            password = ctx.password,
            twoFaKey = ctx.twoFaKey,
            initialGmail = ctx.initialGmail,
            email = ctx.email,
            username = ctx.username,
            dobMonth = dob.month,
            dobDay = dob.day,
            dobYear = dob.year,
            country = ctx.phone2faCountry.code,
            tabLabel = tabLabel,
            createdAt = iso,
        )
        onAccountSaved(entity)
        _state.update { it.copy(status = TabRunStatus.Saved) }
        recordLog("Vault Saved: ${entity.phone} | 2FA: ${entity.twoFaKey.take(10)}...")
    }

    private suspend fun stepClearAndNext(ctx: TabContext) {
        controller.wipeSession()
        mailClient.resetSession()
        _state.update { it.copy(taskCount = it.taskCount + 1, status = TabRunStatus.Cooldown) }
        recordLog("Cycle #${_state.value.taskCount} completed — wiped isolated session.")
        interruptibleSleep(PhoneAndIdentityGenerator.randomInt(60, 120).toLong(), ctx.token, "Cooling down")
    }

    companion object {
        private const val MAX_STEP_RETRIES = 2
        private const val MAX_PASSWORD_HIDE_RESETS = 3
        private const val META_AI_URL = "https://www.meta.ai/"
        private const val TWO_FACTOR_URL = "https://accountscenter.meta.com/password_and_security/two_factor"
        private const val CONTACT_POINTS_URL = "https://accountscenter.meta.com/youraccount/contact_points/"

        private val EMAIL_SELECTORS = listOf(
            "input[aria-label*=\"mobile number or email\" i]",
            "input[placeholder*=\"mobile number or email\" i]",
            "input[type=\"email\"]",
            "input[name=\"email\"]",
            "input[autocomplete=\"email\"]",
            "input[type=\"text\"]",
        )

        private val PHONE_SELECTORS = listOf(
            "input[type=\"tel\"]",
            "input[name*=\"phone\" i]",
            "input[name*=\"mobile\" i]",
            "input[autocomplete=\"tel\"]",
            "input[inputmode=\"tel\"]",
            "input[inputmode=\"numeric\"]",
        )

        private val CODE_SCREEN_TARGETS = listOf(
            "Enter your code to sign up", "Enter your code", "Enter confirmation code",
            "Enter the confirmation code", "Enter the 6-digit code", "Check your email",
            "Edit mobile number or email", "input[autocomplete=\"one-time-code\"]",
            "input[maxlength=\"6\"]", "input[name*=\"code\" i]",
        )

        private val DETAILS_OR_CONFIRM_TARGETS = listOf(
            "Edit your Meta AI details", "input[name*=\"username\" i]",
            "input[aria-label*=\"Username\" i]", "Confirm Your account", "Confirm your account",
        )

        private val META_HOME_TARGETS = listOf(
            "Where should we start?",
            "What can I do for you?",
            "Connect your apps to Meta AI",
            "textarea[placeholder*=\"Ask Meta AI\" i]",
            "input[placeholder*=\"Ask Meta AI\" i]",
        )
    }
}
