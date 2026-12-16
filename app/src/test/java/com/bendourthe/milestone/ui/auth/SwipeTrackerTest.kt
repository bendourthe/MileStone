package com.bendourthe.milestone.ui.auth

import com.bendourthe.milestone.ui.auth.SwipeTracker.Move
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwipeTrackerTest {
    private val tracker = SwipeTracker(thresholdPx = 300f, slopPx = 40f)
    private val atEdge: (Int) -> Boolean = { false }

    private fun swipe(dx: Float, dy: Float = 0f, canScroll: (Int) -> Boolean = atEdge, inZone: Boolean = false,
        back: Boolean = true, forward: Boolean = true, enabled: Boolean = true): Move? {
        tracker.down(500f, 800f, inZone)
        for (step in 1..10) tracker.move(500f + dx * step / 10, 800f + dy * step / 10, canScroll)
        return tracker.up(back, forward, enabled)
    }

    @Test fun aLongRightSwipeAtThePageEdgeMovesBackAndALeftOneForward() {
        assertEquals(Move.BACK, swipe(400f))
        assertEquals(Move.FORWARD, swipe(-400f))
    }

    @Test fun forwardNeedsHistoryAheadAndBackNeedsHistoryBehind() {
        assertNull(swipe(-400f, forward = false))
        assertNull(swipe(400f, back = false))
    }

    @Test fun aShortOrMostlyVerticalSwipeDoesNothing() {
        assertNull(swipe(200f))
        assertNull(swipe(350f, dy = 400f))
    }

    @Test fun aPageThatCanStillScrollThatWayKeepsTheDrag() {
        // Dragging right asks whether the page can scroll left (-1).
        assertNull(swipe(400f, canScroll = { it == -1 }))
        assertEquals(Move.BACK, swipe(400f, canScroll = { it == 1 }))
    }

    @Test fun aSwipeFromTheSystemGestureZoneStaysTheSystemBack() {
        assertNull(swipe(400f, inZone = true))
    }

    @Test fun swipesDoNothingWhileARobotCheckIsShown() {
        assertNull(swipe(400f, enabled = false))
    }

    @Test fun theSliderCheckAsksForTheStartPointInCssPixels() {
        val script = pageHandlesHorizontalDragScript(120.5f, 300f)
        assert("(120.5, 300.0)" in script)
        assert("input[type=range]" in script)
    }
}
