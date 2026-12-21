package com.gizlisehir.app.core

import android.content.Context
import com.gizlisehir.app.BuildConfig
import com.gizlisehir.app.data.api.GizliSehirApi
import com.gizlisehir.app.data.local.AppDatabase
import com.gizlisehir.app.data.repository.AdminRepository
import com.gizlisehir.app.data.repository.AuthRepository
import com.gizlisehir.app.data.repository.GeoRepository
import com.gizlisehir.app.data.repository.PlaceRepository
import com.gizlisehir.app.data.repository.ProfileRepository
import com.gizlisehir.app.data.repository.RecommendationRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Elle bağımlılık enjeksiyonu (Hilt yerine). Uygulama boyunca tek örnek
 * nesneler burada bir kez oluşturulur ve ViewModel'lere verilir.
 */
class AppContainer(context: Context) {

    @OptIn(ExperimentalSerializationApi::class)
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        namingStrategy = JsonNamingStrategy.SnakeCase
    }

    /** Derlemede verilen adresler (yerel derlemede 127.0.0.1 ve 10.0.2.2); çalışan otomatik seçilir. */
    private val apiUrls: List<String> = BuildConfig.API_URLS.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    private val hostFallback = HostFallbackInterceptor(apiUrls)

    /** Retrofit'in temel adresi; istekler gerekirse [HostFallbackInterceptor] ile diğer adrese yönlenir. */
    val baseUrl: String = apiUrls.first()

    /** Uygulama ömrü boyunca yaşayan kapsam (ör. yenilenen anahtarı diske yazmak için). */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val localStore = LocalStore(context, json)
    val session = SessionManager(localStore, TokenCipher(), appScope)
    val locationProvider = LocationProvider(context)
    private val database = AppDatabase.create(context)

    /** Her isteğe "Authorization: Bearer <token>" ekler. 401 olursa [TokenRefresher] devreye girer. */
    private val authInterceptor = Interceptor { chain ->
        val token = session.currentToken
        val request = if (token != null) {
            chain.request().newBuilder().header("Authorization", "Bearer $token").build()
        } else {
            chain.request()
        }
        chain.proceed(request)
    }

    private val plainOkHttp: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(hostFallback)
        // Kısa bağlantı süresi: bir adres yanıt vermezse diğeri çabuk denensin
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val okHttp: OkHttpClient = plainOkHttp.newBuilder()
        .addInterceptor(authInterceptor)
        .authenticator(TokenRefresher(session, baseUrl, json, plainOkHttp))
        .apply {
            // Ağ günlüğü yalnızca debug'da: hızlı sürümde her istek loga yazılmaz
            if (BuildConfig.DEBUG) {
                addInterceptor(HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC })
            }
        }
        .build()

    private val api: GizliSehirApi = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(okHttp)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(GizliSehirApi::class.java)

    val authRepository = AuthRepository(api, session, database.cacheDao())
    val geoRepository = GeoRepository(api, localStore)
    val placeRepository = PlaceRepository(api, database.cacheDao())
    val recommendationRepository = RecommendationRepository(api)
    val profileRepository = ProfileRepository(api)
    val adminRepository = AdminRepository(api)

    /** "/media/..." gibi göreli adresleri tam adrese çevirir. */
    fun absoluteUrl(path: String?): String? = path?.let {
        if (it.startsWith("http")) it else hostFallback.activeBaseUrl.trimEnd('/') + "/" + it.trimStart('/')
    }
}
