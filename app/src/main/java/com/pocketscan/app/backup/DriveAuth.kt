package com.pocketscan.app.backup

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks

/**
 * Google sign-in for Drive, with the **smallest scope that does the job**.
 *
 * `drive.appdata` gives access only to the private app-data area of Drive — files this app
 * created, invisible in the Drive UI, and nothing of the user's own Drive. That is exactly the
 * hidden backup folder; the app cannot even list the user's normal files.
 *
 * Flow: [authorize] returns either a token (the account was already consented) or an
 * `IntentSender` the screen must launch (first time, or consent revoked). After the launcher
 * returns, [handleResolution] turns the intent into a token.
 */
class DriveAuth(private val context: Context) {

    sealed interface Outcome {
        data class Token(val accessToken: String) : Outcome
        /** Consent needed: the screen must launch this from an Activity. */
        data class NeedsConsent(val intentSender: IntentSender) : Outcome
        data class Failed(val message: String) : Outcome
    }

    @Volatile
    private var token: String? = null

    fun cachedToken(): String? = token

    /** Attempts consent silently; never shows UI on its own. Safe to call off the main thread. */
    fun authorize(): Outcome {
        token?.let { return Outcome.Token(it) }
        return runCatching {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(SCOPE_APP_DATA), Scope(SCOPE_DRIVE_FILE)))
                .build()
            val result: AuthorizationResult =
                Tasks.await(Identity.getAuthorizationClient(context).authorize(request))
            result.toOutcome()
        }.getOrElse { error ->
            Outcome.Failed(error.message ?: "Google sign-in is unavailable on this device")
        }
    }

    /** Call with the data from the consent Activity result. */
    fun handleResolution(intent: Intent?): Outcome {
        if (intent == null) return Outcome.Failed("Sign-in was cancelled")
        return runCatching {
            val result = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(intent)
            result.toOutcome()
        }.getOrElse { error ->
            Outcome.Failed(error.message ?: "Sign-in was cancelled")
        }
    }

    fun signOut() {
        token = null
    }

    /** Drops the cached token so the next attempt asks Google for consent again. */
    fun invalidate() {
        token = null
    }

    private fun AuthorizationResult.toOutcome(): Outcome {
        val pending = pendingIntent
        val granted = accessToken
        return when {
            pending != null -> Outcome.NeedsConsent(pending.intentSender)
            granted != null -> {
                token = granted
                Outcome.Token(granted)
            }
            else -> Outcome.Failed("The Google account did not grant access")
        }
    }

    private companion object {
        /** Hidden per-app folder — files PocketScan created, invisible in the Drive UI. */
        const val SCOPE_APP_DATA = "https://www.googleapis.com/auth/drive.appdata"

        /**
         * Fallback: files PocketScan created, in a normal "PocketScan" folder the user can see.
         * Requested up front so the fallback never needs a second consent trip.
         */
        const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
    }
}
