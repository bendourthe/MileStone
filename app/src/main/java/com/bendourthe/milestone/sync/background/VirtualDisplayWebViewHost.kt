package com.bendourthe.milestone.sync.background

import android.app.Presentation
import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import com.bendourthe.milestone.sync.WebViewHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lends a WebView in a window on a private, screen-sized virtual display that only this app draws on and nobody
 * sees. Pages render and run timers as if on screen, so refreshes work while the phone is locked.
 */
class VirtualDisplayWebViewHost(private val context: Context) : WebViewHost {
    override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T =
        withSharedDisplay { it.withAttachedWebView(block) }

    /** Keep the window allocated for a manual pass. Each issuer read still gets a new WebView and document. */
    suspend fun <T> withSharedDisplay(block: suspend (WebViewHost) -> T): T = withContext(Dispatchers.Main.immediate) {
        val metrics = context.resources.displayMetrics
        val reader = ImageReader.newInstance(metrics.widthPixels, metrics.heightPixels, PixelFormat.RGBA_8888, 2)
        try {
            reader.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, Handler(Looper.getMainLooper()))
            val display = context.getSystemService(DisplayManager::class.java).createVirtualDisplay(
                DISPLAY_NAME, metrics.widthPixels, metrics.heightPixels, metrics.densityDpi, reader.surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
            )
            try {
                val presentation = Presentation(context, display.display)
                val root = FrameLayout(presentation.context)
                try {
                    presentation.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    presentation.show()
                    block(object : WebViewHost {
                        override suspend fun <R> withAttachedWebView(block: suspend (WebView) -> R): R =
                            withContext(Dispatchers.Main.immediate) {
                                check(presentation.isShowing) { "The refresh window is closed" }
                                val view = WebView(presentation.context)
                                try {
                                    root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                                    block(view)
                                } finally {
                                    root.removeView(view)
                                    view.destroy()
                                }
                            }
                    })
                } finally {
                    presentation.dismiss()
                }
            } finally {
                display.release()
            }
        } finally {
            reader.close()
        }
    }

    private companion object {
        const val DISPLAY_NAME = "MileStone refresh"
    }
}
