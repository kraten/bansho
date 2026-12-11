package app.bansho.sync

import android.accounts.Account
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.activity.result.IntentSenderRequest
import app.bansho.data.sync.RemoteAuthException
import app.bansho.data.sync.drive.DriveStore
import app.bansho.data.sync.drive.TokenSource
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import java.io.IOException
import kotlinx.coroutines.tasks.await

/**
 * Access to the app data folder of the person's own Google Drive, through
 * Google Play services. Nothing is asked of Google until the person connects;
 * then the only access asked for is Drive's app data folder, which holds what
 * Bansho writes there and nothing else of theirs.
 *
 * No client id is built into the app: Google recognises Bansho by its package
 * name and signing certificate, registered in Bansho's Google Cloud project
 * (see `docs/google-drive-setup.md`).
 */
class GoogleDrive(private val context: Context) {
    /** Where connecting has got to. */
    sealed interface Step {
        /** Access granted, for this account. */
        data class Connected(val account: String) : Step

        /** Google needs to ask the person: show this, then hand its answer to [finish]. */
        data class AskPerson(val request: IntentSenderRequest) : Step

        data class Failed(val reason: Failure) : Step
    }

    enum class Failure {
        /** Google Play services is missing or too old. */
        NO_PLAY_SERVICES,

        /** Google does not know this copy of the app: its package and certificate are not registered. */
        NOT_REGISTERED,

        /** Google could not be reached. */
        OFFLINE,

        /** The person said no, or backed out. */
        CANCELLED,

        /** Anything else Google refused. */
        REFUSED,
    }

    private val client: AuthorizationClient by lazy { Identity.getAuthorizationClient(context) }

    /** Whether Google Play services is there to sign in with. */
    val available: Boolean
        get() = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS

    /** Starts connecting: [account] to ask for one the person used before, null to let them choose. */
    suspend fun begin(account: String? = null): Step {
        if (!available) return Step.Failed(Failure.NO_PLAY_SERVICES)
        val result = try {
            client.authorize(request(account)).await()
        } catch (refused: ApiException) {
            return Step.Failed(failureOf(refused))
        }
        val pending = result.pendingIntent
        if (result.hasResolution() && pending != null) {
            return Step.AskPerson(IntentSenderRequest.Builder(pending.intentSender).build())
        }
        return identify(result)
    }

    /** Finishes connecting with what the person answered Google. */
    suspend fun finish(data: Intent?): Step {
        if (data == null) return Step.Failed(Failure.CANCELLED)
        val result = try {
            client.getAuthorizationResultFromIntent(data)
        } catch (refused: ApiException) {
            return Step.Failed(failureOf(refused))
        }
        return identify(result)
    }

    /** Tokens for [account], renewed quietly while access lasts. */
    fun tokens(account: String): TokenSource = object : TokenSource {
        override suspend fun token(): String {
            val result = try {
                client.authorize(request(account)).await()
            } catch (refused: ApiException) {
                if (refused.statusCode == CommonStatusCodes.NETWORK_ERROR) throw IOException("Google could not be reached", refused)
                throw RemoteAuthException("Google refused access (${refused.statusCode})")
            }
            if (result.hasResolution()) throw RemoteAuthException("Google wants the person to sign in again")
            return result.accessToken ?: throw RemoteAuthException("Google gave no token")
        }

        override suspend fun refresh(stale: String): String {
            try {
                client.clearToken(ClearTokenRequest.builder().setToken(stale).build()).await()
            } catch (failure: ApiException) {
                Log.w(TAG, "Could not clear a refused token", failure)
            }
            return token()
        }
    }

    /** Gives back Bansho's access to the account's Drive. What is in it stays. */
    suspend fun revoke(account: String) {
        try {
            client.revokeAccess(RevokeAccessRequest.builder().setAccount(Account(account, ACCOUNT_TYPE)).setScopes(SCOPES).build()).await()
        } catch (failure: ApiException) {
            Log.w(TAG, "Could not give back Drive access", failure)
        }
    }

    private fun request(account: String?): AuthorizationRequest =
        AuthorizationRequest.builder()
            .setRequestedScopes(SCOPES)
            .apply { if (account != null) setAccount(Account(account, ACCOUNT_TYPE)) }
            .build()

    /** Which account the token is for, asked of Drive itself. */
    private suspend fun identify(result: AuthorizationResult): Step {
        val token = result.accessToken ?: return Step.Failed(Failure.REFUSED)
        val fixed = object : TokenSource {
            override suspend fun token() = token
            override suspend fun refresh(stale: String) = throw RemoteAuthException("the new token was refused")
        }
        return try {
            val email = DriveStore(fixed).about().first ?: return Step.Failed(Failure.REFUSED)
            Step.Connected(email)
        } catch (refused: RemoteAuthException) {
            Step.Failed(Failure.REFUSED)
        } catch (unreachable: IOException) {
            Step.Failed(Failure.OFFLINE)
        }
    }

    private fun failureOf(refused: ApiException): Failure {
        Log.w(TAG, "Google refused to connect Drive (${refused.statusCode})", refused)
        return when (refused.statusCode) {
            CommonStatusCodes.DEVELOPER_ERROR -> Failure.NOT_REGISTERED
            CommonStatusCodes.NETWORK_ERROR -> Failure.OFFLINE
            CommonStatusCodes.CANCELED -> Failure.CANCELLED
            else -> Failure.REFUSED
        }
    }

    private companion object {
        const val TAG = "BanshoDrive"
        const val ACCOUNT_TYPE = "com.google"

        /** Drive's app data folder, and nothing else. */
        val SCOPES = listOf(Scope("https://www.googleapis.com/auth/drive.appdata"))
    }
}
