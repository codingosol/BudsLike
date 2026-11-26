package app.budslike

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Plays the sound assigned to each result. Everything is played as media so it is heard through
 * the Buds, mixed over the music.
 */
object Feedback {
    private const val TAG = "BudsLike"
    private val handler = Handler(Looper.getMainLooper())
    private var stopCurrent: (() -> Unit)? = null

    private val mediaAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun liked(context: Context) = play(context, SoundEvent.LIKED)

    fun addedToPlaylist(context: Context) = play(context, SoundEvent.ADDED)

    fun failed(context: Context) = play(context, SoundEvent.FAILED)

    fun play(context: Context, event: SoundEvent) = playChoice(context, Sounds.choice(context, event))

    /** Plays a stored choice directly; also used for previews. Replaces a sound still playing. */
    @Synchronized
    fun playChoice(context: Context, choice: String) {
        stop()
        try {
            when {
                choice == Sounds.NONE -> Unit
                choice.startsWith(Sounds.URI_PREFIX) ->
                    playUri(context.applicationContext, Uri.parse(choice.removePrefix(Sounds.URI_PREFIX)))
                else -> Sounds.preset(choice)?.let(::playPreset)
            }
        } catch (e: Exception) {
            Log.w(TAG, "feedback sound failed", e)
        }
    }

    @Synchronized
    fun stop() {
        stopCurrent?.invoke()
        stopCurrent = null
    }

    private fun playPreset(preset: Sounds.Preset) {
        val pcm = Sounds.render(preset)
        val track = AudioTrack.Builder()
            .setAudioAttributes(mediaAttributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(Sounds.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        track.write(pcm, 0, pcm.size)
        track.play()

        val release = once { track.release() }
        stopCurrent = release
        handler.postDelayed({ release() }, preset.durationMs + 400L)
    }

    private fun playUri(context: Context, uri: Uri) {
        val player = MediaPlayer()
        val release = once { player.release() }
        stopCurrent = release
        player.setAudioAttributes(mediaAttributes)
        player.setDataSource(context, uri)
        player.setOnPreparedListener { it.start() }
        player.setOnCompletionListener { release() }
        player.setOnErrorListener { _, _, _ ->
            release()
            true
        }
        player.prepareAsync()
    }

    /** Wraps a release so the timed cleanup and an early [stop] cannot both run it. */
    private fun once(action: () -> Unit): () -> Unit {
        val done = AtomicBoolean(false)
        return { if (done.compareAndSet(false, true)) runCatching(action) }
    }
}
