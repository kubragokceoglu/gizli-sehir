package com.gizlisehir.app.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// JSON alan adları snake_case; Json { namingStrategy = SnakeCase } ile otomatik eşlenir.

// ---------------------------------------------------------------- Üyelik

@Serializable
data class RegisterRequest(val name: String, val email: String, val password: String)

@Serializable
data class LoginRequest(val email: String, val password: String)

@Serializable
data class DistrictRef(val id: Int, val name: String, val provinceId: Int, val provinceName: String)

@Serializable
data class User(
    val id: Int,
    val name: String,
    val email: String,
    val role: String,
    val surveyDone: Boolean,
    val homeDistrict: DistrictRef? = null,
    val createdAt: String? = null,
) {
    val isAdmin: Boolean get() = role == "admin"
}

@Serializable
data class TokenResponse(val accessToken: String, val refreshToken: String, val expiresIn: Int, val user: User)

@Serializable
data class RefreshRequest(val refreshToken: String)

@Serializable
data class Preference(val slug: String, val name: String, val weight: Double)

@Serializable
data class Profile(
    val user: User,
    val preferences: List<Preference>,
    val favoriteCount: Int,
    val checkinCount: Int,
    val reviewCount: Int,
)

@Serializable
data class SurveyRequest(
    val interests: List<String>,
    val placeTypes: List<String>,
    val atmosphere: String?,
    val budget: String?,
    val homeDistrictId: Int?,
)

// ---------------------------------------------------------------- Coğrafya

@Serializable
data class Province(
    val id: Int,
    val name: String,
    val lat: Double,
    val lng: Double,
    val minLat: Double,
    val minLng: Double,
    val maxLat: Double,
    val maxLng: Double,
    val loadedDistrictCount: Int = 0,
    val districtCount: Int = 0,
)

@Serializable
data class District(
    val id: Int,
    val provinceId: Int,
    val name: String,
    val lat: Double,
    val lng: Double,
    val minLat: Double,
    val minLng: Double,
    val maxLat: Double,
    val maxLng: Double,
    val loadStatus: String,
    val loadedAt: String? = null,
)

@Serializable
data class GeoSearchItem(
    val kind: String,
    val provinceId: Int,
    val provinceName: String,
    val districtId: Int? = null,
    val districtName: String? = null,
)

@Serializable
data class LocateResponse(
    val inTurkey: Boolean,
    val province: Province? = null,
    val district: District? = null,
    val message: String? = null,
)

/** Cihazda hatırlanan seçim. districtId null ise "Tüm ilçeler". */
@Serializable
data class SelectedRegion(
    val provinceId: Int,
    val provinceName: String,
    val districtId: Int?,
    val districtName: String?,
    val minLat: Double,
    val minLng: Double,
    val maxLat: Double,
    val maxLng: Double,
    val centerLat: Double,
    val centerLng: Double,
) {
    val label: String get() = "$provinceName / ${districtName ?: "Tüm ilçeler"}"

    companion object {
        fun of(province: Province, district: District?): SelectedRegion = if (district != null) {
            SelectedRegion(
                province.id, province.name, district.id, district.name,
                district.minLat, district.minLng, district.maxLat, district.maxLng, district.lat, district.lng,
            )
        } else {
            SelectedRegion(
                province.id, province.name, null, null,
                province.minLat, province.minLng, province.maxLat, province.maxLng, province.lat, province.lng,
            )
        }
    }
}

// ---------------------------------------------------------------- Mekan

@Serializable
data class Tag(val id: Int, val slug: String, val name: String)

@Serializable
data class PlaceSummary(
    val id: Int,
    val name: String,
    val category: String,
    val lat: Double,
    val lng: Double,
    val districtId: Int? = null,
    val tags: List<String> = emptyList(),
    // tags içinden tahmine dayalı olanlar (ad veya yakındaki seyir noktası); arayüzde "(tahmini)" yazılır
    val inferredTags: List<String> = emptyList(),
    val rating: Double? = null,
    val reviewCount: Int = 0,
    val priceLevel: Int? = null,
    val distanceM: Double? = null,
    val badge: String? = null,
    val status: String = "approved",
    val photoUrl: String? = null,
)

@Serializable
data class PlacePage(
    val items: List<PlaceSummary>,
    val total: Int,
    val truncated: Boolean,
    val districtStatus: String? = null,
)

@Serializable
data class Ratings(
    val count: Int,
    val average: Double? = null,
    val ambiance: Double? = null,
    val price: Double? = null,
    val quietness: Double? = null,
    val service: Double? = null,
)

@Serializable
data class Photo(val id: Int, val url: String, val uploadedBy: Int? = null, val isMine: Boolean = false)

/** Vikipedi özeti ve Wikimedia Commons fotoğrafı; kaynak ve lisansıyla birlikte gösterilir. */
@Serializable
data class WikiInfo(
    val summary: String? = null,
    val summaryUrl: String? = null,
    val summaryLicense: String? = null,
    val imageUrl: String? = null,
    val imagePageUrl: String? = null,
    val imageAuthor: String? = null,
    val imageLicense: String? = null,
) {
    /** "Fotoğraf: Ayşe Yılmaz · CC BY-SA 4.0 · Wikimedia Commons" */
    val imageCredit: String
        get() = listOfNotNull("Fotoğraf: ${imageAuthor ?: "yazar belirtilmemiş"}", imageLicense, "Wikimedia Commons").joinToString(" · ")
}

