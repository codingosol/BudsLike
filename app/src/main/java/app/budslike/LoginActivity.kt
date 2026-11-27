package app.budslike

import android.annotation.SuppressLint
import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlin.concurrent.thread

/**
 * Signs in to YouTube in a WebView and captures the resulting session cookie. The password is
 * typed into Google's own page; this app only ever sees the cookie.
 */
class LoginActivity : Activity() {

    private lateinit var webView: WebView
    private var captured = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "YouTube 로그인"

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)

        webView = WebView(this).apply {
            fitsSystemWindows = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // Google refuses sign-in from user agents that announce an embedded WebView.
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    // Compare the parsed host: a prefix check would also accept
                    // "https://www.youtube.com.example.org".
                    if (Uri.parse(url).host in YOUTUBE_HOSTS) captureSession()
                }
            }
        }
        cookies.setAcceptThirdPartyCookies(webView, true)
        setContentView(webView)
        webView.loadUrl(LOGIN_URL)
    }

    private fun captureSession() {
        if (captured) return
        val cookie = CookieManager.getInstance().getCookie(YouTubeSession.ORIGIN) ?: return
        // SAPISID only exists once the account is signed in.
        if (!cookie.contains("SAPISID=")) return
        captured = true
        thread(name = "session") {
            val ok = runCatching { YouTubeSession.establish(this, cookie) }.getOrDefault(false)
            runOnUiThread {
                forgetWebViewData()
                setResult(if (ok) RESULT_OK else RESULT_CANCELED)
                finish()
            }
        }
    }

    /**
     * The WebView keeps its cookies unencrypted on disk. Once the session has been handed to
     * [YouTubeSession], which stores it encrypted, that plaintext copy and everything else the
     * login pages left behind is deleted. This does not sign the account out.
     */
    private fun forgetWebViewData() {
        YouTubeSession.clearWebViewCookies()
        WebStorage.getInstance().deleteAllData()
        webView.clearCache(true)
        webView.clearHistory()
        webView.clearFormData()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    private companion object {
        const val LOGIN_URL = "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fwww.youtube.com%2F"
        val YOUTUBE_HOSTS = setOf("www.youtube.com", "m.youtube.com")
    }
}
