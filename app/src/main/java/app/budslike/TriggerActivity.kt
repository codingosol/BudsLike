package app.budslike

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Invisible activity started by the Buds pinch-and-hold gesture.
 * Runs [LikeAction] and exits immediately.
 */
class TriggerActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleTrigger(intent)
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleTrigger(intent)
        finish()
    }

    private fun handleTrigger(intent: Intent?) {
        // Holding the assistant role also routes system assistant gestures (side key etc.) here
        // as ASSIST. Only the Buds gesture, which arrives as VOICE_COMMAND, should like a video.
        if (intent?.action == Intent.ACTION_VOICE_COMMAND) {
            LikeAction.perform(applicationContext)
        }
    }
}
