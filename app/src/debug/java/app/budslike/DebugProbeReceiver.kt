package app.budslike

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlin.concurrent.thread

/**
 * Development builds only. Lets the internal API calls be exercised from a computer without
 * having to play a video and press a button on the phone:
 *
 *   adb shell am broadcast -n app.budslike.dev/app.budslike.DebugProbeReceiver --es search "some title"
 *
 * Without the extra it reads the watch history. Results go to logcat under the BudsLike tag.
 */
class DebugProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        thread(name = "probe") {
            try {
                val session = YouTubeSession.load(context)
                if (session == null) {
                    Log.d(TAG, "probe: not logged in")
                    return@thread
                }
                val api = InnerTube(session)
                val query = intent.getStringExtra("search")
                val videos = if (query != null) api.search(query) else api.history()
                val label = if (query != null) "search" else "history"
                Log.d(TAG, "probe: $label videos=${videos.size} first=" + videos.take(3).map { "${it.id} ${it.title.take(40)}" })
            } catch (e: Exception) {
                Log.d(TAG, "probe failed: $e")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "BudsLike"
    }
}
