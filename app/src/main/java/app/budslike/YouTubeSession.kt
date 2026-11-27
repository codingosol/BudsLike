package app.budslike

import android.content.Context
import android.webkit.CookieManager
import java.net.HttpURLConnection
import java.net.URL

/**
 * The signed-in YouTube web session: the login cookie captured by [LoginActivity] and the web
 * client version that goes with it. The cookie grants access to the whole account, so it is
 * stored encrypted, never logged, and only ever sent to [ORIGIN].
 */
object YouTubeSession {
    const val ORIGIN = "https://www.youtube.com"
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private const val PREFS = "session"
    private const val KEY_COOKIE = "cookie"
    private const val KEY_CLIENT_VERSION = "client_version"
    private const val KEY_LOGIN_TIME = "login_time"
    private const val FALLBACK_CLIENT_VERSION = "2.20250101.00.00"
    private const val MAX_REDIRECTS = 3
    private val CLIENT_VERSION_PATTERN = Regex("\"INNERTUBE_CLIENT_VERSION\":\"([^\"]+)\"")

    class Session(val cookie: String, val clientVersion: String)

    fun isLoggedIn(context: Context): Boolean = prefs(context).contains(KEY_COOKIE)

    /** When the current session was captured (epoch millis), to see how long a login lasts. */
    fun loggedInSince(context: Context): Long? =
        prefs(context).getLong(KEY_LOGIN_TIME, 0).takeIf { it > 0 }

    fun load(context: Context): Session? {
        val prefs = prefs(context)
        val cookie = prefs.getString(KEY_COOKIE, null)?.let(SecretStore::decrypt) ?: return null
        return Session(cookie, prefs.getString(KEY_CLIENT_VERSION, null) ?: FALLBACK_CLIENT_VERSION)
    }

    /**
     * Blocking; call from a background thread. Checks that [cookie] really is a signed-in
     * session by loading the YouTube home page with it, and stores it if so.
     */
    fun establish(context: Context, cookie: String): Boolean {
        val html = fetchHomePage(cookie)
        if (!html.contains("\"LOGGED_IN\":true")) return false
        val version = CLIENT_VERSION_PATTERN.find(html)?.groupValues?.get(1) ?: FALLBACK_CLIENT_VERSION
        prefs(context).edit()
            .putString(KEY_COOKIE, SecretStore.encrypt(cookie))
            .putString(KEY_CLIENT_VERSION, version)
            .putLong(KEY_LOGIN_TIME, System.currentTimeMillis())
            .apply()
        return true
    }

    /** Forgets the session here and in the WebView cookie jar, so the next login starts fresh. */
    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
        clearWebViewCookies()
    }

    fun clearWebViewCookies() {
        val cookies = CookieManager.getInstance()
        // Removal is asynchronous; flush once it is done so the deletion reaches the disk.
        cookies.removeAllCookies { cookies.flush() }
    }

    /**
     * Redirects are followed by hand and only within the same host. Left to itself the HTTP
     * stack would carry the Cookie header along to whatever host a redirect points at.
     */
    private fun fetchHomePage(cookie: String): String {
        var url = URL("$ORIGIN/")
        repeat(MAX_REDIRECTS) {
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("Cookie", cookie)
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.setRequestProperty("Accept-Language", "en")
                if (connection.responseCode !in 300..399) {
                    return connection.inputStream.bufferedReader().use { it.readText() }
                }
                val next = URL(url, connection.getHeaderField("Location") ?: return "")
                if (next.protocol != "https" || next.host != url.host) return ""
                url = next
            } finally {
                connection.disconnect()
            }
        }
        return ""
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
