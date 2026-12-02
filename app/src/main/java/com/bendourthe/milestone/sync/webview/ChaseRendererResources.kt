package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.util.UUID

/** Browser-owned resource evidence only. It cannot establish an account read or authorize an action. */
internal class ChaseRendererResources(private val view: WebView, private val loaded: (Long) -> Unit) {
    private var token: String? = null
    private var generation = 0L
    private var script: ScriptHandler? = null
    private var listening = false
    private val objectName = "milestoneRendererResources"

    init {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            listening = runCatching {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                    WebViewCompat.addWebMessageListener(view, objectName, setOf(ORIGIN)) listener@ { sourceView, message, origin, mainFrame, _ ->
                    val expected = token ?: return@listener
                    if (sourceView !== view || !mainFrame || origin.toString() != ORIGIN ||
                        message.type != WebMessageCompat.TYPE_STRING || message.data != "$expected:1,1") return@listener
                        loaded(generation)
                    }
                    true
                } else false
            }.getOrDefault(false)
        }
    }

    fun arm(documentGeneration: Long) {
        clear()
        if (!listening || documentGeneration <= 0) return
        generation = documentGeneration
        val nonce = UUID.randomUUID().toString()
        token = nonce
        script = runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
                WebViewCompat.addDocumentStartJavaScript(view, source(nonce), setOf(ORIGIN)) else null
        }.getOrNull()
        if (script == null) clear()
    }

    fun clear() {
        token = null; generation = 0
        runCatching { script?.remove() }
        script = null
    }

    fun close() {
        clear()
        if (listening) runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
                WebViewCompat.removeWebMessageListener(view, objectName)
        }
        listening = false
    }

    private fun source(nonce: String): String {
        // These are fixed public filenames. Neither page content nor resource URLs leave the closure.
        val patterns = ChaseOffersFreshness.RENDERERS.map { name ->
            "/^https:\\/\\/(?:[a-z0-9-]+\\.)*(?:chase\\.com|chasecdn\\.com)(?::443)?\\/(?:[^?#]*\\/)?${name.replace(".", "\\.")}(?:\\?[^#]*)?${'$'}/"
        }
        return """(()=>{'use strict';if(window!==top)return;try{
            const send=$objectName.postMessage.bind($objectName);
            const nameOf=Function.prototype.call.bind(Object.getOwnPropertyDescriptor(PerformanceEntry.prototype,'name').get);
            const entriesOf=Function.prototype.call.bind(PerformanceObserverEntryList.prototype.getEntries);
            const exec=Function.prototype.call.bind(RegExp.prototype.exec);
            const first=${patterns[0]},second=${patterns[1]};let seenFirst=false,seenSecond=false,total=0,done=false;
            const observer=new PerformanceObserver(list=>{
                if(done)return;
                const entries=entriesOf(list);total+=entries.length;
                if(total>5000){done=true;disconnect();return;}
                for(let i=0;i<entries.length;i++){
                    const name=nameOf(entries[i]);
                    if(exec(first,name)!==null)seenFirst=true;
                    if(exec(second,name)!==null)seenSecond=true;
                }
                if(seenFirst&&seenSecond){done=true;disconnect();send('$nonce:1,1');}
            });
            const disconnect=observer.disconnect.bind(observer);
            const observe=observer.observe.bind(observer);
            addEventListener('pagehide',()=>{done=true;disconnect();},{once:true});
            observe({type:'resource',buffered:true});
        }catch(_){} })()""".trimIndent()
    }

    private companion object { const val ORIGIN = "https://secure.chase.com" }
}