@Serializable
data class Review(
    val id: Int,
    val userId: Int,
    val userName: String,
    val placeId: Int,
    val ambiance: Int,
    val price: Int,
    val quietness: Int,
    val service: Int,
    val average: Double,
    val comment: String? = null,
    val isDemo: Boolean = false,
    val visited: Boolean = false,
    val createdAt: String,
    val updatedAt: String? = null,
)

@Serializable
data class PlaceDetail(
    val id: Int,
    val name: String,
    val category: String,
    val categoryName: String,
    val description: String? = null,
    val lat: Double,
    val lng: Double,
    val address: String? = null,
    val openingHours: String? = null,
    val priceLevel: Int? = null,
    val website: String? = null,
    val districtId: Int? = null,
    val districtName: String? = null,
    val provinceName: String? = null,
    val status: String,
    val source: String,
    val tags: List<Tag> = emptyList(),
    val derivedTags: List<String> = emptyList(),
    val inferredTags: List<String> = emptyList(),
    val ratings: Ratings,
    val hiddenScore: Double? = null,
    val badge: String? = null,
    val photos: List<Photo> = emptyList(),
    val wiki: WikiInfo? = null,
    val reviews: List<Review> = emptyList(),
    val isFavorite: Boolean = false,
    val myReviewId: Int? = null,
    val visitedByMe: Boolean = false,
)

@Serializable
data class PlaceCreate(
    val name: String,
    val category: String,
    val lat: Double,
    val lng: Double,
    val description: String?,
    val address: String?,
    val tagSlugs: List<String>,
)

@Serializable
data class SimilarPlace(val id: Int, val name: String, val distanceM: Double, val status: String)

@Serializable
data class ReviewRequest(
    val ambiance: Int,
    val price: Int,
    val quietness: Int,
    val service: Int,
    val comment: String?,
)

@Serializable
data class CheckInRequest(val lat: Double, val lng: Double)

@Serializable
data class CheckIn(
    val id: Int,
    val placeId: Int,
    val placeName: String,
    val category: String,
    val createdAt: String,
    val distanceM: Double? = null,
)

// ---------------------------------------------------------------- Öneri ve rota

@Serializable
data class Recommendation(
    val place: PlaceSummary,
    val score: Double,
    val components: Map<String, Double?> = emptyMap(),
    val weightsUsed: Map<String, Double> = emptyMap(),
    val explanation: String,
)

@Serializable
data class Weather(
    val temperature: Double,
    val code: Int,
    val isWet: Boolean,
    val description: String,
)

@Serializable
data class RecommendationPage(
    val items: List<Recommendation>,
    val weather: Weather? = null,
    val usedLocation: Boolean,
    val message: String? = null,
)

@Serializable
data class RouteRequest(
    val districtId: Int?,
    val provinceId: Int?,
    val stopCount: Int,
    val startLat: Double,
    val startLng: Double,
    val tagSlugs: List<String>,
    val categories: List<String>,
)

@Serializable
data class RouteStop(
    val order: Int,
    val place: PlaceSummary,
    val walkM: Double,
    val walkMin: Double,
    val visitMin: Int,
    val arriveAtMin: Double,
    // Seçilen ilgi alanlarından bu mekanda olan / bilgisi olmayanlar (etiket slug'ları)
    val matchedTags: List<String> = emptyList(),
    val missingTags: List<String> = emptyList(),
    val inferredTags: List<String> = emptyList(),
)

@Serializable
data class RoutePlan(
    val stops: List<RouteStop>,
    val totalWalkM: Double,
    val totalMin: Double,
    val stopCount: Int,
    val note: String,
)

// ---------------------------------------------------------------- Pasaport

@Serializable
data class Badge(val code: String, val title: String, val description: String, val earned: Boolean)

@Serializable
data class Stamp(val districtId: Int, val district: String, val province: String, val visits: Int)

@Serializable
data class PassportStats(
    val total: Int,
    val places: Int,
    val districts: Int,
    val culture: Int,
    val cafe: Int,
    val historic: Int,
)

@Serializable
data class Passport(val stats: PassportStats, val badges: List<Badge>, val stamps: List<Stamp>)

// ---------------------------------------------------------------- Admin

@Serializable
data class StatusRequest(val status: String)

@Serializable
data class AdminOverview(
    val users: Int,
    val places: Int,
    val pendingPlaces: Int,
    val reviews: Int,
    val demoReviews: Int,
    val loadedDistricts: Int,
)

@Serializable
data class DistrictStat(
    val districtId: Int,
    val districtName: String,
    val loadStatus: String,
    val places: Int,
    val pending: Int,
    val reviews: Int,
    val users: Int,
)

@Serializable
data class ProvinceStat(
    val provinceId: Int,
    val provinceName: String,
    val places: Int,
    val pending: Int,
    val reviews: Int,
    val users: Int,
    val districts: List<DistrictStat>,
)

typealias ExportData = JsonObject
