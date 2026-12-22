package com.lateinlabs.pocketdrive.data.remote

import android.net.Uri
import com.lateinlabs.pocketdrive.BuildConfig

data class PendingBrowserAuth(
    val state: String,
    val codeVerifier: String,
    val codeChallenge: String,
    val authUrl: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

object BackendConfig {
    val baseUrl: String
        get() = BuildConfig.POCKETDRIVE_BACKEND_URL.trim().trimEnd('/')

    val webDashboardUrl: String
        get() = "$baseUrl/"

    fun browserAuthUrl(state: String, codeChallenge: String): String {
        return Uri.parse("$baseUrl/auth/app").buildUpon()
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("mode", "register")
            .build()
            .toString()
    }
}
