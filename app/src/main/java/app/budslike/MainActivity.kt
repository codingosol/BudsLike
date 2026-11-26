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
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException as GmsApiException
import kotlin.concurrent.thread

/**
 * Setup screen: permissions, Google account, playlist choice. The app has no launcher icon;
 * this opens from the app's page in system settings.
 */
class MainActivity : Activity() {

    private lateinit var statusView: TextView
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val guide = TextView(this).apply {
            text = GUIDE
            textSize = 14f
        }
        statusView = TextView(this).apply {
            textSize = 14f
            setTextIsSelectable(true)
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(guide)
            addView(button("알림 접근 권한 설정 열기") {
                startActivity(Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
            addView(button("구글 계정 선택 / 변경") {
                startActivityForResult(GoogleAuth.chooseAccountIntent(), REQUEST_CHOOSE_ACCOUNT)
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
    }

    private fun signIn() {
        GoogleAuth.authorize(this)
            .addOnSuccessListener { result ->
                val pendingIntent = result.pendingIntent
                if (result.hasResolution() && pendingIntent != null) {
                    startIntentSenderForResult(pendingIntent.intentSender, REQUEST_AUTHORIZE, null, 0, 0, 0)
                } else {
                    refresh("구글 로그인 완료")
                }
            }
            .addOnFailureListener { showError("구글 로그인 실패", it) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CHOOSE_ACCOUNT) {
            val name = GoogleAuth.accountNameFrom(data) ?: return
            Settings.setAccount(this, name)
            signIn()
            return
        }
        if (requestCode != REQUEST_AUTHORIZE) return
        try {
            val result = Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data)
            refresh(if (result.accessToken != null) "구글 로그인 완료" else "구글 로그인: 토큰을 받지 못함")
        } catch (e: GmsApiException) {
            showError("구글 로그인 실패 (코드 ${e.statusCode})", e)
        }
    }

    private fun choosePlaylist() {
        refresh("재생목록을 불러오는 중…")
        thread(name = "playlists") {
            try {
                val token = GoogleAuth.accessTokenBlocking(this)
                if (token == null) {
                    runOnUiThread { refresh("먼저 구글 계정을 선택해 로그인해 주세요.") }
                    return@thread
                }
                val playlists = YouTubeApi(token).myPlaylists()
                runOnUiThread { showPlaylistDialog(playlists) }
            } catch (e: Exception) {
                runOnUiThread { showError("재생목록을 불러오지 못함", e) }
            }
        }
    }

    private fun showPlaylistDialog(playlists: List<YouTubeApi.Playlist>) {
        if (playlists.isEmpty()) {
            refresh("이 계정에 만든 재생목록이 없습니다. YouTube에서 먼저 만들어 주세요.")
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
            appendLine("구글 계정: " + (Settings.accountName(this@MainActivity) ?: "선택 안 함"))
            appendLine("재생목록: " + (Settings.playlistTitle(this@MainActivity) ?: "선택 안 함 (좋아요만 수행)"))
            appendLine()
            appendLine("최근 결과: " + (Settings.lastResult(this@MainActivity) ?: "없음"))
        }
    }

    private companion object {
        const val TAG = "BudsLike"
        const val REQUEST_AUTHORIZE = 1
        const val REQUEST_CHOOSE_ACCOUNT = 2

        val GUIDE = """
            설정 방법
            1. 설정 → 애플리케이션 → 기본 앱 선택 → 디지털 어시스턴트 앱 → 이 앱
            2. 설정 → Buds3 Pro → 이어버드 컨트롤 → 핀치 앤 홀드 → 디지털 어시스턴트
            3. 알림 접근 권한 허용 (재생 중인 영상을 읽는 데 필요)
            4. 구글 계정 선택 후 재생목록 선택 (선택하지 않으면 좋아요만 수행)

            핀치 앤 홀드 결과는 소리로 알려줍니다 (좋아요 완료 / 재생목록 추가 완료 / 실패).
            각 소리는 '효과음 설정'에서 듣고 바꿀 수 있습니다.
        """.trimIndent() + "\n"
    }
}
