package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.LoyaltyAccount
import com.bendourthe.milestone.domain.SignInStopReason
import org.junit.Assert.assertEquals
import org.junit.Test

class PagePausesTest {
    private fun account(id: String, stop: SignInStopReason?, error: FailureReason? = null) = LoyaltyAccount(
        programId = id, balance = null, balanceOrigin = null, lastUpdatedEpochMs = null, lastAttemptEpochMs = null,
        consecutiveFailures = 0, sortOrder = 0, status = AccountStatus.ERROR, lastError = error, signInStopReason = stop)

    private val accounts = listOf(
        account("chase", SignInStopReason.REFUSED),
        account("amex", SignInStopReason.CHALLENGE),
        account("aeroplan", null, FailureReason.SignInUnfinished),
    )
    private val blocked = setOf("chase", "amex", "aeroplan")
    private val all = listOf("chase", "amex", "aeroplan", "marriott")

    @Test fun theProgramsPageLiftsEveryPause() {
        assertEquals(PagePauses(lift = blocked, skip = emptySet()), PagePauses.of(RefreshPage.PROGRAMS, all, blocked, accounts))
    }

    @Test fun benefitsAndOffersSkipARefusedPasswordAndLiftOtherPauses() {
        for (page in listOf(RefreshPage.BENEFITS, RefreshPage.OFFERS)) {
            assertEquals(PagePauses(lift = setOf("amex", "aeroplan"), skip = setOf("chase")), PagePauses.of(page, all, blocked, accounts))
        }
    }

    @Test fun aPauseWithNoRecordedReasonReadsAsRefused() {
        val legacy = listOf(account("chase", null, FailureReason.PasswordRefused))
        assertEquals(setOf("chase"), PagePauses.of(RefreshPage.BENEFITS, listOf("chase"), setOf("chase"), legacy).skip)
        assertEquals(setOf("chase"), PagePauses.of(RefreshPage.OFFERS, listOf("chase"), setOf("chase"), emptyList()).skip)
    }

    @Test fun programsOutsideThePageAreLeftAlone() {
        assertEquals(PagePauses(emptySet(), emptySet()), PagePauses.of(RefreshPage.BENEFITS, listOf("marriott"), blocked, accounts))
    }

    @Test fun theNoticeNamesARefusedPasswordOnlyWhenThatReasonWasRecorded() {
        val legacy = account("delta", null, FailureReason.PasswordRefused)
        assertEquals(PagePauses.REFUSED_NOTICE, PagePauses.notice(setOf("chase"), accounts))
        assertEquals(PagePauses.PAUSED_NOTICE, PagePauses.notice(setOf("delta"), listOf(legacy)))
        assertEquals(PagePauses.PAUSED_NOTICE, PagePauses.notice(setOf("chase", "delta"), accounts + legacy))
    }
}
