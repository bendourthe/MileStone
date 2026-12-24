package com.bendourthe.milestone.ui

import android.os.SystemClock
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed

/**
 * [assertIsDisplayed] for a screen that resizes with the keyboard. The keyboard animation is not part of Compose
 * idling, and the check reads bounds off the main thread, so a visible node can report empty bounds during a layout
 * pass. Asking again removes that false failure; a node that stays hidden or missing still fails.
 */
internal fun SemanticsNodeInteraction.assertShown(timeoutMillis: Long = 5_000): SemanticsNodeInteraction {
    val deadline = SystemClock.uptimeMillis() + timeoutMillis
    while (SystemClock.uptimeMillis() < deadline) {
        if (isDisplayed()) return this
        SystemClock.sleep(50)
    }
    return assertIsDisplayed()
}
