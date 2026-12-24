package com.bendourthe.milestone.ui.auth

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.util.Log
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.BuildConfig
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.sync.extract.BridgeEvent
import com.bendourthe.milestone.sync.webview.HostPolicy
import com.bendourthe.milestone.sync.webview.LoginBridge
import com.bendourthe.milestone.ui.theme.AuroraBackground
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthWebViewModal(
    program: Program,
    createBridge: (Context, Program) -> LoginBridge,
    onEvent: (BridgeEvent) -> Unit,
    /** Capture build only: a read balance to save while the window stays open. */
    onSaveOnly: (BridgeEvent.Extracted) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val bridge = remember(program.programId) { createBridge(context, program) }
    val frameCapture = remember(bridge) {
        if (BuildConfig.BUILD_TYPE == CAPTURE_BUILD && program.programId == "chase")
            ChaseFrameCapture(bridge.webView) { bridge.captureGeneration } else null
    }
    val host by bridge.host.collectAsStateWithLifecycle()
    val progress by bridge.progress.collectAsStateWithLifecycle()
    val canGoBack by bridge.canGoBack.collectAsStateWithLifecycle()
    val canGoForward by bridge.canGoForward.collectAsStateWithLifecycle()
    val challengeShown by bridge.challengeShown.collectAsStateWithLifecycle()
    var externalLink by remember { mutableStateOf<String?>(null) }
    var pasteRejected by remember { mutableStateOf(false) }

    var pageLabel by remember { mutableStateOf<String?>(null) }
    var captureNotice by remember { mutableStateOf<String?>(null) }
    var captureBusy by remember { mutableStateOf(false) }

    LaunchedEffect(bridge) {
        bridge.events.collect { event ->
            // The capture build keeps the page open after any read so the user can open and capture more pages.
            if (forwardsInBuild(BuildConfig.BUILD_TYPE, event)) onEvent(event)
            else if (event is BridgeEvent.Extracted) onSaveOnly(event)
        }
    }
    if (BuildConfig.BUILD_TYPE == CAPTURE_BUILD) {
        // Polled because the bridge exposes only the host; a same-host page change would not refresh a host flow.
        LaunchedEffect(bridge) {
            while (true) {
                pageLabel = capturePageLabel(bridge.webView.url)
                delay(PAGE_LABEL_POLL_MS)
            }
        }
    }
    LaunchedEffect(bridge) { bridge.externalLinks.collect { externalLink = it } }
    DisposableEffect(bridge) {
        bridge.start { frameCapture?.install() }
        onDispose { frameCapture?.close(); bridge.destroy() }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler(enabled = canGoBack) { bridge.goBack() }
        // The theme's background and surface are transparent, so without the aurora the dashboard shows through.
        AuroraBackground(Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(program.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                (pageLabel ?: host)?.let { current ->
                                    Text(current, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                captureNotice?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                            }
                        },
                        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") } },
                        actions = {
                            IconButton(onClick = {
                                val copied = context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
                                if (!bridge.openPastedLink(copied)) pasteRejected = true
                            }) {
                                Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste sign-in link")
                            }
                            if (BuildConfig.BUILD_TYPE == CAPTURE_BUILD) {
                                IconButton(enabled = !captureBusy, onClick = {
                                    captureBusy = true
                                    capturePage(context, bridge.webView, program.programId, frameCapture, onStatus = { captureNotice = it }) { captureBusy = false }
                                }) {
                                    Icon(Icons.Outlined.SaveAlt, contentDescription = "Capture page")
                                }
                            }
                        },
                    )
                },
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    Box(Modifier.fillMaxWidth()) {
                        if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                    // A swipe past the page edge moves back, or forward after going back (ADR-0012, D8).
                    SwipeNavigation(bridge.webView, canGoBack, canGoForward, challengeShown, bridge::goBack, bridge::goForward) {
                        AndroidView(factory = { bridge.webView }, modifier = Modifier.fillMaxSize(), onRelease = { frameCapture?.close(); bridge.destroy() })
                    }
                }
            }
        }
    }

    if (pasteRejected) {
        AlertDialog(
            onDismissRequest = { pasteRejected = false },
            title = { Text("No sign-in link copied") },
            text = { Text("Copy the sign-in link from the ${program.displayName} email, then tap Paste sign-in link again.") },
            confirmButton = { TextButton(onClick = { pasteRejected = false }) { Text("OK") } },
        )
    }

    externalLink?.let { url ->
        AlertDialog(
            onDismissRequest = { externalLink = null },
            icon = { Icon(Icons.Filled.Lock, contentDescription = null) },
            title = { Text("Open in your browser?") },
            text = { Text("This link leaves ${program.displayName}: ${HostPolicy.httpsHost(url)}") },
            confirmButton = {
                TextButton(onClick = {
                    externalLink = null
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
                    } catch (_: ActivityNotFoundException) {
                        Log.w(TAG, "No browser for ${HostPolicy.httpsHost(url)}")
                    }
                }) { Text("Open") }
            },
            dismissButton = { TextButton(onClick = { externalLink = null }) { Text("Stay") } },
        )
    }
}

private const val TAG = "MileStoneAuth"
private const val CAPTURE_BUILD = "capture"
private const val PAGE_LABEL_POLL_MS = 500L

