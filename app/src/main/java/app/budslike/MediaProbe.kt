package app.budslike

import android.content.ComponentName
import android.content.Context
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState

/** Finds the YouTube media session and sends it a like. */
object MediaProbe {

    /**
     * Matches the YouTube app by the tail of its package name (com.google.android.youtube), so
     * a build installed under a different package prefix is handled by the same path. YouTube
     * Music ends in ".music" and is deliberately not matched.
     */
    private const val YOUTUBE_PACKAGE_SUFFIX = ".android.youtube"

    fun hasNotificationAccess(context: Context): Boolean = sessions(context) != null

    /** The YouTube session, preferring one that is playing. Null if none or no access. */
    fun findController(context: Context): MediaController? {
        val candidates = sessions(context).orEmpty().filter { it.packageName.endsWith(YOUTUBE_PACKAGE_SUFFIX) }
        return candidates.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: candidates.firstOrNull()
    }

    /** Sending this to an already liked video keeps the like (verified on device). */
    fun sendLike(controller: MediaController) {
        controller.transportControls.setRating(Rating.newThumbRating(true))
    }

    private fun sessions(context: Context): List<MediaController>? = try {
        context.getSystemService(MediaSessionManager::class.java)
            .getActiveSessions(ComponentName(context, MediaListenerService::class.java))
    } catch (e: SecurityException) {
        null
    }
}
