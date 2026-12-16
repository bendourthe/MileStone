package com.bendourthe.milestone.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.bendourthe.milestone.domain.FailureReason

/** What Retry's Continue does for a stopped automatic sign-in (ADR-0012, D7). */
enum class RetryAction {
    /** Reads the balance again without typing the password. */
    READ_AGAIN,

    /** Signs in once more out of sight, with the user present, then opens the sign-in page if that also stops. */
    SIGN_IN_ONCE,

    /** Opens the sign-in page so the user can see what the site wants. */
    OPEN_SIGN_IN,
}

/**
 * The Continue action for a tile's error, or null when the tile keeps its error chip: a refused password keeps its
 * password prompt, and failures that are not sign-in stops (network, parsing) keep their explanation.
 */
fun FailureReason.retryAction(): RetryAction? = when (this) {
    FailureReason.Timeout -> RetryAction.READ_AGAIN
    FailureReason.SignInUnfinished, FailureReason.CodeMissing, FailureReason.VerificationRequired, FailureReason.Interrupted ->
        RetryAction.SIGN_IN_ONCE
    FailureReason.ChallengeShown, FailureReason.UnknownStep, FailureReason.CodeRejected -> RetryAction.OPEN_SIGN_IN
    else -> null
}

/** The dialog's second line: what happened, and what Continue will do. */
fun FailureReason.retryLine(): String = when (this) {
    FailureReason.Timeout -> "The page was slow. Continue reads it again without signing in."
    FailureReason.ChallengeShown -> "The site showed a robot check. Continue opens the sign-in page."
    FailureReason.UnknownStep -> "The site changed its sign-in steps. Continue opens the sign-in page."
    FailureReason.CodeRejected -> "The site did not accept the code. Continue opens the sign-in page."
    else -> "Continue tries once more while you wait, then opens the sign-in page."
}

@Composable
fun SignInRetryDialog(
    programName: String,
    reason: FailureReason,
    /** The program can text codes and reading them is off; the dialog suggests turning it on. */
    suggestTextReading: Boolean,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Automatic sign-in failed") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("You may need to sign in manually.")
                Text(reason.retryLine())
                if (suggestTextReading) Text("Turn on reading texted codes for $programName to sign in automatically.")
            }
        },
        confirmButton = { TextButton(onClick = onContinue) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
