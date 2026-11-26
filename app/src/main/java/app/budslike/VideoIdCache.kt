package app.budslike

import android.content.Context

/**
 * Remembers which video ID a (title, channel, duration) resolved to, so repeating the gesture
 * on the same song does not spend another search from the small daily search quota.
 */
object VideoIdCache {
    private const val PREFS = "video_ids"
    private const val MAX_ENTRIES = 100

    fun get(context: Context, key: String): String? = prefs(context).getString(key, null)

    fun put(context: Context, key: String, videoId: String) {
        val prefs = prefs(context)
        val editor = prefs.edit()
        // Simple bound: start over when full rather than tracking recency.
        if (prefs.all.size >= MAX_ENTRIES) editor.clear()
        editor.putString(key, videoId).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