/**
 * Whether the sign-in window passes [event] on. The capture build holds back the events that close the window
 * (a read, successful or failed) so the user can keep browsing and capturing; every other event still passes.
 * A successful read is saved without closing instead.
 */
internal fun forwardsInBuild(buildType: String, event: BridgeEvent): Boolean =
    buildType != CAPTURE_BUILD || (event !is BridgeEvent.Extracted && event !is BridgeEvent.Failed)

/**
 * Capture build only: the host and path of [url] for the top bar, without query or fragment, and with every
 * path segment that may be an identifier shortened to `#` (the rule `extract.js` applies to page text).
 * Shown as Compose text only: never written into the page, a log, or a file name.
 */
internal fun capturePageLabel(url: String?): String? {
    val parsed = url?.let { runCatching { java.net.URI(it) }.getOrNull() } ?: return null
    val host = parsed.host ?: return null
    val segments = (parsed.rawPath ?: "").split('/').filter { it.isNotEmpty() }.map { if (looksLikeIdentifier(it)) "#" else it }
    return host + segments.joinToString("") { "/$it" }
}

private fun looksLikeIdentifier(segment: String): Boolean {
    val digits = segment.count(Char::isDigit)
    return digits >= 6 || (segment.length >= 8 && digits >= 4) || (segment.length >= 10 && digits > 0 && segment.all { it.isUpperCase() || it.isDigit() })
}

/** Capture build only: saves the rendered page under files/captures/ for `adb shell run-as ... cat`. */
internal fun capturePage(context: Context, webView: WebView, programId: String, frameCapture: ChaseFrameCapture? = null,
    onStatus: (String) -> Unit = {}, onResult: (Boolean) -> Unit = {}) {
    CaptureAttempt.record(context, CaptureAttempt.Status.STARTED)
    onStatus("Capturing...")
    fun failed(issue: CaptureIssue = CaptureIssue.SNAPSHOT_FAILED) {
        CaptureAttempt.record(context, CaptureAttempt.Status.FAILED, issue)
        Log.w(TAG, "Capture failed for $programId: ${issue.name}")
        onStatus("Capture failed: ${issue.label}")
        Toast.makeText(context, "Capture failed", Toast.LENGTH_SHORT).show()
        onResult(false)
    }
    if (frameCapture != null) {
        frameCapture.capture { result ->
            when (result) {
                ChaseFrameCapture.Result.Absent -> capturePage(context, webView, programId, onStatus = onStatus, onResult = onResult)
                ChaseFrameCapture.Result.Failed -> failed(frameCapture.lastFailure ?: CaptureIssue.SNAPSHOT_FAILED)
                is ChaseFrameCapture.Result.Snapshot -> {
                    val saved = runCatching {
                        val dir = File(context.filesDir, "captures").apply { mkdirs() }
                        val metadata = " data-milestone-capture-origin=\"${ChaseFrameCapture.ORIGIN}\" data-milestone-capture-context=\"chase-offers-frame\""
                        val target = File(dir, "$programId-${System.currentTimeMillis()}.html")
                        check(target.createNewFile()) { "Capture filename already exists" }
                        try { target.writeText(result.html.replaceFirst("<html", "<html$metadata")) }
                        catch (error: Exception) { target.delete(); throw error }
                    }.isSuccess
                    if (!saved) failed(CaptureIssue.SAVE_FAILED) else {
                        CaptureAttempt.record(context, CaptureAttempt.Status.SAVED_FRAME)
                        onStatus("Page captured: Chase Offers frame")
                        Log.i(TAG, "Captured page for $programId")
                        Toast.makeText(context, "Page captured", Toast.LENGTH_SHORT).show()
                        onResult(true)
                    }
                }
            }
        }
        return
    }
    val script = runCatching { context.assets.open("capture-snapshot.js").bufferedReader().use { it.readText() } }.getOrNull()
    if (script == null) { failed(CaptureIssue.SCRIPT_UNAVAILABLE); return }
    val sourceUrl = webView.url
    webView.evaluateJavascript(script) { encoded ->
        if (webView.url != sourceUrl) { failed(CaptureIssue.STALE); return@evaluateJavascript }
        val html = runCatching { Json.decodeFromString<String>(encoded) }.getOrNull()
        if (html == null) {
            failed()
            return@evaluateJavascript
        }
        val saved = runCatching {
            val dir = File(context.filesDir, "captures").apply { mkdirs() }
            val savedControl = if (programId == "chase") captureSavedBenefitsControl(dir) else null
            val metadata = captureRouteMetadata(programId, sourceUrl, savedControl)
            File(dir, "$programId-${System.currentTimeMillis()}.html").writeText(html.replaceFirst("<html", "<html$metadata"))
        }.isSuccess
        if (!saved) { failed(CaptureIssue.SAVE_FAILED); return@evaluateJavascript }
        CaptureAttempt.record(context, CaptureAttempt.Status.SAVED_MAIN)
        onStatus("Page captured: current page")
        Log.i(TAG, "Captured page for $programId")
        Toast.makeText(context, "Page captured", Toast.LENGTH_SHORT).show()
        onResult(true)
    }
}
