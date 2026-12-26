package com.example.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Country2Fa(
    val code: String,
    val displayName: String,
    val dialCode: String,
    val searchTerm: String,
    val flag: String,
) {
    US("US", "United States", "+1", "United States", "🇺🇸"),
    CA("CA", "Canada", "+1", "Canada", "🇨🇦"),
    BD("BD", "Bangladesh", "+880", "Bangladesh", "🇧🇩"),
    JP("JP", "Japan", "+81", "Japan", "🇯🇵");

    val chipLabel: String get() = "$code $dialCode"

    companion object {
        fun normalize(code: String?): Country2Fa {
            val upper = code?.trim()?.uppercase(Locale.US) ?: "US"
            return entries.firstOrNull { it.code == upper } ?: US
        }
    }
}

enum class DockTab {
    Browser,
    Vault,
    Extensions,
}

enum class TabRunStatus {
    Ready,
    Running,
    WaitingCaptcha,
    UploadingSelfie,
    Cooldown,
    Saved,
    Error,
}

data class LogEntry(
    val id: Long,
    val tabLabel: String,
    val timestamp: String,
    val step: String,
    val message: String,
    val isError: Boolean = false,
) {
    companion object {
        fun formatNow(): String =
            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
    }
}

data class DobData(
    val month: Int = 6,
    val day: Int = 15,
    val year: Int = 1999,
)

data class TabUiState(
    val index: Int,
    val label: String,
    val status: TabRunStatus = TabRunStatus.Ready,
    val isRunning: Boolean = false,
    val currentStep: String = "idle",
    val stepIndex: Int = 0,
    val taskCount: Int = 0,
    val currentUrl: String = "",
    val initialGmail: String = "",
    val tempMail: String = "",
    val username: String = "",
    val phone2fa: String = "",
    val twoFaKey: String = "",
    val isMultiProfileIsolated: Boolean = false,
    val lastMessage: String = "Ready to automate",
    val logs: List<LogEntry> = emptyList(),
    val pageProgress: Int = 0,
    val isPageLoading: Boolean = false,
    val hasRenderedContent: Boolean = false,
)

data class SelfiePhotoState(
    val isCustom: Boolean = false,
    val filePath: String? = null,
    val version: Long = 0L,
    val sizeBytes: Long = 0L,
)

data class AppSettings(
    val password: String = "",
    val selectedCountry: Country2Fa = Country2Fa.US,
    val blockMedia: Boolean = true,
    val autoExportXlsx: Boolean = true,
    val desktopUserAgent: Boolean = false,
)

object AutomationSteps {
    val ALL: List<String> = listOf(
        "open_meta",
        "click_login",
        "click_mobile_option",
        "fill_random_gmail",
        "click_continue_meta",
        "fill_dob_password",
        "click_continue_meta2",
        "fill_username",
        "click_continue_meta3",
        "meta_otp_switch_tempmail",
        "fill_meta_code",
        "handle_verification_and_selfie",
        "meta_home_check",
        "open_2fa_url",
        "click_get_started",
        "click_sms_whatsapp",
        "click_continue_2fa",
        "fill_phone_2fa",
        "click_next_2fa",
        "open_contact_points",
        "click_add_contact",
        "click_add_mobile",
        "fill_phone_contact",
        "open_2fa_auth_url",
        "setup_2fa_authenticator",
        "open_contact_points_delete",
        "delete_contact_email",
        "save_credentials",
        "clear_and_next",
    )

    fun friendlyLabel(step: String): String = when {
        step == "idle" -> "Ready to automate"
        step == "starting" -> "Starting isolated browser..."
        step.contains("Cooldown", ignoreCase = true) -> step
        step.contains("human delay", ignoreCase = true) -> step
        step.contains("Restarting", ignoreCase = true) -> step
        step.contains("Reloading", ignoreCase = true) -> step
        step.contains("backoff", ignoreCase = true) -> step
        step.contains("Recovering", ignoreCase = true) -> step
        else -> when (step) {
            "open_meta" -> "Opening meta.ai"
            "click_login" -> "Clicking Log in"
            "click_mobile_option" -> "Selecting mobile / email"
            "fill_random_gmail" -> "Entering random Gmail"
            "click_continue_meta" -> "Submitting Gmail"
            "fill_dob_password" -> "Filling DOB & password"
            "click_continue_meta2" -> "Continuing signup"
            "fill_username" -> "Filling name & reading username"
            "click_continue_meta3" -> "Confirming account details"
            "meta_otp_switch_tempmail" -> "Switching to Priyo Mail"
            "fill_meta_code" -> "Waiting for Meta OTP"
            "handle_verification_and_selfie" -> "Captcha / Selfie check"
            "meta_home_check" -> "Verifying Meta AI Home"
            "open_2fa_url" -> "Opening 2FA settings"
            "click_get_started" -> "Starting 2FA setup"
            "click_sms_whatsapp" -> "Choosing SMS / WhatsApp"
            "click_continue_2fa" -> "Continuing 2FA SMS"
            "fill_phone_2fa" -> "Entering 2FA phone"
            "click_next_2fa" -> "Confirming 2FA SMS"
            "open_contact_points" -> "Opening Contact Points"
            "click_add_contact" -> "Adding contact info"
            "click_add_mobile" -> "Selecting mobile number"
            "fill_phone_contact" -> "Saving Contact phone"
            "open_2fa_auth_url" -> "Opening Authenticator 2FA"
            "setup_2fa_authenticator" -> "Setting up TOTP 2FA"
            "open_contact_points_delete" -> "Opening Contact cleanup"
            "delete_contact_email" -> "Deleting email address"
            "save_credentials" -> "Saving to Vault & XLSX"
            "clear_and_next" -> "Wiping tab for next cycle"
            else -> step
        }
    }
}
