package com.gizlisehir.app.data.repository

import com.gizlisehir.app.core.AppError
import com.gizlisehir.app.core.LocalStore
import com.gizlisehir.app.core.SessionManager
import com.gizlisehir.app.core.apiCall
import com.gizlisehir.app.data.api.GizliSehirApi
import com.gizlisehir.app.data.local.CacheDao
import com.gizlisehir.app.data.local.toCached
import com.gizlisehir.app.data.local.toFavorite
import com.gizlisehir.app.data.local.toSummary
import com.gizlisehir.app.data.model.CheckInRequest
import com.gizlisehir.app.data.model.District
import com.gizlisehir.app.data.model.LoginRequest
import com.gizlisehir.app.data.model.PlaceCreate
import com.gizlisehir.app.data.model.PlacePage
import com.gizlisehir.app.data.model.PlaceSummary
import com.gizlisehir.app.data.model.Province
import com.gizlisehir.app.data.model.RefreshRequest
import com.gizlisehir.app.data.model.RegisterRequest
import com.gizlisehir.app.data.model.ReviewRequest
import com.gizlisehir.app.data.model.RouteRequest
import com.gizlisehir.app.data.model.SelectedRegion
import com.gizlisehir.app.data.model.StatusRequest
import com.gizlisehir.app.data.model.SurveyRequest
import com.gizlisehir.app.data.model.User
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

class AuthRepository(
    private val api: GizliSehirApi,
    private val session: SessionManager,
    private val cache: CacheDao,
) {
    suspend fun login(email: String, password: String): Result<User> =
        apiCall { api.login(LoginRequest(email.trim(), password)) }.onSuccess { session.signIn(it.accessToken, it.refreshToken, it.user) }.map { it.user }

    suspend fun register(name: String, email: String, password: String): Result<User> =
        apiCall { api.register(RegisterRequest(name.trim(), email.trim(), password)) }
            .onSuccess { session.signIn(it.accessToken, it.refreshToken, it.user) }.map { it.user }

    /** Çıkış: sunucudaki yenileme anahtarı geçersiz kılınır; token ve kullanıcıya özel önbellek telefondan silinir. */
    suspend fun logout(notifyServer: Boolean = true) {
        // Sunucuya ulaşılamasa da telefondaki oturum yine kapanır
        session.currentRefreshToken?.takeIf { notifyServer }?.let { r -> apiCall { api.logout(RefreshRequest(r)) } }
        cache.clearFavorites()
        session.clear()
    }

    suspend fun submitSurvey(request: SurveyRequest): Result<User> =
        apiCall { api.survey(request) }.onSuccess { session.updateUser(it) }

    suspend fun refreshProfile() = apiCall { api.profile() }.onSuccess { session.updateUser(it.user) }

    suspend fun deleteAccount(): Result<Unit> = apiCall { api.deleteAccount() }.onSuccess { logout(notifyServer = false) }
}

class GeoRepository(private val api: GizliSehirApi, private val store: LocalStore) {
    private var provincesCache: List<Province>? = null
    private val districtsCache = mutableMapOf<Int, List<District>>()

    val selectedRegion: Flow<SelectedRegion?> = store.region

    private var autoLocateDone = false

    /** Bölge, uygulama her açıldığında bir kez konumdan seçilir; sonrasında elle yapılan seçime dokunulmaz. */
    fun takeAutoLocate(): Boolean = !autoLocateDone.also { autoLocateDone = true }

    /** Açılışta konum izni yalnızca bir kez istenir. true: şimdi sorulabilir. */
    suspend fun takeLocationPrompt(): Boolean = !store.wasLocationAsked().also { store.markLocationAsked() }

    suspend fun select(region: SelectedRegion) = store.saveRegion(region)

    /** İlk açılışta seçim yoksa varsayılan bölgeyi (Ankara / Çankaya) seçer. */
    suspend fun ensureRegion(): SelectedRegion? {
        store.region.first()?.let { return it }
        val res = apiCall { api.defaultRegion() }.getOrNull() ?: return null
        val province = res.province ?: return null
        return SelectedRegion.of(province, res.district).also { store.saveRegion(it) }
    }

    suspend fun provinces(force: Boolean = false): Result<List<Province>> {
        if (!force) provincesCache?.let { return Result.success(it) }
        return apiCall { api.provinces() }.onSuccess { provincesCache = it }
    }

    suspend fun districts(provinceId: Int): Result<List<District>> {
        districtsCache[provinceId]?.let { return Result.success(it) }
        return apiCall { api.districts(provinceId) }.onSuccess { districtsCache[provinceId] = it }
    }

    suspend fun district(id: Int) = apiCall { api.district(id) }
    suspend fun startLoading(id: Int) = apiCall { api.loadDistrict(id) }.onSuccess { districtsCache.clear() }
    suspend fun search(q: String) = apiCall { api.searchRegions(q) }
    suspend fun locate(lat: Double, lng: Double) = apiCall { api.locate(lat, lng) }
    suspend fun defaultRegion() = apiCall { api.defaultRegion() }
}

data class PlaceFilter(
    val query: String = "",
    val categories: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
    val minRating: Double? = null,
    val minPriceScore: Double? = null,
    val maxDistanceM: Double? = null,
    val sort: String = "name",
) {
    val activeCount: Int
        get() = categories.size + tags.size + listOfNotNull(minRating, minPriceScore, maxDistanceM).size
}

/** Ağdan gelen veri ya da (çevrimdışıyken) Room önbelleğinden gelen veri. */
data class Cached<T>(val data: T, val fromCache: Boolean)

