package im.majo.mikufans.feats.export

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Main-thread WebView driver for one direct-download task.
 *
 * The WebView is created with the host Application context, so WebView's own
 * first-party CookieManager supplies the host's normal official session. This class
 * never reads, sets, exports or assembles cookies or credentials, never installs a
 * JavaScript interface, never changes global WebSettings, and never modifies host
 * cache or preferences. Navigation is restricted to the initial fixed HTTPS official
 * page and every redirect is refused; all callbacks and the WebView instance are
 * removed when the task finishes, times out or is cancelled.
 *
 * [open] and [evaluate] may be called only from the background job thread; they bound
 * their wait and translate cancellation into [MediaCancelledException].
 */
internal class AndroidHostSessionTransport(
    context: Context,
    private val mainHandler: Handler,
    private val pageTimeoutMillis: Long = DEFAULT_PAGE_TIMEOUT_MS,
    private val scriptTimeoutMillis: Long = DEFAULT_SCRIPT_TIMEOUT_MS,
) : HostSessionTransport {
    private val appContext = context.applicationContext ?: context
    private val closed = AtomicBoolean(false)
    private val pollGeneration = AtomicInteger(0)
    private val pageToken = Any()
    private val pollToken = Any()

    @Volatile
    private var webView: WebView? = null

    /** Set on the main thread; null means the initial page has not settled yet. */
    @Volatile
    private var pageResult: Boolean? = null

    @Volatile
    private var scriptDone = false

    @Volatile
    private var scriptResult: String? = null

    init {
        require(mainHandler.looper == Looper.getMainLooper()) {
            "Host session WebView must be driven on the main looper"
        }
    }

    override fun open(checkCancelled: () -> Boolean): Boolean {
        if (checkCancelled()) throw MediaCancelledException()
        if (closed.get()) return false
        pageResult = null
        val posted = runCatching {
            mainHandler.post {
                if (closed.get()) return@post
                try {
                    createOnMain()
                } catch (ignored: Exception) {
                    finishPage(false)
                }
            }
        }.getOrDefault(false)
        if (!posted) return false
        return waitForPage(checkCancelled)
    }

    override fun evaluate(script: String, checkCancelled: () -> Boolean): String? {
        if (checkCancelled()) throw MediaCancelledException()
        if (closed.get() || pageResult != true) return null
        scriptDone = false
        scriptResult = null
        val generation = pollGeneration.incrementAndGet()
        val posted = runCatching {
            mainHandler.post {
                if (closed.get() || generation != pollGeneration.get()) return@post
                val view = webView
                if (view == null || pageResult != true || view.url != AuthorizedPlayurl.OFFICIAL_ORIGIN) {
                    scriptDone = true
                    return@post
                }
                try {
                    view.evaluateJavascript(AuthorizedPlayurl.resetScript(), null)
                    view.evaluateJavascript(script, null)
                    schedulePoll(generation, polls = 0)
                    scheduleScriptTimeout(generation)
                } catch (ignored: Exception) {
                    scriptDone = true
                }
            }
        }.getOrDefault(false)
        if (!posted) return null
        return waitForScript(generation, checkCancelled)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        val done = CountDownLatch(1)
        val posted = runCatching {
            if (Looper.myLooper() == mainHandler.looper) {
                destroyOnMain()
                done.countDown()
                true
            } else {
                mainHandler.post {
                    try {
                        destroyOnMain()
                    } finally {
                        done.countDown()
                    }
                }
            }
        }.getOrDefault(false)
        if (posted) awaitQuietly(done, CLEANUP_TIMEOUT_MS)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createOnMain() {
        check(Looper.myLooper() == mainHandler.looper)
        if (closed.get() || webView != null) return
        val view = WebView(appContext)
        webView = view
        val settings: WebSettings = view.settings
        // Only this private instance uses scripting and a desktop agent so the official
        // page stays on www.bilibili.com. No host or global WebSettings value is changed.
        settings.javaScriptEnabled = true
        settings.userAgentString = AuthorizedPlayurl.DESKTOP_USER_AGENT
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true

            override fun onPageFinished(view: WebView?, url: String?) {
                finishPage(url == AuthorizedPlayurl.OFFICIAL_ORIGIN)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (request?.url?.toString() == AuthorizedPlayurl.OFFICIAL_ORIGIN) finishPage(false)
            }

            @Suppress("DEPRECATION")
            override fun onReceivedError(view: WebView?, errorCode: Int, description: String?, failingUrl: String?) {
                if (failingUrl == AuthorizedPlayurl.OFFICIAL_ORIGIN) finishPage(false)
            }
        }
        val message = Message.obtain(mainHandler) { finishPage(false) }
        message.obj = pageToken
        mainHandler.sendMessageDelayed(message, pageTimeoutMillis)
        view.loadUrl(AuthorizedPlayurl.OFFICIAL_ORIGIN)
    }

    /** Main-thread only; the first settled result wins and cancels later callbacks. */
    private fun finishPage(originOk: Boolean) {
        check(Looper.myLooper() == mainHandler.looper)
        if (closed.get() || pageResult != null) return
        pageResult = originOk
        mainHandler.removeCallbacksAndMessages(pageToken)
        if (!originOk) scriptDone = true
    }

    private fun schedulePoll(generation: Int, polls: Int) {
        if (closed.get() || generation != pollGeneration.get()) return
        val message = Message.obtain(mainHandler) {
            if (closed.get() || generation != pollGeneration.get() || pageResult != true) {
                scriptDone = true
                return@obtain
            }
            val view = webView
            if (view == null) {
                scriptDone = true
                return@obtain
            }
            try {
                view.evaluateJavascript(AuthorizedPlayurl.readScript()) { raw ->
                    if (closed.get() || generation != pollGeneration.get()) return@evaluateJavascript
                    val payload = AuthorizedPlayurl.decodeJavascriptValue(raw)
                    if (payload != null) {
                        scriptResult = payload
                        scriptDone = true
                        mainHandler.removeCallbacksAndMessages(pollToken)
                    } else if (polls + 1 >= MAX_POLLS) {
                        scriptDone = true
                        mainHandler.removeCallbacksAndMessages(pollToken)
                    } else {
                        schedulePoll(generation, polls + 1)
                    }
                }
            } catch (ignored: Exception) {
                scriptDone = true
            }
        }
        message.obj = pollToken
        mainHandler.sendMessageDelayed(message, POLL_INTERVAL_MS)
    }

    private fun scheduleScriptTimeout(generation: Int) {
        val message = Message.obtain(mainHandler) {
            if (generation == pollGeneration.get()) {
                scriptDone = true
                mainHandler.removeCallbacksAndMessages(pollToken)
            }
        }
        message.obj = pollToken
        mainHandler.sendMessageDelayed(message, scriptTimeoutMillis)
    }

    private fun destroyOnMain() {
        check(Looper.myLooper() == mainHandler.looper)
        mainHandler.removeCallbacksAndMessages(pageToken)
        mainHandler.removeCallbacksAndMessages(pollToken)
        pollGeneration.incrementAndGet()
        pageResult = false
        scriptDone = true
        scriptResult = null
        val view = webView
        webView = null
        runCatching {
            view?.stopLoading()
            view?.destroy()
        }
    }

    private fun waitForPage(checkCancelled: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + pageTimeoutMillis + TIMEOUT_GRACE_MS
        while (true) {
            if (checkCancelled()) throw MediaCancelledException()
            pageResult?.let { return it && !closed.get() }
            if (SystemClock.elapsedRealtime() >= deadline) return false
            sleepBriefly()
        }
    }

    private fun waitForScript(generation: Int, checkCancelled: () -> Boolean): String? {
        val deadline = SystemClock.elapsedRealtime() + scriptTimeoutMillis + TIMEOUT_GRACE_MS
        while (true) {
            if (checkCancelled()) throw MediaCancelledException()
            if (scriptDone || closed.get() || generation != pollGeneration.get()) return scriptResult
            if (SystemClock.elapsedRealtime() >= deadline) {
                pollGeneration.incrementAndGet()
                mainHandler.post { mainHandler.removeCallbacksAndMessages(pollToken) }
                return null
            }
            sleepBriefly()
        }
    }

    private fun sleepBriefly() {
        try {
            Thread.sleep(BACKGROUND_POLL_MS)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw MediaCancelledException()
        }
    }

    private fun awaitQuietly(latch: CountDownLatch, timeoutMillis: Long): Boolean = try {
        latch.await(timeoutMillis, TimeUnit.MILLISECONDS)
    } catch (interrupted: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    private companion object {
        const val DEFAULT_PAGE_TIMEOUT_MS = 20_000L
        const val DEFAULT_SCRIPT_TIMEOUT_MS = 12_000L
        const val TIMEOUT_GRACE_MS = 1_000L
        const val POLL_INTERVAL_MS = 200L
        const val BACKGROUND_POLL_MS = 50L
        const val MAX_POLLS = 80
        const val CLEANUP_TIMEOUT_MS = 2_000L
    }
}
