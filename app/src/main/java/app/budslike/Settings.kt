package app.budslike

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The playlist that liked videos are also added to (none means "like only"), the sound chosen
 * for each result, and the outcome of the last gesture.
 */
object Settings {
    private const val PREFS = "settings"
    private const val KEY_PLAYLIST_ID = "playlist_id"
    private const val KEY_PLAYLIST_TITLE = "playlist_title"
    private const val KEY_LAST_RESULT = "last_result"

    /** Outcome of the most recent gesture, for troubleshooting. Only the latest one is kept. */
    fun lastResult(context: Context): String? = prefs(context).getString(KEY_LAST_RESULT, null)

    fun setLastResult(context: Context, result: String) {
        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
        prefs(context).edit().putString(KEY_LAST_RESULT, "$time  $result").apply()
    }

    /** The sound chosen for a [SoundEvent] key; null means the event's default. */
    fun sound(context: Context, eventKey: String): String? = prefs(context).getString("sound_$eventKey", null)

    /** Display name of a sound picked from the phone's notification sounds. */
    fun soundTitle(context: Context, eventKey: String): String? =
        prefs(context).getString("sound_title_$eventKey", null)

    fun setSound(context: Context, eventKey: String, choice: String, title: String?) {
        prefs(context).edit()
            .putString("sound_$eventKey", choice)
            .putString("sound_title_$eventKey", title)
            .apply()
    }

    fun playlistId(context: Context): String? = prefs(context).getString(KEY_PLAYLIST_ID, null)

    fun playlistTitle(context: Context): String? = prefs(context).getString(KEY_PLAYLIST_TITLE, null)

    fun setPlaylist(context: Context, id: String, title: String) {
        prefs(context).edit()
            .putString(KEY_PLAYLIST_ID, id)
            .putString(KEY_PLAYLIST_TITLE, title)
            .apply()
    }

    /** Playlists belong to an account, so the choice is dropped on logout. */
    fun clearPlaylist(context: Context) {
        prefs(context).edit().remove(KEY_PLAYLIST_ID).remove(KEY_PLAYLIST_TITLE).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
