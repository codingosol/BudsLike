package app.budslike

import android.content.Context
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** The moments that give audible feedback; each can be assigned its own sound. */
enum class SoundEvent(val key: String, val label: String, val defaultSound: String) {
    LIKED("liked", "좋아요 완료", "beep_double"),
    ADDED("added", "재생목록 추가 완료", "beep_rising"),
    FAILED("failed", "실패", "beep_falling"),
}

/**
 * The catalogue of built-in sounds and the small additive synthesizer that renders them.
 * Synthesizing keeps the app free of audio files and identical on every phone.
 *
 * A stored choice is a preset id, [NONE], or [URI_PREFIX] followed by the URI of a sound
 * picked from the phone's notification sounds.
 */
object Sounds {
    const val NONE = "none"
    const val URI_PREFIX = "uri:"
    const val SAMPLE_RATE = 44_100
    private const val VOLUME = 0.5f
    private const val RELEASE_MS = 8

    /** [harmonics] are (multiple of the note frequency, amplitude). [decayMs] 0 = sustained. */
    class Timbre(val harmonics: List<Pair<Double, Double>>, val attackMs: Int, val decayMs: Int)

    class Note(val hz: Double, val startMs: Int, val lengthMs: Int, val glideToHz: Double = hz)

    class Preset(val id: String, val name: String, val timbre: Timbre, val notes: List<Note>) {
        val durationMs: Int get() = notes.maxOf { it.startMs + it.lengthMs }
    }

    private val PURE = Timbre(listOf(1.0 to 1.0), attackMs = 6, decayMs = 0)
    private val BELL = Timbre(listOf(1.0 to 1.0, 2.0 to 0.45, 3.0 to 0.2, 5.0 to 0.08), attackMs = 3, decayMs = 160)
    private val MARIMBA = Timbre(listOf(1.0 to 1.0, 4.0 to 0.25, 10.0 to 0.04), attackMs = 2, decayMs = 70)
    private val SOFT = Timbre(listOf(1.0 to 1.0, 2.0 to 0.12), attackMs = 25, decayMs = 220)
    private val BUZZ = Timbre(listOf(1.0 to 1.0, 3.0 to 0.4, 5.0 to 0.2), attackMs = 5, decayMs = 0)

    val PRESETS: List<Preset> = listOf(
        Preset("beep_double", "전자음 · 삐삐", PURE, steps(160, 90, 1245.0, 1245.0)),
        Preset(
            "beep_rising", "전자음 · 올라가는 세 음", PURE,
            listOf(Note(880.0, 0, 110), Note(1109.0, 110, 110), Note(1319.0, 220, 200)),
        ),
        Preset("beep_falling", "전자음 · 내려가는 낮은 음", PURE, listOf(Note(392.0, 0, 200), Note(277.0, 200, 380))),
        Preset("bell_single", "벨 · 한 번", BELL, steps(0, 500, 1047.0)),
        Preset("bell_rising2", "벨 · 올라가는 두 음", BELL, steps(130, 500, 784.0, 1047.0)),
        Preset("bell_rising3", "벨 · 올라가는 세 음", BELL, steps(120, 500, 784.0, 988.0, 1175.0)),
        Preset("bell_falling", "벨 · 내려가는 두 음", BELL, steps(160, 550, 659.0, 440.0)),
        Preset("marimba_single", "마림바 · 한 번", MARIMBA, steps(0, 300, 880.0)),
        Preset("marimba_rising", "마림바 · 올라가는 두 음", MARIMBA, steps(110, 300, 659.0, 880.0)),
        Preset("marimba_falling", "마림바 · 내려가는 두 음", MARIMBA, steps(130, 320, 587.0, 392.0)),
        Preset("soft_rising", "부드러운 톤 · 올라가는 세 음", SOFT, steps(150, 520, 523.0, 659.0, 784.0)),
        Preset("soft_dingdong", "부드러운 톤 · 딩동", SOFT, steps(260, 600, 784.0, 622.0)),
        Preset("drop", "물방울 · 한 번", PURE, listOf(Note(500.0, 0, 110, glideToHz = 1400.0))),
        Preset(
            "drop_double", "물방울 · 두 번", PURE,
            listOf(Note(500.0, 0, 100, glideToHz = 1300.0), Note(650.0, 150, 110, glideToHz = 1600.0)),
        ),
        Preset("buzz_low", "낮은 버즈 · 두 번", BUZZ, steps(190, 140, 196.0, 196.0)),
    )

    fun preset(id: String): Preset? = PRESETS.firstOrNull { it.id == id }

    /** The sound assigned to [event], falling back to its default. */
    fun choice(context: Context, event: SoundEvent): String =
        Settings.sound(context, event.key) ?: event.defaultSound

    fun displayName(context: Context, event: SoundEvent): String {
        val choice = choice(context, event)
        return when {
            choice == NONE -> "소리 없음"
            choice.startsWith(URI_PREFIX) -> "폰 알림음: " + (Settings.soundTitle(context, event.key) ?: "선택됨")
            else -> preset(choice)?.name ?: "알 수 없음"
        }
    }

    /** 16-bit mono PCM at [SAMPLE_RATE]. */
    fun render(preset: Preset): ShortArray {
        val timbre = preset.timbre
        val mix = FloatArray(SAMPLE_RATE * preset.durationMs / 1000 + 1)
        val attackSamples = (SAMPLE_RATE * timbre.attackMs / 1000).coerceAtLeast(1)
        val releaseSamples = SAMPLE_RATE * RELEASE_MS / 1000
        for (note in preset.notes) {
            val start = SAMPLE_RATE * note.startMs / 1000
            val length = SAMPLE_RATE * note.lengthMs / 1000
            var phase = 0.0
            for (i in 0 until length) {
                // Phase is accumulated so that a pitch glide stays continuous.
                val hz = note.hz + (note.glideToHz - note.hz) * i / length
                phase += 2 * PI * hz / SAMPLE_RATE
                var sample = 0.0
                for ((multiple, amplitude) in timbre.harmonics) sample += amplitude * sin(phase * multiple)

                val attack = min(1.0, i.toDouble() / attackSamples)
                // Short fade at the very end so a note never stops with a click.
                val release = min(1.0, (length - 1 - i).toDouble() / releaseSamples)
                val decay = if (timbre.decayMs > 0) exp(-i * 1000.0 / SAMPLE_RATE / timbre.decayMs) else 1.0
                mix[start + i] += (sample * attack * release * decay).toFloat()
            }
        }
        val peak = mix.maxOf { abs(it) }.coerceAtLeast(1e-6f)
        return ShortArray(mix.size) { (mix[it] / peak * VOLUME * Short.MAX_VALUE).toInt().toShort() }
    }

    /** Notes of equal length starting [stepMs] apart; they overlap when [lengthMs] is longer. */
    private fun steps(stepMs: Int, lengthMs: Int, vararg hz: Double): List<Note> =
        hz.mapIndexed { index, frequency -> Note(frequency, index * stepMs, lengthMs) }
}
