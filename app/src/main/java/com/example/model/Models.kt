package com.example.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Country2Fa(
    val code: String,
    val displayName: String,
    val dialCode: String,
    val searchTerm: String = displayName,
    val flag: String = isoToFlag(code),
) {
    val chipLabel: String get() = "$code $dialCode"

    companion object {
        private fun isoToFlag(iso: String): String {
            val upper = iso.trim().uppercase(Locale.US)
            if (upper.length != 2 || !upper.all { it in 'A'..'Z' }) return "🌐"
            val first = 0x1F1E6 + (upper[0] - 'A')
            val second = 0x1F1E6 + (upper[1] - 'A')
            return String(Character.toChars(first)) + String(Character.toChars(second))
        }

        val US = Country2Fa("US", "United States", "+1", "United States", "🇺🇸")
        val CA = Country2Fa("CA", "Canada", "+1", "Canada", "🇨🇦")
        val BD = Country2Fa("BD", "Bangladesh", "+880", "Bangladesh", "🇧🇩")
        val JP = Country2Fa("JP", "Japan", "+81", "Japan", "🇯🇵")

        val QUICK_DEFAULTS: List<Country2Fa> = listOf(US, CA, BD, JP)

        /**
         * Complete global country list (ISO 3166-1 alpha-2 + ITU-T dial codes).
         */
        val entries: List<Country2Fa> = listOf(
            US, CA, BD, JP,
            Country2Fa("AF", "Afghanistan", "+93"),
            Country2Fa("AL", "Albania", "+355"),
            Country2Fa("DZ", "Algeria", "+213"),
            Country2Fa("AS", "American Samoa", "+1684"),
            Country2Fa("AD", "Andorra", "+376"),
            Country2Fa("AO", "Angola", "+244"),
            Country2Fa("AI", "Anguilla", "+1264"),
            Country2Fa("AG", "Antigua and Barbuda", "+1268"),
            Country2Fa("AR", "Argentina", "+54"),
            Country2Fa("AM", "Armenia", "+374"),
            Country2Fa("AW", "Aruba", "+297"),
            Country2Fa("AU", "Australia", "+61"),
            Country2Fa("AT", "Austria", "+43"),
            Country2Fa("AZ", "Azerbaijan", "+994"),
            Country2Fa("BS", "Bahamas", "+1242"),
            Country2Fa("BH", "Bahrain", "+973"),
            Country2Fa("BB", "Barbados", "+1246"),
            Country2Fa("BY", "Belarus", "+375"),
            Country2Fa("BE", "Belgium", "+32"),
            Country2Fa("BZ", "Belize", "+501"),
            Country2Fa("BJ", "Benin", "+229"),
            Country2Fa("BM", "Bermuda", "+1441"),
            Country2Fa("BT", "Bhutan", "+975"),
            Country2Fa("BO", "Bolivia", "+591"),
            Country2Fa("BA", "Bosnia and Herzegovina", "+387"),
            Country2Fa("BW", "Botswana", "+267"),
            Country2Fa("BR", "Brazil", "+55"),
            Country2Fa("VG", "British Virgin Islands", "+1284"),
            Country2Fa("BN", "Brunei", "+673"),
            Country2Fa("BG", "Bulgaria", "+359"),
            Country2Fa("BF", "Burkina Faso", "+226"),
            Country2Fa("BI", "Burundi", "+257"),
            Country2Fa("KH", "Cambodia", "+855"),
            Country2Fa("CM", "Cameroon", "+237"),
            Country2Fa("CV", "Cape Verde", "+238"),
            Country2Fa("KY", "Cayman Islands", "+1345"),
            Country2Fa("CF", "Central African Republic", "+236"),
            Country2Fa("TD", "Chad", "+235"),
            Country2Fa("CL", "Chile", "+56"),
            Country2Fa("CN", "China", "+86"),
            Country2Fa("CO", "Colombia", "+57"),
            Country2Fa("KM", "Comoros", "+269"),
            Country2Fa("CG", "Congo", "+242"),
            Country2Fa("CD", "Congo (DRC)", "+243"),
            Country2Fa("CK", "Cook Islands", "+682"),
            Country2Fa("CR", "Costa Rica", "+506"),
            Country2Fa("CI", "Cote d'Ivoire", "+225"),
            Country2Fa("HR", "Croatia", "+385"),
            Country2Fa("CU", "Cuba", "+53"),
            Country2Fa("CW", "Curacao", "+599"),
            Country2Fa("CY", "Cyprus", "+357"),
            Country2Fa("CZ", "Czech Republic", "+420"),
            Country2Fa("DK", "Denmark", "+45"),
            Country2Fa("DJ", "Djibouti", "+253"),
            Country2Fa("DM", "Dominica", "+1767"),
            Country2Fa("DO", "Dominican Republic", "+1809"),
            Country2Fa("EC", "Ecuador", "+593"),
            Country2Fa("EG", "Egypt", "+20"),
            Country2Fa("SV", "El Salvador", "+503"),
            Country2Fa("GQ", "Equatorial Guinea", "+240"),
            Country2Fa("ER", "Eritrea", "+291"),
            Country2Fa("EE", "Estonia", "+372"),
            Country2Fa("SZ", "Eswatini", "+268"),
            Country2Fa("ET", "Ethiopia", "+251"),
            Country2Fa("FK", "Falkland Islands", "+500"),
            Country2Fa("FO", "Faroe Islands", "+298"),
            Country2Fa("FJ", "Fiji", "+679"),
            Country2Fa("FI", "Finland", "+358"),
            Country2Fa("FR", "France", "+33"),
            Country2Fa("GF", "French Guiana", "+594"),
            Country2Fa("PF", "French Polynesia", "+689"),
            Country2Fa("GA", "Gabon", "+241"),
            Country2Fa("GM", "Gambia", "+220"),
            Country2Fa("GE", "Georgia", "+995"),
            Country2Fa("DE", "Germany", "+49"),
            Country2Fa("GH", "Ghana", "+233"),
            Country2Fa("GI", "Gibraltar", "+350"),
            Country2Fa("GR", "Greece", "+30"),
            Country2Fa("GL", "Greenland", "+299"),
            Country2Fa("GD", "Grenada", "+1473"),
            Country2Fa("GP", "Guadeloupe", "+590"),
            Country2Fa("GU", "Guam", "+1671"),
            Country2Fa("GT", "Guatemala", "+502"),
            Country2Fa("GN", "Guinea", "+224"),
            Country2Fa("GW", "Guinea-Bissau", "+245"),
            Country2Fa("GY", "Guyana", "+592"),
            Country2Fa("HT", "Haiti", "+509"),
            Country2Fa("HN", "Honduras", "+504"),
            Country2Fa("HK", "Hong Kong", "+852"),
            Country2Fa("HU", "Hungary", "+36"),
            Country2Fa("IS", "Iceland", "+354"),
            Country2Fa("IN", "India", "+91"),
            Country2Fa("ID", "Indonesia", "+62"),
            Country2Fa("IR", "Iran", "+98"),
            Country2Fa("IQ", "Iraq", "+964"),
            Country2Fa("IE", "Ireland", "+353"),
            Country2Fa("IL", "Israel", "+972"),
            Country2Fa("IT", "Italy", "+39"),
            Country2Fa("JM", "Jamaica", "+1876"),
            Country2Fa("JO", "Jordan", "+962"),
            Country2Fa("KZ", "Kazakhstan", "+7"),
            Country2Fa("KE", "Kenya", "+254"),
            Country2Fa("KI", "Kiribati", "+686"),
            Country2Fa("XK", "Kosovo", "+383"),
            Country2Fa("KW", "Kuwait", "+965"),
            Country2Fa("KG", "Kyrgyzstan", "+996"),
            Country2Fa("LA", "Laos", "+856"),
            Country2Fa("LV", "Latvia", "+371"),
            Country2Fa("LB", "Lebanon", "+961"),
            Country2Fa("LS", "Lesotho", "+266"),
            Country2Fa("LR", "Liberia", "+231"),
            Country2Fa("LY", "Libya", "+218"),
            Country2Fa("LI", "Liechtenstein", "+423"),
            Country2Fa("LT", "Lithuania", "+370"),
            Country2Fa("LU", "Luxembourg", "+352"),
            Country2Fa("MO", "Macau", "+853"),
            Country2Fa("MG", "Madagascar", "+261"),
            Country2Fa("MW", "Malawi", "+265"),
            Country2Fa("MY", "Malaysia", "+60"),
            Country2Fa("MV", "Maldives", "+960"),
            Country2Fa("ML", "Mali", "+223"),
            Country2Fa("MT", "Malta", "+356"),
            Country2Fa("MH", "Marshall Islands", "+692"),
            Country2Fa("MQ", "Martinique", "+596"),
            Country2Fa("MR", "Mauritania", "+222"),
            Country2Fa("MU", "Mauritius", "+230"),
            Country2Fa("MX", "Mexico", "+52"),
            Country2Fa("FM", "Micronesia", "+691"),
            Country2Fa("MD", "Moldova", "+373"),
            Country2Fa("MC", "Monaco", "+377"),
            Country2Fa("MN", "Mongolia", "+976"),
            Country2Fa("ME", "Montenegro", "+382"),
            Country2Fa("MS", "Montserrat", "+1664"),
            Country2Fa("MA", "Morocco", "+212"),
            Country2Fa("MZ", "Mozambique", "+258"),
            Country2Fa("MM", "Myanmar", "+95"),
            Country2Fa("NA", "Namibia", "+264"),
            Country2Fa("NR", "Nauru", "+674"),
            Country2Fa("NP", "Nepal", "+977"),
            Country2Fa("NL", "Netherlands", "+31"),
            Country2Fa("NC", "New Caledonia", "+687"),
            Country2Fa("NZ", "New Zealand", "+64"),
            Country2Fa("NI", "Nicaragua", "+505"),
            Country2Fa("NE", "Niger", "+227"),
            Country2Fa("NG", "Nigeria", "+234"),
            Country2Fa("KP", "North Korea", "+850"),
            Country2Fa("MK", "North Macedonia", "+389"),
            Country2Fa("NO", "Norway", "+47"),
            Country2Fa("OM", "Oman", "+968"),
            Country2Fa("PK", "Pakistan", "+92"),
            Country2Fa("PW", "Palau", "+680"),
            Country2Fa("PS", "Palestine", "+970"),
            Country2Fa("PA", "Panama", "+507"),
            Country2Fa("PG", "Papua New Guinea", "+675"),
            Country2Fa("PY", "Paraguay", "+595"),
            Country2Fa("PE", "Peru", "+51"),
            Country2Fa("PH", "Philippines", "+63"),
            Country2Fa("PL", "Poland", "+48"),
            Country2Fa("PT", "Portugal", "+351"),
            Country2Fa("PR", "Puerto Rico", "+1787"),
            Country2Fa("QA", "Qatar", "+974"),
            Country2Fa("RE", "Reunion", "+262"),
            Country2Fa("RO", "Romania", "+40"),
            Country2Fa("RU", "Russia", "+7"),
            Country2Fa("RW", "Rwanda", "+250"),
            Country2Fa("WS", "Samoa", "+685"),
            Country2Fa("SM", "San Marino", "+378"),
            Country2Fa("ST", "Sao Tome and Principe", "+239"),
            Country2Fa("SA", "Saudi Arabia", "+966"),
            Country2Fa("SN", "Senegal", "+221"),
            Country2Fa("RS", "Serbia", "+381"),
            Country2Fa("SC", "Seychelles", "+248"),
            Country2Fa("SL", "Sierra Leone", "+232"),
            Country2Fa("SG", "Singapore", "+65"),
            Country2Fa("SK", "Slovakia", "+421"),
            Country2Fa("SI", "Slovenia", "+386"),
            Country2Fa("SB", "Solomon Islands", "+677"),
            Country2Fa("SO", "Somalia", "+252"),
            Country2Fa("ZA", "South Africa", "+27"),
            Country2Fa("KR", "South Korea", "+82"),
            Country2Fa("SS", "South Sudan", "+211"),
            Country2Fa("ES", "Spain", "+34"),
            Country2Fa("LK", "Sri Lanka", "+94"),
            Country2Fa("SD", "Sudan", "+249"),
            Country2Fa("SR", "Suriname", "+597"),
            Country2Fa("SE", "Sweden", "+46"),
            Country2Fa("CH", "Switzerland", "+41"),
            Country2Fa("SY", "Syria", "+963"),
            Country2Fa("TW", "Taiwan", "+886"),
            Country2Fa("TJ", "Tajikistan", "+992"),
            Country2Fa("TZ", "Tanzania", "+255"),
            Country2Fa("TH", "Thailand", "+66"),
            Country2Fa("TL", "Timor-Leste", "+670"),
            Country2Fa("TG", "Togo", "+228"),
            Country2Fa("TO", "Tonga", "+676"),
            Country2Fa("TT", "Trinidad and Tobago", "+1868"),
            Country2Fa("TN", "Tunisia", "+216"),
            Country2Fa("TR", "Turkey", "+90"),
            Country2Fa("TM", "Turkmenistan", "+993"),
            Country2Fa("TV", "Tuvalu", "+688"),
            Country2Fa("UG", "Uganda", "+256"),
            Country2Fa("UA", "Ukraine", "+380"),
            Country2Fa("AE", "United Arab Emirates", "+971"),
            Country2Fa("GB", "United Kingdom", "+44"),
            Country2Fa("UY", "Uruguay", "+598"),
            Country2Fa("UZ", "Uzbekistan", "+998"),
            Country2Fa("VU", "Vanuatu", "+678"),
            Country2Fa("VE", "Venezuela", "+58"),
            Country2Fa("VN", "Vietnam", "+84"),
            Country2Fa("YE", "Yemen", "+967"),
            Country2Fa("ZM", "Zambia", "+260"),
            Country2Fa("ZW", "Zimbabwe", "+263"),
        )

        private val byCode: Map<String, Country2Fa> = entries.associateBy { it.code.uppercase(Locale.US) }

        fun normalize(code: String?): Country2Fa {
            val upper = code?.trim()?.uppercase(Locale.US) ?: "US"
            return byCode[upper] ?: US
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
    val keepScreenOn: Boolean = false,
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
            "meta_otp_switch_tempmail" -> "Switching to Maildrop"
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
