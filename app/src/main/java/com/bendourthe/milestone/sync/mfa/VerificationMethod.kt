package com.bendourthe.milestone.sync.mfa

/**
 * One way a site lets a signed-in user prove identity after the password (CONTEXT.md, "Verification Method").
 * The names cross the page-script boundary (`extract.js` posts them) and are stored as a program's preferred method,
 * so renaming one is a migration. "Another way" links are navigation, not methods, and are reported separately.
 */
enum class VerificationMethod {
    APP_APPROVAL,
    SMS_CODE,
    EMAIL_CODE,
    VOICE_CALL,
    AUTHENTICATOR,
    PASSKEY,
    ;

    companion object {
        /** The method with this exact name, or null for anything else. */
        fun fromName(name: String?): VerificationMethod? = entries.firstOrNull { it.name == name }
    }
}
