package com.bendourthe.milestone.ui.auth

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.JsonReader
import android.util.JsonToken
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.bendourthe.milestone.sync.webview.HostPolicy
import java.io.StringReader
import java.security.SecureRandom

/** Capture-only, owner-triggered snapshot transport. Never grants issuer reading/action admission. */
internal class ChaseFrameCapture(private val view: WebView, private val generation: () -> Long) {
    sealed interface Result {
        data object Absent : Result
        data object Failed : Result
        class Snapshot(val html: String) : Result {
            override fun toString() = "ChaseFrameSnapshot(<redacted>)"
        }
    }

    private class Request(val nonce: String, val url: String, val generation: Long, val reply: (Result) -> Unit) {
        var frame: JavaScriptReplyProxy? = null
        var checking = false
        var rejectedReply = false
    }
    private class Seen(val generation: Long, val time: Long)
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Request? = null
    private var scriptHandler: ScriptHandler? = null
    private var installed = false
    private var closed = false
    var lastFailure: CaptureIssue? = null
        private set
    private val frames = linkedMapOf<JavaScriptReplyProxy, Seen>()
    private val timeout = Runnable {
        val request = pending
        finish(Result.Failed, when {
            request?.frame == null -> CaptureIssue.NOT_READY
            request.rejectedReply -> CaptureIssue.INVALID_REPLY
            else -> CaptureIssue.TIMEOUT
        })
    }
    private val retry = Runnable { pending?.let(::dispatch) }

