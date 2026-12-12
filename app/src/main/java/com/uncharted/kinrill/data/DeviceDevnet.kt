package com.uncharted.kinrill.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.net.SocketException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection

// A private, headless JS context reuses the same Solana SDKs and account checks as the Node API.
// The app never loads a remote document, exposes a JavaScript interface, or gives the SDKs a wallet.
internal object DeviceDevnet {
    private const val Origin = "https://kinrill.invalid"
    private const val Endpoint = "https://api.devnet.solana.com"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val slots = Semaphore(4)
    private val retryAt = AtomicLong()
    private val methods = setOf(
        "getAccountInfo", "getBalance", "getBlock", "getBlockHeight", "getBlockTime", "getEpochInfo",
        "getFeeForMessage", "getGenesisHash", "getLatestBlockhash", "getMinimumBalanceForRentExemption",
        "getMultipleAccounts", "getProgramAccounts", "getSignatureStatuses", "getSignaturesForAddress",
        "getSlot", "getTokenAccountBalance", "getTokenAccountsByOwner", "getTransaction",
        "isBlockhashValid", "simulateTransaction",
    )
    private val routes = setOf(
        "/api/wallet", "/api/family", "/api/activity", "/api/budget", "/api/kamino/positions",
        "/api/kamino/earnings", "/api/settlement/contributions", "/api/prepare", "/api/transaction-validity",
        "/api/receipt", "/api/receipt/recover",
    )

    fun handles(path: String, action: JSONObject?): Boolean =
        path.substringBefore('?') in routes && action?.has("approval") != true

    internal fun validateRpc(body: String) {
        require(body.length <= 128 * 1024)
        val batch = if (body.startsWith("[")) JSONArray(body) else JSONArray().put(JSONObject(body))
        require(batch.length() in 1..32)
        for (i in 0 until batch.length()) {
            val request = batch.getJSONObject(i)
            require(request.getString("jsonrpc") == "2.0" && request.getString("method") in methods)
        }
    }

    private suspend fun waitForEndpoint() {
        while (true) {
            val remaining = retryAt.get() - SystemClock.elapsedRealtime()
            if (remaining <= 0L) return
            delay(remaining + kotlin.random.Random.nextLong(50, 350))
        }
    }

    private suspend fun rpc(body: String): JSONObject = withContext(Dispatchers.IO) {
        validateRpc(body)
        slots.withPermit {
            for (attempt in 0..2) {
                waitForEndpoint()
                val connection = URL(Endpoint).openConnection() as HttpsURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 6000
                    connection.readTimeout = 12000
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.encodeToByteArray()) }
                    val status = connection.responseCode
                    if (status == 429 || status in 502..504) {
                        val seconds = connection.getHeaderField("Retry-After")?.toLongOrNull() ?: (2L shl attempt)
                        if (seconds in 0..15) {
                            // The endpoint quota is shared across the whole device, including background reads.
                            val deadline = SystemClock.elapsedRealtime() + seconds.coerceAtLeast(1L) * 1000L
                            retryAt.updateAndGet { maxOf(it, deadline) }
                            if (attempt < 2) continue
                        }
                    }
                    check(status == 200) { "Devnet RPC returned HTTP $status. Please retry shortly." }
                    val text = connection.inputStream.bufferedReader().use { it.readText() }
                    return@withPermit JSONObject().put("status", status).put("body", text)
                } catch (error: java.io.IOException) {
                    if (attempt >= 2 || error !is UnknownHostException && error !is SocketException) throw error
                    delay(750L shl attempt)
                } finally {
                    connection.disconnect()
                }
            }
            error("Devnet RPC is busy.")
        }
    }

    private var engine: Engine? = null
    private var nextId = 0L

    suspend fun request(context: Context, path: String, body: JSONObject?): JSONObject =
        withContext(Dispatchers.Main.immediate) {
            val client = engine ?: Engine(context.applicationContext).also { engine = it }
            val port = try {
                withTimeout(15000) { client.ready.await() }
            } catch (failure: kotlinx.coroutines.TimeoutCancellationException) {
                client.close()
                error("Cannot start Devnet. Update Android System WebView and try again.")
            }
            val id = ++nextId
            val reply = CompletableDeferred<JSONObject>()
            client.pending[id] = reply
            try {
                port.postMessage(WebMessage(JSONObject().put("id", id).put("path", path).put("action", body).toString()))
                val data = kotlinx.coroutines.withTimeoutOrNull(40000) { reply.await() }
                    ?: error("Devnet is taking too long. Refresh and try again.")
                check(!data.has("error")) { data.getString("error") }
                data.getJSONObject("result")
            } finally {
                client.pending.remove(id)
            }
        }

    @SuppressLint("SetJavaScriptEnabled")
    private class Engine(context: Context) {
        val ready = CompletableDeferred<WebMessagePort>()
        val pending = mutableMapOf<Long, CompletableDeferred<JSONObject>>()
        private val view = WebView(context)
        private var port: WebMessagePort? = null

        init {
            view.settings.apply {
                allowContentAccess = false
                allowFileAccess = false
                javaScriptEnabled = true
            }
            val html = """<!doctype html><meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'self' 'wasm-unsafe-eval'; connect-src data:"><script src="/devnet.js"></script>"""
            view.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    if (request.url.toString() == "$Origin/") {
                        return WebResourceResponse("text/html", "utf-8", html.byteInputStream())
                    }
                    if (request.url.toString() == "$Origin/devnet.js") {
                        return WebResourceResponse("application/javascript", "utf-8", context.assets.open("devnet.js"))
                    }
                    return WebResourceResponse("text/plain", "utf-8", null)
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (port != null || url != "$Origin/") return
                    val (local, remote) = view.createWebMessageChannel()
                    port = local
                    local.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
                        override fun onMessage(port: WebMessagePort, message: WebMessage) {
                            val event = JSONObject(message.data ?: return)
                            when {
                                event.has("ready") -> ready.complete(port)
                                event.has("rpc") -> dispatch(event)
                                else -> pending[event.getLong("id")]?.complete(event)
                            }
                        }
                    })
                    view.postWebMessage(WebMessage("connect", arrayOf(remote)), Uri.parse(Origin))
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    close()
                    return true
                }
            }
            view.loadUrl("$Origin/")
        }

        private fun dispatch(event: JSONObject) {
            scope.launch {
                val answer = try {
                    rpc(event.getString("body"))
                } catch (failure: Exception) {
                    JSONObject().put("error", failure.message ?: "Devnet RPC is unavailable.")
                }
                port?.postMessage(WebMessage(answer.put("rpc", event.getLong("rpc")).toString()))
            }
        }

        fun close() {
            if (engine !== this) return
            engine = null
            val failure = IllegalStateException("Device Devnet session ended. Please refresh.")
            ready.completeExceptionally(failure)
            pending.values.toList().forEach { it.completeExceptionally(failure) }
            port?.close()
            port = null
            view.destroy()
        }
    }
}
