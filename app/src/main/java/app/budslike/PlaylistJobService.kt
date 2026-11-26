package app.budslike

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import android.util.Log
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Adds the video that was just liked to the user's playlist. Runs as an expedited job so the
 * network work survives after the trigger activity has finished, including with the screen off.
 */
class PlaylistJobService : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "playlist-add") {
            try {
                addToPlaylist(params.extras)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false

    private fun addToPlaylist(extras: PersistableBundle) {
        val title = extras.getString(EXTRA_TITLE).orEmpty()
        val channel = extras.getString(EXTRA_CHANNEL).orEmpty()
        val durationMs = extras.getLong(EXTRA_DURATION_MS)
        try {
            val playlistId = Settings.playlistId(this) ?: return
            val token = GoogleAuth.accessTokenBlocking(this)
            if (token == null) {
                fail("구글 로그인이 필요함", title)
                return
            }
            val api = YouTubeApi(token)
            val videoId = resolveVideoId(api, title, channel, durationMs)
            if (videoId == null) {
                fail("영상을 특정하지 못함", title)
                return
            }
            if (api.playlistContains(playlistId, videoId)) {
                Settings.setLastResult(this, "좋아요 + 재생목록에 이미 있음: $title")
            } else {
                api.addToPlaylist(playlistId, videoId)
                Settings.setLastResult(this, "좋아요 + 재생목록 추가: $title")
            }
            Feedback.addedToPlaylist(this)
        } catch (e: Exception) {
            Log.w(TAG, "playlist add failed", e)
            fail("${e.javaClass.simpleName}: ${e.message}", title)
        }
    }

    /**
     * The media session carries no video ID, so the video is found by search. A result is only
     * accepted when its channel and duration both match what is playing; adding nothing is better
     * than adding the wrong upload.
     *
     * (Reading the liked-videos playlist right after the like was tried and does not work: the
     * API's copy of that list lags far behind.)
     */
    private fun resolveVideoId(api: YouTubeApi, title: String, channel: String, durationMs: Long): String? {
        if (channel.isEmpty() || durationMs <= 0) return null
        val cacheKey = "${normalize(title)}|${normalize(channel)}|${durationMs / 1000}"
        VideoIdCache.get(this, cacheKey)?.let { return it }

        // Title alone is the retry for when the channel name in the query throws the search off.
        for (query in listOf("$title $channel", title)) {
            val candidates = api.videos(api.searchVideoIds(query, SEARCH_RESULTS))
            val matches = candidates.filter {
                sameChannel(it.channel, channel) && abs(it.durationMs - durationMs) <= DURATION_TOLERANCE_MS
            }
            val match = matches.firstOrNull { sameText(it.title, title) } ?: matches.firstOrNull()
            if (match != null) {
                VideoIdCache.put(this, cacheKey, match.id)
                return match.id
            }
        }
        return null
    }

    /** Auto-generated music channels are named "Artist - Topic" while the player shows "Artist". */
    private fun sameChannel(apiChannel: String, playing: String): Boolean =
        sameText(apiChannel, playing) || sameText(apiChannel, "$playing - Topic")

    private fun sameText(a: String, b: String): Boolean = normalize(a) == normalize(b)

    private fun normalize(text: String): String = text.trim().replace(Regex("\\s+"), " ").lowercase()

    private fun fail(reason: String, title: String) {
        Settings.setLastResult(this, "좋아요만 됨, 재생목록 추가 실패 ($reason): $title")
        Feedback.failed(this)
    }

    companion object {
        private const val TAG = "BudsLike"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_CHANNEL = "channel"
        private const val EXTRA_DURATION_MS = "duration_ms"
        private const val DURATION_TOLERANCE_MS = 2_000L
        private const val SEARCH_RESULTS = 8

        fun schedule(context: Context, title: String, channel: String, durationMs: Long) {
            val extras = PersistableBundle().apply {
                putString(EXTRA_TITLE, title)
                putString(EXTRA_CHANNEL, channel)
                putLong(EXTRA_DURATION_MS, durationMs)
            }
            // A distinct ID per trigger, so a second gesture does not replace a job still running.
            val jobId = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
            val job = JobInfo.Builder(jobId, ComponentName(context, PlaylistJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setExpedited(true)
                .setExtras(extras)
                .build()
            context.getSystemService(JobScheduler::class.java).schedule(job)
        }
    }
}
