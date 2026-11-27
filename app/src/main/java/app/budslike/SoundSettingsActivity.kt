package app.budslike

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Lets the user assign a sound to each result and listen to the candidates before choosing. */
class SoundSettingsActivity : Activity() {

    private val currentViews = mutableMapOf<SoundEvent, TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "효과음 설정"
        val pad = (16 * resources.displayMetrics.density).toInt()
        val gap = (12 * resources.displayMetrics.density).toInt()

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(TextView(context).apply {
                text = "결과마다 들릴 소리를 고릅니다. '변경'을 누른 뒤 목록에서 항목을 누르면 바로 들어볼 수 있습니다.\n" +
                    "소리는 미디어 음량으로, 연결된 Buds에서 재생됩니다.\n"
                textSize = 14f
            })
        }
        for (event in SoundEvent.entries) {
            column.addView(TextView(this).apply {
                text = event.label
                textSize = 17f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, pad, 0, 0)
            })
            val current = TextView(this).apply { textSize = 14f }
            currentViews[event] = current
            column.addView(current)
            column.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, gap, 0, gap)
                addView(button("미리 듣기", gap) { Feedback.play(this@SoundSettingsActivity, event) })
                addView(button("변경", gap) { showChooser(event) })
            })
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column)
        })
        refresh()
    }

    override fun onPause() {
        super.onPause()
        Feedback.stop()
    }

    private fun button(label: String, gapAfter: Int, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { marginEnd = gapAfter }
    }

    private fun refresh() {
        for ((event, view) in currentViews) view.text = "현재: " + Sounds.displayName(this, event)
    }

    private fun showChooser(event: SoundEvent) {
        val presets = Sounds.PRESETS
        val noneIndex = presets.size
        val phoneIndex = presets.size + 1
        val labels = presets.map { it.name } + "소리 없음" + "폰 알림음에서 선택…"

        val current = Sounds.choice(this, event)
        var selected = when {
            current == Sounds.NONE -> noneIndex
            current.startsWith(Sounds.URI_PREFIX) -> phoneIndex
            else -> presets.indexOfFirst { it.id == current }
        }

        AlertDialog.Builder(this)
            .setTitle(event.label)
            .setSingleChoiceItems(labels.toTypedArray(), selected) { _, which ->
                selected = which
                if (which < presets.size) Feedback.playChoice(this, presets[which].id) else Feedback.stop()
            }
            .setPositiveButton("확인") { _, _ ->
                when {
                    selected in presets.indices -> Settings.setSound(this, event.key, presets[selected].id, null)
                    selected == noneIndex -> Settings.setSound(this, event.key, Sounds.NONE, null)
                    selected == phoneIndex -> pickPhoneSound(event)
                }
                refresh()
            }
            .setNegativeButton("취소", null)
            .setOnDismissListener { Feedback.stop() }
            .show()
    }

    /** The system picker plays each notification sound as it is tapped. */
    private fun pickPhoneSound(event: SoundEvent) {
        val existing = Sounds.choice(this, event)
            .takeIf { it.startsWith(Sounds.URI_PREFIX) }
            ?.let { Uri.parse(it.removePrefix(Sounds.URI_PREFIX)) }
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, event.label)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
        startActivityForResult(intent, event.ordinal)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val event = SoundEvent.entries.getOrNull(requestCode) ?: return
        if (resultCode != RESULT_OK) return
        @Suppress("DEPRECATION")
        val uri = data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI) ?: return
        val title = runCatching { RingtoneManager.getRingtone(this, uri)?.getTitle(this) }.getOrNull()
        Settings.setSound(this, event.key, Sounds.URI_PREFIX + uri, title)
        refresh()
    }
}
