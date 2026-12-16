package com.bendourthe.milestone.sync.mfa

import com.bendourthe.milestone.sync.mfa.VerificationMethod.APP_APPROVAL
import com.bendourthe.milestone.sync.mfa.VerificationMethod.AUTHENTICATOR
import com.bendourthe.milestone.sync.mfa.VerificationMethod.EMAIL_CODE
import com.bendourthe.milestone.sync.mfa.VerificationMethod.PASSKEY
import com.bendourthe.milestone.sync.mfa.VerificationMethod.SMS_CODE
import com.bendourthe.milestone.sync.mfa.VerificationMethod.VOICE_CALL
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.9.0 Phase 2 (ADR-0012): order, availability, limits, preference and hostile input. */
class SignInMethodRouterTest {
    private val all = setOf(SMS_CODE, EMAIL_CODE, APP_APPROVAL)

    private fun next(
        offered: Map<VerificationMethod, Int>,
        allowed: Set<VerificationMethod> = all,
        approvalNow: Boolean = true,
        tried: List<VerificationMethod> = emptyList(),
        navigations: Int = 0,
        preferred: VerificationMethod? = null,
        anotherWay: Boolean = false,
    ) = SignInMethodRouter.next(offered, anotherWay, allowed, approvalNow, tried, navigations, preferred)

    private val stopUnknown = RouterChoice.Stop(RouterChoice.Reason.UNKNOWN_STEP)
    private val stopExhausted = RouterChoice.Stop(RouterChoice.Reason.EXHAUSTED)

    @Test
    fun defaultOrderIsTextThenEmailThenApproval() {
        val every = mapOf(APP_APPROVAL to 1, EMAIL_CODE to 1, SMS_CODE to 1)
        assertEquals(RouterChoice.Use(SMS_CODE), next(every))
        assertEquals(RouterChoice.Use(EMAIL_CODE), next(every, tried = listOf(SMS_CODE)))
        assertEquals(RouterChoice.Use(APP_APPROVAL), next(every, tried = listOf(SMS_CODE, EMAIL_CODE)))
    }

    @Test
    fun theLearnedMethodGoesFirstOnlyWhenAllowed() {
        val every = mapOf(APP_APPROVAL to 1, EMAIL_CODE to 1, SMS_CODE to 1)
        assertEquals(RouterChoice.Use(EMAIL_CODE), next(every, preferred = EMAIL_CODE))
        assertEquals(RouterChoice.Use(SMS_CODE), next(every, preferred = APP_APPROVAL, approvalNow = false))
        // A preference for a method MileStone never chooses is ignored.
        assertEquals(RouterChoice.Use(SMS_CODE), next(every + (AUTHENTICATOR to 1), preferred = AUTHENTICATOR))
    }

    @Test
    fun voiceAuthenticatorAndPasskeyAreNeverChosen() {
        assertEquals(stopExhausted, next(mapOf(VOICE_CALL to 1, AUTHENTICATOR to 1, PASSKEY to 1)))
    }

    @Test
    fun approvalNeedsPresenceAtTheMomentOfChoice() {
        assertEquals(stopExhausted, next(mapOf(APP_APPROVAL to 1), approvalNow = false))
        assertEquals(RouterChoice.Use(APP_APPROVAL), next(mapOf(APP_APPROVAL to 1), approvalNow = true))
    }

    @Test
    fun aMethodNotAllowedIsSkippedAndAnotherWayRevealsMore() {
        assertEquals(RouterChoice.NavigateAnotherWay, next(mapOf(SMS_CODE to 1), allowed = setOf(APP_APPROVAL), anotherWay = true))
        assertEquals(stopExhausted, next(mapOf(SMS_CODE to 1), allowed = setOf(APP_APPROVAL), anotherWay = true, navigations = 2))
    }

    @Test
    fun twoDestinationsForOneMethodAreNeverGuessed() {
        assertEquals(RouterChoice.Use(EMAIL_CODE), next(mapOf(SMS_CODE to 2, EMAIL_CODE to 1)))
        assertEquals(stopExhausted, next(mapOf(SMS_CODE to 2)))
    }

    @Test
    fun atMostThreeMethodsAndEachOnce() {
        val every = mapOf(APP_APPROVAL to 1, EMAIL_CODE to 1, SMS_CODE to 1)
        assertEquals(stopExhausted, next(every, tried = listOf(SMS_CODE, EMAIL_CODE, APP_APPROVAL)))
        assertEquals(stopExhausted, next(mapOf(SMS_CODE to 1), tried = listOf(SMS_CODE)))
    }

    @Test
    fun anEmptyOrForgedInventoryIsAnUnknownStep() {
        assertEquals(stopUnknown, next(emptyMap()))
        assertEquals(stopUnknown, next(mapOf(SMS_CODE to 0)))
        assertEquals(stopUnknown, next(mapOf(SMS_CODE to 99)))
        // An empty offer with an "another way" control is worth one press.
        assertEquals(RouterChoice.NavigateAnotherWay, next(emptyMap(), anotherWay = true))
    }
}
