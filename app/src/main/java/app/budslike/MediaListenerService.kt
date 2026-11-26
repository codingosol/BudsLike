package app.budslike

import android.content.ComponentName
import android.service.notification.NotificationListenerService

/**
 * Exists only so the app can be granted notification access, which is what allows [MediaProbe]
 * to read other apps' media sessions. It never needs to receive notifications, so it unbinds as
 * soon as the system connects it; otherwise the binding would keep this process alive for good.
 */
class MediaListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        // The system remembers an earlier unbind request and then ignores a repeated one. That
        // bites when it force-rebinds the service 10 s after the process died (e.g. on an app
        // update). Clearing the remembered state first makes the unbind take effect every time.
        requestRebind(ComponentName(this, MediaListenerService::class.java))
        requestUnbind()
    }
}
