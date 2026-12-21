package com.gizlisehir.app.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.gizlisehir.app.core.Tags
import androidx.room.Transaction
import com.gizlisehir.app.data.model.PlaceSummary

/**
 * Çevrimdışı önbellek (Room). Sunucuya ulaşılamadığında son görülen mekanlar ve
 * favoriler buradan gösterilir. Token veya parola burada TUTULMAZ.
 */
@Entity(tableName = "cached_places")
data class CachedPlace(
    @PrimaryKey val id: Int,
    val districtId: Int?,
    val name: String,
    val category: String,
    val lat: Double,
    val lng: Double,
    val tags: String,
    val rating: Double?,
    val reviewCount: Int,
    val badge: String?,
    val photoUrl: String?,
    val cachedAt: Long,
)

@Entity(tableName = "cached_favorites")
data class CachedFavorite(
    @PrimaryKey val placeId: Int,
    val name: String,
    val category: String,
    val lat: Double,
    val lng: Double,
    val tags: String,
    val rating: Double?,
    val reviewCount: Int,
    val photoUrl: String?,
)

fun PlaceSummary.toCached(now: Long) = CachedPlace(
    id, districtId, name, category, lat, lng, Tags.encode(tags, inferredTags), rating, reviewCount, badge, photoUrl, now,
)

fun CachedPlace.toSummary(): PlaceSummary {
    val (tagList, inferred) = Tags.decode(tags)
    return PlaceSummary(
        id = id, name = name, category = category, lat = lat, lng = lng, districtId = districtId,
        tags = tagList, inferredTags = inferred, rating = rating, reviewCount = reviewCount,
        badge = badge, photoUrl = photoUrl,
    )
}

fun PlaceSummary.toFavorite() =
    CachedFavorite(id, name, category, lat, lng, Tags.encode(tags, inferredTags), rating, reviewCount, photoUrl)

fun CachedFavorite.toSummary(): PlaceSummary {
    val (tagList, inferred) = Tags.decode(tags)
    return PlaceSummary(
        id = placeId, name = name, category = category, lat = lat, lng = lng,
        tags = tagList, inferredTags = inferred, rating = rating, reviewCount = reviewCount, photoUrl = photoUrl,
    )
}

@Dao
interface CacheDao {
    @Query("SELECT * FROM cached_places WHERE districtId IN (:districtIds) ORDER BY name")
    suspend fun placesIn(districtIds: List<Int>): List<CachedPlace>

    @Query("DELETE FROM cached_places WHERE districtId = :districtId")
    suspend fun clearDistrict(districtId: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaces(items: List<CachedPlace>)

    @Transaction
    suspend fun replaceDistrict(districtId: Int, items: List<CachedPlace>) {
        clearDistrict(districtId)
        insertPlaces(items)
    }

    @Query("SELECT * FROM cached_favorites ORDER BY name")
    suspend fun favorites(): List<CachedFavorite>

    @Query("DELETE FROM cached_favorites")
    suspend fun clearFavorites()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavorites(items: List<CachedFavorite>)

    @Transaction
    suspend fun replaceFavorites(items: List<CachedFavorite>) {
        clearFavorites()
        insertFavorites(items)
    }

    @Query("DELETE FROM cached_places")
    suspend fun clearPlaces()
}

@Database(entities = [CachedPlace::class, CachedFavorite::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "gizlisehir-cache.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
