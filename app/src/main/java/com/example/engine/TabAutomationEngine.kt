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
 * PriyoMailClient (private CookieJar), its own IsolatedWebViewController
 * (separate Chromium profile when MULTI_PROFILE is supported), and its own
 * independent TabContext & logs.
 */
class TabAutomationEngine(
    val tabIndex: Int,
    val tabLabel: String,
    private val scope: CoroutineScope,
    val controller: IsolatedWebViewController,
    private val mailClient: PriyoMailClient,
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
            recordLog("Wiped isolated browser cookies, storage, and Priyo Mail session.")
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
        Regex("rate limit|429|temporarily blocked|too many requests|action blocked", RegexOption.IGNORE_CASE)
            .containsMatchIn(msg)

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
                    isRateLimitError(msg)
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
            "click_add_contact" -> stepClickAddContact()
            "click_add_mobile" -> stepClickAddMobile()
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
            _state.update { it.copy(tempMail = ctx.email) }
            recordLog("Generated isolated Priyo Mail: ${ctx.email}")
        }
        ctx.preMetaMailIds.addAll(mailClient.getInboxMailIds(ctx.email))
        ensureEmailSeated(ctx.email)
        dom.clickElement(listOf("Continue", "Next", "Save", "Send code", "button[type=\"submit\"]"))
        dom.waitForElement(CODE_SCREEN_TARGETS, 5500L)
        recordLog("Switched to Priyo Mail (${ctx.email}) — waiting for OTP...")
    }

    private suspend fun stepFillMetaCode(ctx: TabContext) {
        val pre = dom.getMuseVerificationState()
        if (pre.optBoolean("onMetaHome") || pre.optBoolean("onHumanVerification") || pre.optBoolean("onSelfieUpload")) return

        for (otpAttempt in 1..3) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            val cur = dom.getMuseVerificationState()
            if (cur.optBoolean("onMetaHome") || cur.optBoolean("onHumanVerification") || cur.optBoolean("onSelfieUpload")) return

            var code = if (otpAttempt == 1) ctx.metaOtpCode else ""
            if (code.isBlank() || code in ctx.triedMetaCodes) {
                recordLog("Polling Priyo Mail for OTP (${ctx.email}) [attempt $otpAttempt/3]...")
                code = mailClient.waitForCode(
                    email = ctx.email,
                    timeoutMs = 120_000L,
                    excludeIds = ctx.preMetaMailIds + ctx.metaMailExcludeIds,
                    excludeCodes = ctx.triedMetaCodes,
                    shouldAbort = { !isRunningFlag || runToken != ctx.token },
                ) ?: throw IllegalStateException("Meta OTP not received within 120s")
                ctx.metaOtpCode = code
                recordLog("Received Meta OTP: $code")
            }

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
            val resend = dom.waitForElement(listOf("Resend code", "Resend", "Send new code"), 1500L)
            if (resend != null) runCatching { dom.clickElement(listOf(resend), 1800L) }
        }
        throw IllegalStateException("Meta OTP failed after 3 attempts")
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

    private suspend fun stepOpen2faUrl() {
        recordLog("Opening $TWO_FACTOR_URL ...")
        controller.loadUrl(TWO_FACTOR_URL)
        dom.waitForTabComplete(8000L, "accountscenter.meta.com")
    }

    private suspend fun stepClickGetStarted(ctx: TabContext) {
        val deadline = System.currentTimeMillis() + 16_000L
        var clickedCard = false
        while (System.currentTimeMillis() < deadline) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            val landing = dom.get2faLandingState()
            if (landing.optBoolean("hasSmsOption")) return
            if (landing.optBoolean("onPasswordPrompt")) {
                dom.fillPasswordReactSafe(ctx.password, 2200L)
                runCatching { dom.clickElement(listOf("Continue", "Next", "Submit", "Log in"), 1600L) }
                dom.interruptibleDelay(350L)
                continue
            }
            if (landing.optBoolean("hasGetStartedBtn")) {
                runCatching { dom.clickElement(listOf("Get started", "Set up two-factor authentication"), 1600L) }
                dom.interruptibleDelay(350L)
                continue
            }
            if (landing.optBoolean("hasAddMethodBtn")) {
                runCatching { dom.clickElement(listOf("Add another method", "Add method"), 1600L) }
                dom.interruptibleDelay(350L)
                continue
            }
            if (landing.optBoolean("onAccountPicker") && !clickedCard) {
                val res = dom.clickAccountsCenterAccountCard(ctx.displayName, ctx.username)
                if (res.optBoolean("ok")) clickedCard = true
                dom.interruptibleDelay(350L)
                continue
            }
            if (landing.optBoolean("hasContinueBtn")) {
                runCatching { dom.clickElement(listOf("Continue", "Next"), 1400L) }
            }
            dom.interruptibleDelay(250L)
        }
        throw IllegalStateException("2FA method selection screen did not load")
    }

    private suspend fun stepClickSmsWhatsapp() {
        val targets = listOf("Text message (SMS) or WhatsApp", "SMS or WhatsApp", "Text message (SMS)", "SMS")
        val hit = dom.waitForElement(targets, 11_000L)
            ?: throw IllegalStateException("Option not found: SMS or WhatsApp")
        dom.clickElement(listOf(hit))
        recordLog("Selected \"$hit\".")
    }

    private suspend fun stepClickContinue2fa(ctx: TabContext) {
        if (dom.waitForElement(PHONE_SELECTORS, 200L) != null) return
        dom.clickElement(listOf("Continue", "Next", "button[type=\"submit\"]"))
        val deadline = System.currentTimeMillis() + 11_000L
        while (System.currentTimeMillis() < deadline) {
            if (dom.waitForElement(PHONE_SELECTORS, 150L) != null) return
            if (dom.fillPasswordReactSafe(ctx.password, 150L)) {
                runCatching { dom.clickElement(listOf("Continue", "Next", "Submit"), 1500L) }
            }
            dom.interruptibleDelay(120L)
        }
        throw IllegalStateException("Phone number entry screen did not load")
    }

    private suspend fun stepFillPhone2fa(ctx: TabContext) {
        val country = countryProvider()
        ctx.country = country
        val national = ctx.phone2faNational.ifBlank { PhoneAndIdentityGenerator.generatePhoneNumberForCountry(country) }
        val sel = dom.waitForElement(PHONE_SELECTORS, 11_000L)
            ?: throw IllegalStateException("2FA phone input field not found")
        val hasPicker = runCatching { dom.selectPhoneCountry(country) }.getOrDefault(false)
        val phoneToFill = when {
            country == Country2Fa.BD -> national
            hasPicker -> national
            else -> "${country.dialCode}$national"
        }
        val canonical = if (country == Country2Fa.BD) national else "${country.dialCode}$national"
        ctx.phone2fa = canonical
        ctx.phone2faNational = national
        ctx.phone2faCountry = country
        _state.update { it.copy(phone2fa = canonical) }

        dom.fillInput(sel, phoneToFill, matchDigitsOnly = country != Country2Fa.BD)
        dom.clickElement(listOf("Next", "Continue", "button[type=\"submit\"]"))
        dom.waitForElement(listOf("Enter confirmation code", "Confirmation code", "Enter the 6-digit code", "We sent a code", "Continue", "Done"), 8000L)
        recordLog("Entered 2FA phone (${country.code}): $canonical")
    }

    private suspend fun stepNext2fa() {
        val hit = dom.waitForElement(listOf("Continue", "Next", "Done"), 400L)
        if (hit != null) runCatching { dom.clickElement(listOf(hit)) }
    }

    private suspend fun stepOpenContactPoints() {
        controller.loadUrl(CONTACT_POINTS_URL)
        dom.waitForTabComplete(8000L, "accountscenter.meta.com")
    }

    private suspend fun stepClickAddContact() {
        val targets = listOf("Add new contact info", "Add new contact", "Add Contact", "Add mobile number", "Add number")
        val hit = dom.waitForElement(targets, 11_000L)
            ?: throw IllegalStateException("Add new contact info button not found")
        dom.clickElement(listOf(hit) + targets)
        dom.waitForElement(PHONE_SELECTORS + listOf("Add mobile number", "Mobile number"), 8000L)
    }

    private suspend fun stepClickAddMobile() {
        if (dom.waitForElement(PHONE_SELECTORS, 200L) != null) return
        val targets = listOf("Add mobile number", "Add a mobile number", "Mobile Number", "Add number", "Add phone number")
        val hit = dom.waitForElement(targets, 11_000L)
            ?: throw IllegalStateException("Add mobile number option not found")
        dom.clickElement(listOf(hit) + targets)
        dom.waitForElement(PHONE_SELECTORS, 10_000L)
    }

    private suspend fun stepFillPhoneContact(ctx: TabContext) {
        val country = ctx.phone2faCountry
        val national = ctx.phone2faNational.ifBlank { ctx.phone2fa }
        if (national.isBlank()) throw IllegalStateException("No 2FA phone saved for Contact Points")
        val sel = dom.waitForElement(PHONE_SELECTORS, 11_000L)
            ?: throw IllegalStateException("Contact Point phone input not found")
        val hasPicker = runCatching { dom.selectPhoneCountry(country) }.getOrDefault(false)
        val fillVal = if (country == Country2Fa.BD || hasPicker) national else "${country.dialCode}$national"
        dom.fillInput(sel, fillVal, matchDigitsOnly = country != Country2Fa.BD)
        dom.clickElement(listOf("Next", "Save", "Continue", "button[type=\"submit\"]"))
        val deadline = System.currentTimeMillis() + 18_000L
        while (System.currentTimeMillis() < deadline) {
            val st = dom.getContactPhoneSubmitState()
            if (st.optBoolean("onConfirmScreen") || st.optBoolean("movedOff")) {
                recordLog("Contact Point phone saved.")
                return
            }
            if (st.optBoolean("hasError")) throw IllegalStateException("Contact phone error: ${st.optString("errorText")}")
            dom.interruptibleDelay(200L)
        }
    }

    private suspend fun stepOpen2faAuthUrl() {
        controller.loadUrl(TWO_FACTOR_URL)
        dom.waitForTabComplete(8000L, "accountscenter.meta.com")
    }

    private suspend fun stepSetup2faAuthenticator(ctx: TabContext) {
        val authTargets = listOf("Authentication app", "Authenticator app", "Google Authenticator")
        val authOption = dom.waitForElement(authTargets, 11_000L)
            ?: throw IllegalStateException("Authentication app option not found")
        dom.clickElement(listOf(authOption) + authTargets)

        var secretKey = ""
        val keyDeadline = System.currentTimeMillis() + 12_000L
        while (System.currentTimeMillis() < keyDeadline) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            val setupSt = dom.get2faSetupScreenState()
            if (!setupSt.optBoolean("isKeyLoading")) {
                val extracted = dom.extract2faSecretKey()
                if (!extracted.isNullOrBlank()) {
                    secretKey = extracted
                    break
                }
            }
            dom.interruptibleDelay(250L)
        }
        if (secretKey.isBlank()) throw IllegalStateException("Failed to extract 2FA Secret Key")
        ctx.twoFaKey = secretKey
        _state.update { it.copy(twoFaKey = secretKey) }
        recordLog("Extracted 2FA Secret Key (${secretKey.take(6)}...).")

        val nextOrSetup = dom.waitForElement(listOf("Enter code", "Setup", "Next", "Continue"), 2500L)
        if (nextOrSetup != null) runCatching { dom.clickElement(listOf(nextOrSetup)) }

        val deviceCheck = dom.waitForElement(listOf("Connect device", "Name this device", "input[name*=\"device\" i]"), 1200L)
        if (deviceCheck != null) {
            runCatching {
                dom.fillInput("input[type=\"text\"]", "META AUTO PRO")
                dom.clickElement(listOf("Next", "Continue", "Get your code"))
            }
        }

        val otpCode = TotpHelper.generateTotpCode(secretKey)
        recordLog("Generated 6-digit TOTP OTP: $otpCode")
        dom.fillOtpCode(otpCode)
        dom.clickElement(listOf("Next", "Continue", "Confirm", "Verify", "button[type=\"submit\"]"))
        dom.waitForElement(listOf("Your two-factor authentication has been set up", "Two-factor authentication is on", "Done"), 12_000L)
        val doneBtn = dom.waitForElement(listOf("Done", "Finish", "Close", "OK"), 3000L)
        if (doneBtn != null) runCatching { dom.clickElement(listOf(doneBtn)) }
        recordLog("Authenticator 2FA enabled!")
    }

    private suspend fun stepOpenContactPointsDelete() {
        controller.loadUrl(CONTACT_POINTS_URL)
        dom.waitForTabComplete(8000L, "accountscenter.meta.com")
    }

    private suspend fun stepDeleteContactEmail(ctx: TabContext) {
        val emails = listOf(ctx.email, ctx.initialGmail).filter { it.isNotBlank() }
        val successTargets = listOf("Email address deleted", "Email deleted", "Removed email address", "Email address removed")
        if (dom.waitForElement(successTargets, 250L) != null) return

        val row = dom.waitForElement(emails + listOf("button[aria-label*=\"@\" i]", "a[href*=\"email\" i]", "@"), 11_000L)
            ?: throw IllegalStateException("Email entry not found on Contact Points")
        dom.clickElement(emails + listOf(row))
        dom.interruptibleDelay(250L)
        dom.clickDeleteEmailConfirm(allowPre = true)

        val deadline = System.currentTimeMillis() + 16_000L
        while (System.currentTimeMillis() < deadline) {
            if (!isRunningFlag || runToken != ctx.token) throw IllegalStateException("Aborted")
            if (dom.waitForElement(successTargets, 200L) != null) {
                recordLog("Deleted contact email!")
                return
            }
            if (dom.fillPasswordReactSafe(ctx.password, 200L)) {
                runCatching { dom.clickElement(listOf("Continue", "Confirm", "Delete", "Remove", "Submit"), 1800L) }
            } else {
                dom.clickDeleteEmailConfirm(allowPre = true)
            }
            dom.interruptibleDelay(250L)
        }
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
            "What can I do for you?", "Connect your apps to Meta AI",
            "textarea[placeholder*=\"Ask Meta AI\" i]", "input[placeholder*=\"Ask Meta AI\" i]",
        )
    }
}
