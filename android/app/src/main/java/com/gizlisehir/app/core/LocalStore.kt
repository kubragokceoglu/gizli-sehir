package com.gizlisehir.app.core

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.gizlisehir.app.data.model.SelectedRegion
import com.gizlisehir.app.data.model.User
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "gizlisehir")

/**
 * Cihazda tutulan küçük veriler (DataStore):
 * - şifreli JWT ve yenileme anahtarı (yalnızca TokenCipher ile şifrelenmiş halleri)
 * - giriş yapan kullanıcının adı/rolü (hassas değil, açılışı hızlandırmak için)
 * - son seçilen il/ilçe
 * Anlık konum hiçbir zaman kaydedilmez.
 */
class LocalStore(private val context: Context, private val json: Json) {

    private object Keys {
        val TOKEN = stringPreferencesKey("token_encrypted")
        val REFRESH = stringPreferencesKey("refresh_encrypted")
        val USER = stringPreferencesKey("user_json")
        val REGION = stringPreferencesKey("region_json")
        val LOCATION_ASKED = stringPreferencesKey("location_asked")
    }

    suspend fun readEncryptedToken(): String? = context.dataStore.data.first()[Keys.TOKEN]

    suspend fun saveEncryptedToken(value: String?) = edit(Keys.TOKEN, value)

    suspend fun readEncryptedRefreshToken(): String? = context.dataStore.data.first()[Keys.REFRESH]

    suspend fun saveEncryptedRefreshToken(value: String?) = edit(Keys.REFRESH, value)

    suspend fun readUser(): User? = context.dataStore.data.first()[Keys.USER]?.let {
        runCatching { json.decodeFromString<User>(it) }.getOrNull()
    }

    suspend fun saveUser(user: User?) = edit(Keys.USER, user?.let { json.encodeToString(User.serializer(), it) })

    val region: Flow<SelectedRegion?> = context.dataStore.data.map { prefs ->
        prefs[Keys.REGION]?.let { runCatching { json.decodeFromString<SelectedRegion>(it) }.getOrNull() }
    }

    suspend fun saveRegion(region: SelectedRegion) =
        edit(Keys.REGION, json.encodeToString(SelectedRegion.serializer(), region))

    /** Açılışta konum izni daha önce soruldu mu? (Reddeden kullanıcıya her açılışta yeniden sorulmaz.) */
    suspend fun wasLocationAsked(): Boolean = context.dataStore.data.first()[Keys.LOCATION_ASKED] != null

    suspend fun markLocationAsked() = edit(Keys.LOCATION_ASKED, "1")

    private suspend fun edit(key: Preferences.Key<String>, value: String?) {
        context.dataStore.edit { prefs -> if (value == null) prefs.remove(key) else prefs[key] = value }
    }
}
