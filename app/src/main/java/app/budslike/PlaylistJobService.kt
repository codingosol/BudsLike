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
            val session = YouTubeSession.load(this)
            if (session == null) {
                fail("YouTube 로그인이 필요함", title)
                return
            }
            val api = InnerTube(session)
            val videoId = resolveVideoId(api, title, channel, durationMs)
            if (videoId == null) {
                fail("영상을 특정하지 못함", title)
                return
            }
            val alreadyThere = api.playlistsFor(videoId).firstOrNull { it.id == playlistId }?.containsVideo == true
            if (alreadyThere) {
                Settings.setLastResult(this, "좋아요 + 재생목록에 이미 있음: $title")
            } else {
                api.addToPlaylist(playlistId, videoId)
                Settings.setLastResult(this, "좋아요 + 재생목록 추가: $title")
            }
            Feedback.addedToPlaylist(this)
        } catch (e: ApiException) {
            Log.w(TAG, "playlist add failed", e)
            val reason = if (e.code == 401 || e.code == 403) "YouTube 로그인이 만료됨" else e.message.orEmpty()
            fail(reason, title)
        } catch (e: Exception) {
            Log.w(TAG, "playlist add failed", e)
            fail("${e.javaClass.simpleName}: ${e.message}", title)
        }
    }

    /**
     * The media session carries no video ID, so it has to be looked up:
     * 1. The watch history, whose newest entries include the video being played. This is exact.
     * 2. If it is not there (history paused, another account), a search. Search cannot find
     *    every video (new uploads may be missing), which is why it is only the fallback. A
     *    result is accepted only when channel and duration match: adding nothing beats adding
     *    the wrong upload.
     */
    private fun resolveVideoId(api: InnerTube, title: String, channel: String, durationMs: Long): String? {
        val cacheKey = "${normalize(title)}|${normalize(channel)}|${durationMs / 1000}"
        VideoIdCache.get(this, cacheKey)?.let { return it }

        val match = api.history().take(HISTORY_DEPTH).firstOrNull { sameText(it.title, title) }
            ?: fromSearch(api, title, channel, durationMs)
        if (match != null) VideoIdCache.put(this, cacheKey, match.id)
        return match?.id
    }

    private fun fromSearch(api: InnerTube, title: String, channel: String, durationMs: Long): InnerTube.Video? {
        if (channel.isEmpty() || durationMs <= 0) return null
        // The title alone first. Adding the channel name can hurt: a name like "cat_tunes" turns
        // into ordinary words and pulls in unrelated videos. It is the retry for generic titles.
        for (query in listOf(searchQuery(title), searchQuery(title, channel))) {
            val candidates = plausible(api.search(query), channel, durationMs)
            Log.d(TAG, "search: plausible=${candidates.size}")
            (candidates.firstOrNull { sameText(it.title, title) } ?: candidates.firstOrNull())?.let { return it }
        }
        return null
    }

    /**
     * Keeps only letters and digits (of any script). Punctuation such as 《》 , ! ( ) in a title
     * makes YouTube search return nothing at all, while the same words without it are found.
     */
    private fun searchQuery(vararg parts: String): String =
        parts.joinToString(" ").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /** Search results that are the playing video as far as channel and duration can tell. */
    private fun plausible(results: List<InnerTube.Video>, channel: String, durationMs: Long): List<InnerTube.Video> =
        results.filter { sameChannel(it.channel, channel) && abs(it.durationMs - durationMs) <= DURATION_TOLERANCE_MS }

    /** Auto-generated music channels are named "Artist - Topic" while the player shows "Artist". */
    private fun sameChannel(found: String, playing: String): Boolean =
        sameText(found, playing) || sameText(found, "$playing - Topic")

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
        private const val HISTORY_DEPTH = 5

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
