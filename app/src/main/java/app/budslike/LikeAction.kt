package app.budslike

import android.content.Context
import android.media.MediaMetadata

/** The gesture's action: like the playing YouTube video, then queue the playlist add. */
object LikeAction {

    fun perform(context: Context) {
        val controller = MediaProbe.findController(context)
        if (controller == null) {
            val reason = if (MediaProbe.hasNotificationAccess(context)) "재생 중인 YouTube 없음" else "알림 접근 권한 없음"
            Settings.setLastResult(context, "실패: $reason")
            Feedback.failed(context)
            return
        }

        val metadata = controller.metadata
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val channel = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        val durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0

        MediaProbe.sendLike(controller)
        Settings.setLastResult(context, "좋아요: $title")
        Feedback.liked(context)

        if (title.isNotEmpty() && Settings.playlistId(context) != null) {
            PlaylistJobService.schedule(context, title, channel, durationMs)
        }
    }
}
