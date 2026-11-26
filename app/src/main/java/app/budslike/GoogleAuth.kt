package app.budslike

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit

/** Google account authorization for the YouTube Data API. */
object GoogleAuth {
    private const val YOUTUBE_SCOPE = "https://www.googleapis.com/auth/youtube"
    private const val GOOGLE_ACCOUNT_TYPE = "com.google"

    /** System picker listing the Google accounts on the device; the result carries the name. */
    fun chooseAccountIntent(): Intent = AccountManager.newChooseAccountIntent(
        null, null, arrayOf(GOOGLE_ACCOUNT_TYPE), null, null, null, null,
    )

    fun accountNameFrom(data: Intent?): String? = data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)

    /**
     * Authorizes the account chosen in [Settings]. Pinning the account matters: without it Google
     * keeps reusing whichever account was granted first.
     * If the result has a resolution, the user must grant access through its PendingIntent.
     */
    fun authorize(context: Context): Task<AuthorizationResult> {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(YOUTUBE_SCOPE)))
        Settings.accountName(context)?.let { request.setAccount(Account(it, GOOGLE_ACCOUNT_TYPE)) }
        return Identity.getAuthorizationClient(context).authorize(request.build())
    }

    /**
     * Blocking; call from a background thread. Returns null when no account is chosen, or access
     * has not been granted (or has expired), and the user has to sign in from the app screen.
     */
    fun accessTokenBlocking(context: Context): String? {
        if (Settings.accountName(context) == null) return null
        val result = Tasks.await(authorize(context), 20, TimeUnit.SECONDS)
        return if (result.hasResolution()) null else result.accessToken
    }
}