class PlaceRepository(private val api: GizliSehirApi, private val cache: CacheDao) {

    suspend fun places(
        region: SelectedRegion,
        filter: PlaceFilter,
        lat: Double?,
        lng: Double?,
    ): Result<Cached<PlacePage>> {
        val result = apiCall {
            api.places(
                districtId = region.districtId,
                provinceId = if (region.districtId == null) region.provinceId else null,
                q = filter.query.takeIf { it.isNotBlank() },
                categories = filter.categories.toList(),
                tags = filter.tags.toList(),
                minRating = filter.minRating,
                minPriceScore = filter.minPriceScore,
                lat = lat, lng = lng,
                maxDistanceM = filter.maxDistanceM.takeIf { lat != null },
                sort = if (filter.sort == "distance" && lat == null) "name" else filter.sort,
            )
        }
        result.onSuccess { page ->
            // Filtresiz ilçe listesini önbelleğe al (sınıra takılmışsa ilk sayfa yine de çevrimdışı işe yarar)
            if (region.districtId != null && filter.activeCount == 0 && filter.query.isBlank()) {
                cache.replaceDistrict(region.districtId, page.items.map { it.toCached(System.currentTimeMillis()) })
            }
        }
        return result.fold(
            onSuccess = { Result.success(Cached(it, fromCache = false)) },
            onFailure = { error ->
                val offline = (error as? AppError)?.offline == true
                val districtId = region.districtId
                if (offline && districtId != null) {
                    val cached = cache.placesIn(listOf(districtId)).map { it.toSummary() }
                    if (cached.isNotEmpty()) {
                        return Result.success(Cached(PlacePage(cached, cached.size, false, "loaded"), fromCache = true))
                    }
                }
                Result.failure(error)
            },
        )
    }

    suspend fun detail(id: Int) = apiCall { api.place(id) }
    suspend fun tags() = apiCall { api.tags() }
    suspend fun similar(name: String, lat: Double, lng: Double) = apiCall { api.similar(name, lat, lng) }
    suspend fun suggest(body: PlaceCreate) = apiCall { api.suggest(body) }

    suspend fun uploadPhoto(placeId: Int, jpeg: ByteArray) = apiCall {
        val part = MultipartBody.Part.createFormData(
            "file", "photo.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()),
        )
        api.uploadPhoto(placeId, part)
    }

    suspend fun deletePhoto(id: Int) = apiCall { api.deletePhoto(id) }

    suspend fun setFavorite(placeId: Int, favorite: Boolean) =
        apiCall { if (favorite) api.addFavorite(placeId) else api.removeFavorite(placeId) }

    suspend fun favorites(): Result<Cached<List<PlaceSummary>>> = apiCall { api.favorites() }.fold(
        onSuccess = { list ->
            cache.replaceFavorites(list.map { it.toFavorite() })
            Result.success(Cached(list, false))
        },
        onFailure = { error ->
            if ((error as? AppError)?.offline == true) {
                Result.success(Cached(cache.favorites().map { it.toSummary() }, true))
            } else {
                Result.failure(error)
            }
        },
    )

    suspend fun createReview(placeId: Int, body: ReviewRequest) = apiCall { api.createReview(placeId, body) }
    suspend fun updateReview(id: Int, body: ReviewRequest) = apiCall { api.updateReview(id, body) }
    suspend fun deleteReview(id: Int) = apiCall { api.deleteReview(id) }
    suspend fun checkIn(placeId: Int, lat: Double, lng: Double) = apiCall { api.checkIn(placeId, CheckInRequest(lat, lng)) }
}

class RecommendationRepository(private val api: GizliSehirApi) {
    suspend fun forYou(region: SelectedRegion, lat: Double?, lng: Double?, mood: String?) = apiCall {
        api.forYou(region.districtId, region.provinceId.takeIf { region.districtId == null }, lat, lng, mood)
    }

    suspend fun hidden(region: SelectedRegion, lat: Double?, lng: Double?) = apiCall {
        api.hidden(region.districtId, region.provinceId.takeIf { region.districtId == null }, lat, lng)
    }

    suspend fun surprise(region: SelectedRegion, lat: Double?, lng: Double?) = apiCall {
        api.surprise(region.districtId, region.provinceId.takeIf { region.districtId == null }, lat, lng)
    }

    suspend fun planRoute(body: RouteRequest) = apiCall { api.planRoute(body) }
}

class ProfileRepository(private val api: GizliSehirApi) {
    suspend fun profile() = apiCall { api.profile() }
    suspend fun checkins() = apiCall { api.checkins() }
    suspend fun myReviews() = apiCall { api.myReviews() }
    suspend fun mySuggestions() = apiCall { api.mySuggestions() }
    suspend fun withdrawSuggestion(id: Int) = apiCall { api.withdrawSuggestion(id) }
    suspend fun passport() = apiCall { api.passport() }
    suspend fun export() = apiCall { api.export() }
}

class AdminRepository(private val api: GizliSehirApi) {
    suspend fun overview() = apiCall { api.adminOverview() }
    suspend fun places(status: String) = apiCall { api.adminPlaces(status) }
    suspend fun setStatus(id: Int, status: String) = apiCall { api.setPlaceStatus(id, StatusRequest(status)) }
    suspend fun reviews(includeDemo: Boolean) = apiCall { api.adminReviews(includeDemo) }
    suspend fun deleteReview(id: Int) = apiCall { api.adminDeleteReview(id) }
    suspend fun stats(provinceId: Int?) = apiCall { api.adminStats(provinceId) }
}