    fun install() {
        if (installed || closed || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val snapshot = view.context.assets.open("capture-snapshot.js").bufferedReader().use { it.readText() }
        val expression = snapshot.trim().removeSuffix(";")
        WebViewCompat.addWebMessageListener(view, OBJECT, setOf(ORIGIN)) { _, message, origin, mainFrame, reply ->
            if (mainFrame || origin.toString() != ORIGIN) return@addWebMessageListener
            if (closed || HostPolicy.httpsHost(view.url.orEmpty()) != "secure.chase.com") return@addWebMessageListener
            if (message.type != WebMessageCompat.TYPE_STRING) return@addWebMessageListener
            if (message.data == "ready") {
                prune()
                if (frames.size < 8 || reply in frames) frames[reply] = Seen(generation(), SystemClock.elapsedRealtime())
                pending?.takeIf { it.frame == null }?.let(::dispatch)
                return@addWebMessageListener
            }
            val request = pending ?: return@addWebMessageListener
            if (reply != request.frame) return@addWebMessageListener
            if (!current(request)) { finish(Result.Failed, CaptureIssue.STALE); return@addWebMessageListener }
            val html = decode(message.data ?: return@addWebMessageListener, request.nonce)
            if (html == null) { request.rejectedReply = true; return@addWebMessageListener }
            finish(Result.Snapshot(html))
        }
        scriptHandler = WebViewCompat.addDocumentStartJavaScript(view, """
            (function(){
              if(window===window.top||window.parent!==window.top)return;
              window.$OBJECT.onmessage=function(event){
                var data;
                try{data=JSON.parse(event.data);}catch(_){return;}
                if(!data||typeof data!=='object'||Object.keys(data).sort().join(',')!=='command,nonce'||
                   data.command!=='milestone-capture-snapshot'||typeof data.nonce!=='string'||!/^[a-f0-9]{32}${'$'}/.test(data.nonce))return;
                var html=(
                  $expression
                );
                window.$OBJECT.postMessage(JSON.stringify({version:1,nonce:data.nonce,html:html}));
              };
              function ready(){window.$OBJECT.postMessage('ready');}
              ready();setInterval(ready,500);
            })();
        """.trimIndent(), setOf(ORIGIN))
        installed = true
    }

    fun capture(reply: (Result) -> Unit) {
        if (closed || pending != null) {
            lastFailure = if (closed) CaptureIssue.CLOSED else CaptureIssue.BUSY
            reply(Result.Failed); return
        }
        lastFailure = null
        val url = view.url
        if (url == null || HostPolicy.httpsHost(url) != "secure.chase.com") { reply(Result.Absent); return }
        val nonce = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val request = Request(nonce, url, generation(), reply)
        pending = request
        handler.postDelayed(timeout, 5_000)
        dispatch(request)
    }

    private fun prune() {
        val now = SystemClock.elapsedRealtime()
        frames.entries.removeAll { now - it.value.time > 1_500 }
    }

    private fun dispatch(request: Request) {
        if (pending !== request || request.frame != null || request.checking) return
        if (!current(request)) { finish(Result.Failed, CaptureIssue.STALE); return }
        request.checking = true
        view.evaluateJavascript("""
            (function(){
              var all=document.querySelectorAll('iframe'),matches=[];
              if(all.length>32)return -1;
              for(var i=0;i<all.length;i++){
                var frame=all[i],url;
                try{url=new URL(frame.src);}catch(_){continue;}
                if(url.origin==='$ORIGIN')matches.push(frame);
              }
              if(matches.length!==1)return matches.length===0?0:-1;
              return matches[0].getClientRects().length?1:-1;
            })()
        """.trimIndent()) { result ->
            if (pending !== request) return@evaluateJavascript
            request.checking = false
            if (!current(request)) { finish(Result.Failed, CaptureIssue.STALE); return@evaluateJavascript }
            when {
                result == "0" -> finish(Result.Absent)
                result != "1" -> finish(Result.Failed, CaptureIssue.AMBIGUOUS)
                !installed -> finish(Result.Failed, CaptureIssue.UNSUPPORTED)
                else -> {
                    prune()
                    val live = frames.filterValues { it.generation == request.generation }
                    handler.removeCallbacks(retry)
                    if (live.size != 1) handler.postDelayed(retry, 100) else {
                        val frame = live.keys.single()
                        request.frame = frame
                        // This addresses only our injected object, not the bank's window-message listeners.
                        try {
                            frame.postMessage("{\"command\":\"milestone-capture-snapshot\",\"nonce\":\"${request.nonce}\"}")
                        } catch (_: RuntimeException) { finish(Result.Failed, CaptureIssue.CHANNEL_CLOSED) }
                    }
                }
            }
        }
    }

    private fun current(request: Request) = !closed && view.url == request.url && generation() == request.generation

    private fun finish(result: Result, issue: CaptureIssue? = null) {
        val request = pending ?: return
        pending = null
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(retry)
        lastFailure = if (result == Result.Failed) issue ?: CaptureIssue.SNAPSHOT_FAILED else null
        request.reply(result)
    }

    fun close() {
        if (closed) return
        closed = true
        pending = null
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(retry)
        frames.clear()
        scriptHandler?.remove()
        if (installed) WebViewCompat.removeWebMessageListener(view, OBJECT)
        installed = false
    }

    companion object {
        const val ORIGIN = "https://chaseoffers.chase.com"
        private const val OBJECT = "MileStoneCaptureFrame"
        private const val MAX_HTML = 2_097_152

        internal fun decode(wire: String, nonce: String): String? {
            if (wire.length > 2 * MAX_HTML + 256 || !Regex("[a-f0-9]{32}").matches(nonce)) return null
            return try {
                JsonReader(StringReader(wire)).use { reader ->
                    reader.isLenient = false
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) return null
                    reader.beginObject()
                    val fields = mutableSetOf<String>()
                    var html: String? = null
                    while (reader.hasNext()) {
                        val name = reader.nextName()
                        if (!fields.add(name)) return null
                        when (name) {
                            "version" -> if (reader.peek() != JsonToken.NUMBER || reader.nextString() != "1") return null
                            "nonce" -> if (reader.peek() != JsonToken.STRING || reader.nextString() != nonce) return null
                            "html" -> {
                                if (reader.peek() != JsonToken.STRING) return null
                                html = reader.nextString().takeIf { it.length <= MAX_HTML && it.startsWith("<html") &&
                                    it.contains("data-milestone-snapshot=\"open-shadow-v1\"") } ?: return null
                            }
                            else -> return null
                        }
                    }
                    reader.endObject()
                    if (fields != setOf("version", "nonce", "html") || reader.peek() != JsonToken.END_DOCUMENT) return null
                    html
                }
            } catch (_: java.io.IOException) { null } catch (_: IllegalStateException) { null } catch (_: IllegalArgumentException) { null }
        }
    }
}
