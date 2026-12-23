package com.gizlisehir.app.data.api

import com.gizlisehir.app.data.model.AdminOverview
import com.gizlisehir.app.data.model.CheckIn
import com.gizlisehir.app.data.model.CheckInRequest
import com.gizlisehir.app.data.model.District
import com.gizlisehir.app.data.model.ExportData
import com.gizlisehir.app.data.model.GeoSearchItem
import com.gizlisehir.app.data.model.LocateResponse
import com.gizlisehir.app.data.model.LoginRequest
import com.gizlisehir.app.data.model.Passport
import com.gizlisehir.app.data.model.Photo
import com.gizlisehir.app.data.model.PlaceCreate
import com.gizlisehir.app.data.model.PlaceDetail
import com.gizlisehir.app.data.model.PlacePage
import com.gizlisehir.app.data.model.PlaceSummary
import com.gizlisehir.app.data.model.Profile
import com.gizlisehir.app.data.model.Province
import com.gizlisehir.app.data.model.ProvinceStat
import com.gizlisehir.app.data.model.Recommendation
import com.gizlisehir.app.data.model.RecommendationPage
import com.gizlisehir.app.data.model.RegisterRequest
import com.gizlisehir.app.data.model.Review
import com.gizlisehir.app.data.model.ReviewRequest
import com.gizlisehir.app.data.model.RoutePlan
import com.gizlisehir.app.data.model.RouteRequest
import com.gizlisehir.app.data.model.SimilarPlace
import com.gizlisehir.app.data.model.StatusRequest
import com.gizlisehir.app.data.model.SurveyRequest
import com.gizlisehir.app.data.model.Tag
import com.gizlisehir.app.data.model.RefreshRequest
import com.gizlisehir.app.data.model.TokenResponse
import com.gizlisehir.app.data.model.User
import okhttp3.MultipartBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

/** Backend uç noktaları. Tam liste: http://localhost:8000/docs */
interface GizliSehirApi {

    // Üyelik
    @POST("auth/register") suspend fun register(@Body body: RegisterRequest): TokenResponse
    @POST("auth/login") suspend fun login(@Body body: LoginRequest): TokenResponse
    @POST("auth/logout") suspend fun logout(@Body body: RefreshRequest)

    // Profil
    @GET("me") suspend fun profile(): Profile
    @POST("me/survey") suspend fun survey(@Body body: SurveyRequest): User
    @GET("me/favorites") suspend fun favorites(): List<PlaceSummary>
    @GET("me/checkins") suspend fun checkins(): List<CheckIn>
    @GET("me/reviews") suspend fun myReviews(): List<Review>
    @GET("me/suggestions") suspend fun mySuggestions(): List<PlaceSummary>
    @DELETE("me/suggestions/{id}") suspend fun withdrawSuggestion(@Path("id") id: Int)
    @GET("me/passport") suspend fun passport(): Passport
    @GET("me/export") suspend fun export(): ExportData
    @DELETE("me") suspend fun deleteAccount()

    // Coğrafya
    @GET("provinces") suspend fun provinces(): List<Province>
    @GET("provinces/{id}/districts") suspend fun districts(@Path("id") provinceId: Int): List<District>
    @GET("districts/{id}") suspend fun district(@Path("id") id: Int): District
    @POST("districts/{id}/load") suspend fun loadDistrict(@Path("id") id: Int): District
    @GET("geo/search") suspend fun searchRegions(@Query("q") q: String): List<GeoSearchItem>
    @GET("geo/locate") suspend fun locate(@Query("lat") lat: Double, @Query("lng") lng: Double): LocateResponse
    @GET("geo/default") suspend fun defaultRegion(): LocateResponse

    // Mekanlar
    @GET("tags") suspend fun tags(): List<Tag>

    @GET("places")
    suspend fun places(
        @Query("district_id") districtId: Int? = null,
        @Query("province_id") provinceId: Int? = null,
        @Query("q") q: String? = null,
        @Query("categories") categories: List<String> = emptyList(),
        @Query("tags") tags: List<String> = emptyList(),
        @Query("min_rating") minRating: Double? = null,
        @Query("min_price_score") minPriceScore: Double? = null,
        @Query("lat") lat: Double? = null,
        @Query("lng") lng: Double? = null,
        @Query("max_distance_m") maxDistanceM: Double? = null,
        @Query("sort") sort: String = "name",
        @Query("limit") limit: Int = 500,
    ): PlacePage

    @GET("places/{id}") suspend fun place(@Path("id") id: Int): PlaceDetail
    @GET("places/similar")
    suspend fun similar(@Query("name") name: String, @Query("lat") lat: Double, @Query("lng") lng: Double): List<SimilarPlace>
    @POST("places") suspend fun suggest(@Body body: PlaceCreate): PlaceSummary

    @Multipart
    @POST("places/{id}/photos")
    suspend fun uploadPhoto(@Path("id") id: Int, @Part file: MultipartBody.Part): Photo
    @DELETE("photos/{id}") suspend fun deletePhoto(@Path("id") id: Int)

    @POST("places/{id}/favorite") suspend fun addFavorite(@Path("id") id: Int)
    @DELETE("places/{id}/favorite") suspend fun removeFavorite(@Path("id") id: Int)

    // Yorum ve check-in
    @POST("places/{id}/reviews") suspend fun createReview(@Path("id") placeId: Int, @Body body: ReviewRequest): Review
    @PUT("reviews/{id}") suspend fun updateReview(@Path("id") id: Int, @Body body: ReviewRequest): Review
    @DELETE("reviews/{id}") suspend fun deleteReview(@Path("id") id: Int)
    @POST("places/{id}/checkins") suspend fun checkIn(@Path("id") placeId: Int, @Body body: CheckInRequest): CheckIn

    // Öneriler ve rota
    @GET("recommendations/for-you")
    suspend fun forYou(
        @Query("district_id") districtId: Int?,
        @Query("province_id") provinceId: Int?,
        @Query("lat") lat: Double?,
        @Query("lng") lng: Double?,
        @Query("mood") mood: String?,
        @Query("limit") limit: Int = 20,
    ): RecommendationPage

    @GET("recommendations/hidden")
    suspend fun hidden(
        @Query("district_id") districtId: Int?,
        @Query("province_id") provinceId: Int?,
        @Query("lat") lat: Double?,
        @Query("lng") lng: Double?,
    ): RecommendationPage

    @GET("recommendations/surprise")
    suspend fun surprise(
        @Query("district_id") districtId: Int?,
        @Query("province_id") provinceId: Int?,
        @Query("lat") lat: Double?,
        @Query("lng") lng: Double?,
    ): Recommendation

    @POST("routes/plan") suspend fun planRoute(@Body body: RouteRequest): RoutePlan

    // Admin
    @GET("admin/overview") suspend fun adminOverview(): AdminOverview
    @GET("admin/places") suspend fun adminPlaces(@Query("status") status: String = "pending"): List<PlaceSummary>
    @PUT("admin/places/{id}/status") suspend fun setPlaceStatus(@Path("id") id: Int, @Body body: StatusRequest): PlaceSummary
    @GET("admin/reviews") suspend fun adminReviews(@Query("include_demo") includeDemo: Boolean = false): List<Review>
    @DELETE("admin/reviews/{id}") suspend fun adminDeleteReview(@Path("id") id: Int)
    @GET("admin/stats") suspend fun adminStats(@Query("province_id") provinceId: Int? = null): List<ProvinceStat>
}
