package com.slora.assistant.automation

/**
 * Fail-closed guard for banking, payment, authentication, password and similar
 * sensitive apps. This list cannot cover every app on Earth, so the Accessibility
 * task also inspects the active screen for password fields and sensitive labels
 * before doing anything, and stops if anything is uncertain.
 */
object SensitiveGuard {
    private val packageKeywords = listOf(
        "bank", "paytm", "phonepe", "paisa", "upi", "bhim", "wallet", "finance", "financ",
        "paypal", "venmo", "cashapp", "zelle", "stripe", "payoneer", "wise", "revolut", "monzo",
        "binance", "coinbase", "kraken", "crypto.com", "metamask", "trustwallet", "exodus", "blockchain",
        "robinhood", "zerodha", "groww", "upstox", "angelone", "cred", "slice", "indmoney",
        "authenticator", "authy", "2fa", "mfa", "totp", "otp",
        "password", "passkey", "1password", "lastpass", "bitwarden", "keepass", "dashlane",
        "keeper", "nordpass", "protonpass", "locker", "vault", "secrets",
        "bkash", "nagad", "upay", "cellfin", "citytouch", "ebl", "brac", "dbbl", "sonali",
        "pubali", "islami", "bankasia", "primebank", "meghna", "trustbank", "mtb", "ucb",
        "chase", "wellsfargo", "bankofamerica", "citibank", "hsbc", "barclays", "santander",
        "icici", "hdfc", "sbi", "axisbank", "kotak", "yesbank", "pnb", "bankofindia",
        "pay", "billing", "credit", "debit", "iban", "swift", "kyc"
    )

    private val exactSensitivePackages = setOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay (India)
        "com.google.android.apps.walletnfcrel", // Google Wallet
        "com.dreamplug.androidapp", // CRED
        "com.google.android.apps.authenticator2",
        "com.microsoft.authenticator",
        "com.onepassword.android",
        "com.x8bit.bitwarden",
        "com.lastpass.lpandroid",
        "com.agilebits.onepassword",
        "com.google.android.gms.auth.api.signin" // not launchable, kept for safety
    )

    fun isSensitivePackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return true
        val pkg = packageName.lowercase()
        if (pkg in exactSensitivePackages) return true
        // Our own package and the system UI are not financial apps.
        if (pkg.startsWith("com.slora.assistant")) return false
        return packageKeywords.any { pkg.contains(it) }
    }

    fun isSystemSettings(packageName: String?): Boolean {
        val pkg = packageName?.lowercase() ?: return false
        return pkg == "com.android.settings" || pkg.startsWith("com.android.settings.")
    }

    /** Latin terms are matched as whole words; Indic terms are matched as substrings. */
    val screenSensitiveLatinWords = listOf(
        "password", "passcode", "pass phrase", "passphrase", "one-time password", "one time password",
        "otp", "verification code", "verify your identity", "two-factor", "two factor", "2fa",
        "pin", "cvv", "cvc", "card number", "net banking", "netbanking", "banking", "upi pin",
        "mpin", "m-pin", "transaction pin", "internet banking", "mobile banking", "account number",
        "ifsc", "routing number", "social security", "ssn", "aadhaar number", "aadhar number",
        "seed phrase", "recovery phrase", "private key", "secret phrase", "debit card", "credit card"
    )

    val screenSensitiveIndicWords = listOf(
        "পাসওয়ার্ড", "পিন", "ওটিপি", "ও টি পি", "যাচাই কোড", "কার্ড নম্বর", "নেট ব্যাংকিং", "ব্যাংকিং",
        "बैंकिंग", "पासवर्ड", "पिन", "ओटीपी", "सत्यापन कोड", "कार्ड नंबर", "नेट बैंकिंग"
    )

    private val latinPattern: Regex by lazy {
        Regex(
            "(?i)(?<![\\p{L}])(" +
                screenSensitiveLatinWords.joinToString("|") { Regex.escape(it) } +
                ")(?![\\p{L}])"
        )
    }

    fun textLooksSensitive(raw: String): Boolean {
        val lower = raw.lowercase(java.util.Locale.ROOT)
        if (latinPattern.containsMatchIn(lower)) return true
        return screenSensitiveIndicWords.any { lower.contains(it) }
    }
}
