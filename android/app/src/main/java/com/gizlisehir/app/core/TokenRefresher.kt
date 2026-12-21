package com.gizlisehir.app.core

import com.gizlisehir.app.data.model.RefreshRequest
import com.gizlisehir.app.data.model.TokenResponse
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import java.io.IOException

/**
 * Sunucu 401 döndüğünde OkHttp bu sınıfı çağırır: yenileme anahtarıyla yeni erişim anahtarı alınır
 * ve istek bir kez tekrarlanır. Kullanıcı hiçbir şey fark etmez.
 *
 * - Yenileme reddedilirse (30 gün dolmuş / çıkış yapılmış) oturum kapanır ve nedeni gösterilir.
 * - Ağ hatası olursa oturum kapanmaz; istek yalnızca başarısız olur.
 * - Aynı anda birden çok istek 401 alırsa yalnızca biri yeniler (synchronized), diğerleri yeni anahtarı kullanır.
 */
class TokenRefresher(
    private val session: SessionManager,
    private val baseUrl: String,
    private val json: Json,
    /** Authenticator'ı olmayan ayrı istemci: yenileme isteği kendi kendini tetiklemesin. */
    private val plainClient: OkHttpClient,
) : Authenticator {

    override fun authenticate(route: Route?, response: Response): Request? {
        val sent = response.request.header("Authorization")?.removePrefix("Bearer ") ?: return null // giriş/kayıt 401'i
        if (response.priorResponse != null) return null // zaten bir kez denendi
        synchronized(this) {
            val current = session.currentToken
            if (current != null && current != sent) return response.request.withToken(current) // başka istek yeniledi
            val refresh = session.currentRefreshToken ?: run { session.expireNow(); return null }
            return when (val result = refresh(refresh)) {
                is RefreshResult.Ok -> {
                    session.updateTokens(result.tokens.accessToken, result.tokens.refreshToken)
                    response.request.withToken(result.tokens.accessToken)
                }
                RefreshResult.Rejected -> { session.expireNow(); null }
                RefreshResult.NetworkError -> null
            }
        }
    }

    private fun refresh(refreshToken: String): RefreshResult {
        val body = json.encodeToString(RefreshRequest.serializer(), RefreshRequest(refreshToken))
            .toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url(baseUrl.trimEnd('/') + "/auth/refresh").post(body).build()
        return try {
            plainClient.newCall(request).execute().use { r ->
                when {
                    r.isSuccessful -> RefreshResult.Ok(json.decodeFromString(TokenResponse.serializer(), r.body.string()))
                    r.code == 401 -> RefreshResult.Rejected
                    else -> RefreshResult.NetworkError // 5xx: sunucu sorunu, oturumu kapatma
                }
            }
        } catch (_: IOException) {
            RefreshResult.NetworkError
        }
    }

    private fun Request.withToken(token: String) = newBuilder().header("Authorization", "Bearer $token").build()

    private sealed interface RefreshResult {
        data class Ok(val tokens: TokenResponse) : RefreshResult
        data object Rejected : RefreshResult
        data object NetworkError : RefreshResult
    }
}
