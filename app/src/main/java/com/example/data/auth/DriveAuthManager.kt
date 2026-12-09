package com.example.data.auth

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.example.data.local.SettingsRepository
import com.example.domain.model.UserProfile
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

sealed class DriveAuthLaunchResult {
    data class Authorized(val accessToken: String, val profile: UserProfile) : DriveAuthLaunchResult()
    data class NeedsConsent(val intentSender: IntentSender) : DriveAuthLaunchResult()
    data class Error(val message: String) : DriveAuthLaunchResult()
}

@JsonClass(generateAdapter = true)
data class GoogleUserInfoDto(
    @Json(name = "name") val name: String? = null,
    @Json(name = "email") val email: String? = null,
    @Json(name = "picture") val picture: String? = null
)

/**
 * Simplified OAuth 2.0 manager using ONLY Google Play Services Identity.getAuthorizationClient().
 * Requires only a single Android OAuth Client ID (applicationId + SHA-1) in Google Cloud Console
 * — no CredentialManager or Web Client ID needed.
 */
class DriveAuthManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val plainHttpClient: OkHttpClient,
    private val moshi: Moshi
) {
    companion object {
        const val SCOPE_DRIVE_READONLY = "https://www.googleapis.com/auth/drive.readonly"
        const val SCOPE_USERINFO_EMAIL = "https://www.googleapis.com/auth/userinfo.email"
        const val SCOPE_USERINFO_PROFILE = "https://www.googleapis.com/auth/userinfo.profile"
        private const val USERINFO_ENDPOINT = "https://www.googleapis.com/oauth2/v3/userinfo"
        private const val TOKEN_CACHE_TTL_MS = 40L * 60L * 1000L // 40 minutes
    }

    private val tokenMutex = Mutex()
    @Volatile
    private var cachedAccessToken: String? = null
    @Volatile
    private var tokenAcquiredAtMs: Long = 0L

    private fun buildAuthorizationRequest(): AuthorizationRequest {
        return AuthorizationRequest.builder()
            .setRequestedScopes(
                listOf(
                    Scope(SCOPE_DRIVE_READONLY),
                    Scope(SCOPE_USERINFO_EMAIL),
                    Scope(SCOPE_USERINFO_PROFILE)
                )
            )
            .build()
    }

    /**
     * Initiates interactive Google Drive authorization.
     * If Play Services requires consent UI, returns [DriveAuthLaunchResult.NeedsConsent] with an IntentSender.
     */
    suspend fun startAuthorization(): DriveAuthLaunchResult = withContext(Dispatchers.IO) {
        try {
            val result = Identity.getAuthorizationClient(context)
                .authorize(buildAuthorizationRequest())
                .await()

            if (result.hasResolution()) {
                val pendingIntent = result.pendingIntent
                if (pendingIntent != null) {
                    DriveAuthLaunchResult.NeedsConsent(pendingIntent.intentSender)
                } else {
                    DriveAuthLaunchResult.Error("Consentimento OAuth necessário, mas PendingIntent indisponível.")
                }
            } else {
                val token = result.accessToken
                if (token.isNullOrBlank()) {
                    DriveAuthLaunchResult.Error("Token de acesso OAuth não retornado pelo Google Play Services.")
                } else {
                    cacheToken(token)
                    val profile = fetchAndSaveUserProfile(token)
                    DriveAuthLaunchResult.Authorized(token, profile)
                }
            }
        } catch (e: Exception) {
            DriveAuthLaunchResult.Error(
                e.localizedMessage ?: "Falha na autorização Google. Verifique Client ID Android e SHA-1."
            )
        }
    }

    /**
     * Completes authorization after the user finishes the Play Services consent screen.
     */
    suspend fun handleResolutionResult(data: Intent?): DriveAuthLaunchResult = withContext(Dispatchers.IO) {
        if (data == null) {
            return@withContext DriveAuthLaunchResult.Error("Autorização cancelada pelo usuário.")
        }
        try {
            val result = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                DriveAuthLaunchResult.Error("Não foi possível obter o token de acesso após o consentimento.")
            } else {
                cacheToken(token)
                val profile = fetchAndSaveUserProfile(token)
                DriveAuthLaunchResult.Authorized(token, profile)
            }
        } catch (e: Exception) {
            DriveAuthLaunchResult.Error(
                e.localizedMessage ?: "Erro ao processar resposta do Google OAuth."
            )
        }
    }

    /**
     * Returns a valid OAuth access token for background workers and Drive image requests.
     * Uses cached token when fresh, otherwise silently refreshes via AuthorizationClient.
     */
    suspend fun getAccessToken(forceRefresh: Boolean = false): String? {
        val now = System.currentTimeMillis()
        val current = cachedAccessToken
        if (!forceRefresh && !current.isNullOrBlank() && (now - tokenAcquiredAtMs) < TOKEN_CACHE_TTL_MS) {
            return current
        }

        return tokenMutex.withLock {
            val latest = cachedAccessToken
            val lockedNow = System.currentTimeMillis()
            if (!forceRefresh && !latest.isNullOrBlank() && (lockedNow - tokenAcquiredAtMs) < TOKEN_CACHE_TTL_MS) {
                return@withLock latest
            }

            withContext(Dispatchers.IO) {
                try {
                    val result = Identity.getAuthorizationClient(context)
                        .authorize(buildAuthorizationRequest())
                        .await()
                    if (!result.hasResolution() && !result.accessToken.isNullOrBlank()) {
                        val token = result.accessToken!!
                        cacheToken(token)
                        token
                    } else {
                        null
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    fun getCachedTokenSync(): String? = cachedAccessToken

    fun invalidateToken() {
        cachedAccessToken = null
        tokenAcquiredAtMs = 0L
    }

    suspend fun disconnect() {
        invalidateToken()
        settingsRepository.clearUserSession()
    }

    private fun cacheToken(token: String) {
        cachedAccessToken = token
        tokenAcquiredAtMs = System.currentTimeMillis()
    }

    private suspend fun fetchAndSaveUserProfile(accessToken: String): UserProfile {
        val existing = settingsRepository.getSnapshot().userProfile
        val fetched = try {
            val req = Request.Builder()
                .url(USERINFO_ENDPOINT)
                .header("Authorization", "Bearer $accessToken")
                .build()
            plainHttpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body?.string().orEmpty()
                val dto = moshi.adapter(GoogleUserInfoDto::class.java).fromJson(body)
                UserProfile(
                    isConnected = true,
                    displayName = dto?.name?.takeIf { it.isNotBlank() } ?: existing.displayName.ifBlank { "Conta Google" },
                    email = dto?.email?.takeIf { it.isNotBlank() } ?: existing.email,
                    photoUrl = dto?.picture ?: existing.photoUrl
                )
            }
        } catch (_: Exception) {
            UserProfile(
                isConnected = true,
                displayName = existing.displayName.ifBlank { "Conta Google conectada" },
                email = existing.email,
                photoUrl = existing.photoUrl
            )
        }
        settingsRepository.setUserProfile(fetched)
        return fetched
    }
}
