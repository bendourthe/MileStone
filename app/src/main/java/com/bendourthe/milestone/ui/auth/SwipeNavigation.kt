package com.bendourthe.milestone.ui.auth

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Decides whether a horizontal drag in the sign-in browser moves back or forward (ADR-0012, D8). A drag counts only
 * when it starts outside the system gesture zones, stays mostly horizontal, and the page itself cannot scroll further
 * in that direction; the page's own sliders are checked separately before a move.
 */
internal class SwipeTracker(private val thresholdPx: Float, private val slopPx: Float) {
    enum class Move { BACK, FORWARD }

    var startX = 0f
        private set
    var startY = 0f
        private set

    /** How far the counted drag has gone; positive moves back, negative forward, 0 when no drag counts. */
    var dragX = 0f
        private set
    private var active = false

    fun down(x: Float, y: Float, insideSystemGestureZone: Boolean) {
        startX = x
        startY = y
        dragX = 0f
        active = !insideSystemGestureZone
    }

    /** [pageCanScroll] answers WebView.canScrollHorizontally for a direction (-1 left, 1 right). */
    fun move(x: Float, y: Float, pageCanScroll: (direction: Int) -> Boolean) {
        if (!active) return
        val dx = x - startX
        val dy = y - startY
        when {
            // A vertical drag is the page's scroll, never navigation.
            abs(dy) > slopPx && abs(dy) >= abs(dx) -> { active = false; dragX = 0f }
            abs(dx) < slopPx -> Unit
            // Dragging right shows what is left of the page: only at the page's left edge does it mean back.
            pageCanScroll(if (dx > 0) -1 else 1) -> { active = false; dragX = 0f }
            else -> dragX = dx
        }
    }

    fun up(canGoBack: Boolean, canGoForward: Boolean, enabled: Boolean): Move? {
        val move = when {
            !active || !enabled -> null
            dragX >= thresholdPx && canGoBack -> Move.BACK
            dragX <= -thresholdPx && canGoForward -> Move.FORWARD
            else -> null
        }
        active = false
        dragX = 0f
        return move
    }
}

/** Asks the page whether the drag started on its own slider or sideways-scrolling area, at CSS pixel [x], [y]. */
internal fun pageHandlesHorizontalDragScript(x: Float, y: Float): String = """
    (function(x, y) {
      var e = document.elementFromPoint(x, y);
      while (e && e !== document.documentElement) {
        if (e.matches && e.matches('input[type=range],[role=slider],[role=scrollbar]')) return true;
        var s = getComputedStyle(e);
        if ((s.overflowX === 'auto' || s.overflowX === 'scroll') && e.scrollWidth > e.clientWidth) return true;
        e = e.parentElement;
      }
      return false;
    })($x, $y)
""".trimIndent()

/**
 * Wraps the sign-in browser so a horizontal swipe past the page edge moves back, and forward only after going back
 * (ADR-0012, D8). The WebView sees every touch first; the system edge gesture stays Back; swipes are off while the
 * page shows a robot check. The existing BackHandler is unchanged.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun SwipeNavigation(
    webView: WebView,
    canGoBack: Boolean,
    canGoForward: Boolean,
    challengeShown: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val gestures = WindowInsets.systemGestures
    val leftZone = gestures.getLeft(density, LayoutDirection.Ltr)
    val rightZone = gestures.getRight(density, LayoutDirection.Ltr)
    val tracker = remember(density) { SwipeTracker(with(density) { 96.dp.toPx() }, with(density) { 16.dp.toPx() }) }
    var drag by remember { mutableFloatStateOf(0f) }
    val back by rememberUpdatedState(canGoBack)
    val forward by rememberUpdatedState(canGoForward)
    val enabled by rememberUpdatedState(!challengeShown)
    val goBack by rememberUpdatedState(onBack)
    val goForward by rememberUpdatedState(onForward)
    DisposableEffect(webView, leftZone, rightZone) {
        webView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val width = view.rootView.width
                    tracker.down(event.x, event.y, event.rawX < leftZone || event.rawX > width - rightZone)
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker.move(event.x, event.y) { direction -> view.canScrollHorizontally(direction) }
                    drag = tracker.dragX
                }
                MotionEvent.ACTION_UP -> {
                    val x = tracker.startX / density.density
                    val y = tracker.startY / density.density
                    tracker.up(back, forward, enabled)?.let { move ->
                        webView.evaluateJavascript(pageHandlesHorizontalDragScript(x, y)) { handled ->
                            if (handled == "true") return@evaluateJavascript
                            if (move == SwipeTracker.Move.BACK) goBack() else goForward()
                        }
                    }
                    drag = 0f
                }
                MotionEvent.ACTION_CANCEL -> { tracker.up(false, false, false); drag = 0f }
            }
            // Observe only: the page keeps every touch.
            false
        }
        onDispose { webView.setOnTouchListener(null) }
    }
    Box {
        content()
        val threshold = with(density) { 96.dp.toPx() }
        if (drag != 0f && enabled && ((drag > 0 && back) || (drag < 0 && forward))) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .align(if (drag > 0) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(16.dp)
                    .size(48.dp)
                    .alpha((abs(drag) / threshold).coerceIn(0.3f, 1f))
                    .testTag("swipeArrow"),
            ) {
                Icon(
                    if (drag > 0) Icons.AutoMirrored.Filled.ArrowBack else Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = if (drag > 0) "Go back" else "Go forward",
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}
