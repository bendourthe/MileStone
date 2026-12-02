# Verification Text Cleanup

## Owner Request

The owner wants a verification text removed immediately after MileStone consumes its code, keeping automatic sign-in unobtrusive. The current receiver handles new verification messages but does not delete stored SMS. This requested cleanup is not implemented.

## Platform Constraint

The [Android Telephony API](https://developer.android.com/reference/android/provider/Telephony), checked 2026-11-30, restricts writing the SMS Provider to the user's default SMS application. Deleting its rows is a write. MileStone's incoming-message receiver and permission do not grant that role. The local manifest/receiver contain SMS_RECEIVED handling, not a default-SMS handler or provider-deletion path.

Direct immediate deletion would require a separately designed default messaging role and its required messaging functions. Changing the phone's SMS role is broader than the approved automatic-code-reading setting. No role request, message deletion, permission expansion, accessibility workaround, privileged ADB deletion or cleanup of unrelated messages is performed. The recommendation communicated to the owner is to retain the current texting app. The Offers implementation continues independently.

## Status

Assessment complete; immediate deletion remains unavailable in MileStone's current role and is not represented as delivered. A broader messaging-role implementation is not approved or added to this release by this assessment. Any later design must identify only the consumed verification message, wait for successful authentication and preserve unrelated texts.

## Owner Decision

On November 30 the owner chooses to keep the existing texting app and leave consumed verification texts stored for now. No default-SMS-role plan, role change, new permission or deletion is authorized. Automatic code entry remains governed by the existing per-program consent settings. This cleanup choice is resolved and does not block the Amex refresh work.
