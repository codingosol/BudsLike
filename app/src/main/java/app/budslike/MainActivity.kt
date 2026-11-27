package app.budslike

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings as SystemSettings
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Setup screen: permissions, YouTube login, playlist choice, sounds. The app has no launcher
 * icon; this opens from the app's page in system settings.
 */
class MainActivity : Activity() {

    private lateinit var statusView: TextView
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()

        // A login made with a version before 1.1.1 left an unencrypted copy of the session
        // cookie in the WebView's own store. The encrypted copy is the one in use, so drop it.
        if (YouTubeSession.isLoggedIn(this)) YouTubeSession.clearWebViewCookies()

        val guide = TextView(this).apply {
            text = GUIDE
            textSize = 14f
        }
        statusView = TextView(this).apply {
            textSize = 14f
            setTextIsSelectable(true)
            setPadding(0, pad, 0, 0)
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(guide)
            addView(button("알림 접근 권한 설정 열기") {
                startActivity(Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
            addView(button("YouTube 로그인") {
                startActivityForResult(Intent(this@MainActivity, LoginActivity::class.java), REQUEST_LOGIN)
            })
            addView(button("로그아웃") {
                YouTubeSession.clear(this@MainActivity)
                Settings.clearPlaylist(this@MainActivity)
                refresh("로그아웃했습니다.")
            })
            addView(button("재생목록 선택") { choosePlaylist() })
            addView(button("효과음 설정") {
                startActivity(Intent(this@MainActivity, SoundSettingsActivity::class.java))
            })
            addView(button("지금 실행 (좋아요 + 재생목록 추가)") {
                LikeAction.perform(applicationContext)
                refresh()
                // The playlist step finishes a few seconds later in the background.
                handler.postDelayed({ refresh() }, 5000)
            })
            addView(statusView)
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column)
        })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = (BUTTON_GAP_DP * resources.displayMetrics.density).toInt() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_LOGIN) return
        refresh(if (resultCode == RESULT_OK) "YouTube 로그인 완료" else "YouTube 로그인이 완료되지 않았습니다.")
    }

    private fun choosePlaylist() {
        val session = YouTubeSession.load(this)
        if (session == null) {
            refresh("먼저 YouTube 로그인을 해주세요.")
            return
        }
        refresh("재생목록을 불러오는 중…")
        thread(name = "playlists") {
            try {
                val playlists = InnerTube(session).playlistsFor(ANY_VIDEO_ID)
                runOnUiThread { showPlaylistDialog(playlists) }
            } catch (e: Exception) {
                runOnUiThread { showError("재생목록을 불러오지 못함", e) }
            }
        }
    }

    private fun showPlaylistDialog(playlists: List<InnerTube.Playlist>) {
        if (playlists.isEmpty()) {
            refresh("재생목록을 찾지 못했습니다.")
            return
        }
        refresh()
        AlertDialog.Builder(this)
            .setTitle("추가할 재생목록")
            .setItems(playlists.map { it.title }.toTypedArray()) { _, index ->
                val chosen = playlists[index]
                Settings.setPlaylist(this, chosen.id, chosen.title)
                refresh()
            }
            .show()
    }

    private fun showError(message: String, error: Exception) {
        Log.w(TAG, message, error)
        refresh("$message\n${error.javaClass.simpleName}: ${error.message}")
    }

    private fun refresh(message: String? = null) {
        statusView.text = buildString {
            if (message != null) appendLine(message).appendLine()
            appendLine("알림 접근 권한: " + if (MediaProbe.hasNotificationAccess(this@MainActivity)) "허용됨" else "없음")
            appendLine("YouTube 로그인: " + loginStatus())
            appendLine("재생목록: " + (Settings.playlistTitle(this@MainActivity) ?: "선택 안 함 (좋아요만 수행)"))
            appendLine()
            appendLine("최근 결과: " + (Settings.lastResult(this@MainActivity) ?: "없음"))
        }
    }

    private fun loginStatus(): String {
        if (!YouTubeSession.isLoggedIn(this)) return "안 됨"
        val since = YouTubeSession.loggedInSince(this) ?: return "됨"
        return "됨 (" + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(since)) + "부터)"
    }

    private companion object {
        const val TAG = "BudsLike"
        const val REQUEST_LOGIN = 1
        const val BUTTON_GAP_DP = 12

        /**
         * The playlist list comes from the "Save to playlist" call, which needs some video to ask
         * about. Any public video works; this is the first video ever uploaded to YouTube.
         */
        const val ANY_VIDEO_ID = "jNQXAC9IVRw"

        val GUIDE = """
            설정 방법
            1. 설정 → 애플리케이션 → 기본 앱 선택 → 디지털 어시스턴트 앱 → 이 앱
            2. 설정 → Buds3 Pro → 이어버드 컨트롤 → 핀치 앤 홀드 → 디지털 어시스턴트
            3. 알림 접근 권한 허용 (재생 중인 영상을 읽는 데 필요)
            4. YouTube 로그인 후 재생목록 선택 (선택하지 않으면 좋아요만 수행)

            핀치 앤 홀드 결과는 소리로 알려줍니다 (좋아요 완료 / 재생목록 추가 완료 / 실패).
            각 소리는 '효과음 설정'에서 듣고 바꿀 수 있습니다.
        """.trimIndent() + "\n"
    }
}
