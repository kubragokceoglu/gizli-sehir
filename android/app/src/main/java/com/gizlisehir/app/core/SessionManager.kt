package com.gizlisehir.app.core

import com.gizlisehir.app.data.model.User
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.Base64

/** Oturum durumu: Splash -> (Giriş | Anket | Ana ekran). */
sealed interface AuthState {
    data object Loading : AuthState
    data object LoggedOut : AuthState
    data class LoggedIn(val user: User) : AuthState
}

const val SESSION_EXPIRED_MESSAGE = "Oturum süresi doldu, lütfen tekrar giriş yapın."

/**
 * Erişim anahtarını (JWT, 60 dk) ve yenileme anahtarını (30 gün) bellekte tutar, cihazda şifreli saklar.
 * Erişim anahtarının süresi dolunca ağ katmanı ([TokenRefresher]) yenileme anahtarıyla sessizce yenisini alır.
 * Çıkışta iki anahtar ve kullanıcı bilgisi telefondan silinir.
 */
class SessionManager(
    private val store: LocalStore,
    private val cipher: TokenCipher,
    private val scope: CoroutineScope,
) {

    @Volatile
    private var token: String? = null

    @Volatile
    private var refresh: String? = null

    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    /** Giriş ekranında gösterilecek bilgi (ör. "Oturum süresi doldu"). */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    val currentToken: String? get() = token
    val currentRefreshToken: String? get() = refresh

    val currentUser: User? get() = (state.value as? AuthState.LoggedIn)?.user

    suspend fun restore() {
        val access = store.readEncryptedToken()?.let { cipher.decrypt(it) }
        val refreshToken = store.readEncryptedRefreshToken()?.let { cipher.decrypt(it) }
        val user = store.readUser()
        // Yenileme anahtarı varsa erişim anahtarının süresi dolmuş olsa da oturum sürer (ilk istekte yenilenir).
        // Yoksa (eski kurulum) süresi dolmuş anahtarla haritayı açıp sonra aniden çıkış yaptırmayız.
        val usable = access != null && (refreshToken != null || !isJwtExpired(access, System.currentTimeMillis() / 1000))
        if (usable && user != null) {
            token = access
            refresh = refreshToken
            _state.value = AuthState.LoggedIn(user)
        } else {
            if (access != null) _notice.value = SESSION_EXPIRED_MESSAGE
            clear()
        }
    }

    suspend fun signIn(newToken: String, newRefresh: String, user: User) {
        token = newToken
        refresh = newRefresh
        _notice.value = null
        store.saveEncryptedToken(cipher.encrypt(newToken))
        store.saveEncryptedRefreshToken(cipher.encrypt(newRefresh))
        store.saveUser(user)
        _state.value = AuthState.LoggedIn(user)
    }

    /** Ağ katmanı yeniledikten sonra çağırır: bellekte hemen, diskte arka planda güncellenir. */
    fun updateTokens(newToken: String, newRefresh: String) {
        token = newToken
        refresh = newRefresh
        scope.launch {
            store.saveEncryptedToken(cipher.encrypt(newToken))
            store.saveEncryptedRefreshToken(cipher.encrypt(newRefresh))
        }
    }

    suspend fun updateUser(user: User) {
        store.saveUser(user)
        if (state.value is AuthState.LoggedIn) _state.value = AuthState.LoggedIn(user)
    }

    suspend fun clear() {
        token = null
        refresh = null
        store.saveEncryptedToken(null)
        store.saveEncryptedRefreshToken(null)
        store.saveUser(null)
        _state.value = AuthState.LoggedOut
    }

    fun clearNotice() {
        _notice.value = null
    }

    /** Yenileme de reddedildiğinde ağ katmanından çağrılır: oturum kapanır, kullanıcıya nedeni söylenir. */
    fun expireNow() {
        if (state.value !is AuthState.LoggedIn) return
        _notice.value = SESSION_EXPIRED_MESSAGE
        token = null
        refresh = null
        _state.value = AuthState.LoggedOut
        scope.launch { clear() }
    }
}

/**
 * JWT'nin "exp" alanına bakar (imza doğrulanmaz; doğrulama sunucunun işi).
 * Okunamayan anahtar süresi dolmuş sayılır.
 */
fun isJwtExpired(jwt: String, nowEpochSeconds: Long, leewaySeconds: Long = 30): Boolean {
    val exp = runCatching {
        val payload = jwt.split(".")[1]
        val bytes = Base64.getUrlDecoder().decode(payload)
        Json.parseToJsonElement(String(bytes)).jsonObject["exp"]?.jsonPrimitive?.longOrNull
    }.getOrNull() ?: return true
    return nowEpochSeconds + leewaySeconds >= exp
}
