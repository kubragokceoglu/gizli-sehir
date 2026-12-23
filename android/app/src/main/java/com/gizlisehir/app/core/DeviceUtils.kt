package com.gizlisehir.app.core

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLEncoder
import kotlin.math.max

object ImageUtils {
    private const val MAX_SIDE = 1600
    private const val MAX_BYTES = 4 * 1024 * 1024

    /**
     * Seçilen/çekilen fotoğrafı yüklemeden önce küçültür ve JPEG'e çevirir.
     * Yeniden kodlama, fotoğraftaki EXIF bilgisini (konum dahil) de siler.
     */
    suspend fun compressForUpload(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val bitmap = decode(context, uri) ?: return@withContext null
            var quality = 85
            var bytes: ByteArray
            do {
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                bytes = out.toByteArray()
                quality -= 10
            } while (bytes.size > MAX_BYTES && quality > 40)
            bytes
        } catch (e: Exception) {
            null
        }
    }

    private fun decode(context: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            // ImageDecoder EXIF yönünü kendisi uygular
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = MAX_SIDE.toFloat() / max(w, h)
                if (scale < 1f) decoder.setTargetSize((w * scale).toInt(), (h * scale).toInt())
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    /** Kamera için geçici dosya (FileProvider ile paylaşılır). */
    fun newCameraUri(context: Context): Uri {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "photo_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
}

object WebLinks {
    /** Mekanı Google Haritalar'da arar (yüklüyse uygulamada, değilse tarayıcıda açılır). */
    fun googleMapsUrl(name: String, district: String?, province: String?): String =
        "https://www.google.com/maps/search/?api=1&query=" +
            URLEncoder.encode(listOfNotNull(name, district, province).joinToString(", "), "UTF-8")

    fun open(context: Context, url: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

object Directions {
    /** Önce cihazdaki harita uygulaması, yoksa tarayıcı. */
    fun open(context: Context, lat: Double, lng: Double, name: String): Boolean {
        val geo = Intent(Intent.ACTION_VIEW, "geo:$lat,$lng?q=$lat,$lng(${Uri.encode(name)})".toUri())
        return try {
            context.startActivity(geo)
            true
        } catch (e: ActivityNotFoundException) {
            val web = Intent(
                Intent.ACTION_VIEW,
                "https://www.openstreetmap.org/directions?engine=fossgis_osrm_foot&route=%3B$lat%2C$lng#map=16/$lat/$lng".toUri(),
            )
            try {
                context.startActivity(web)
                true
            } catch (e2: ActivityNotFoundException) {
                false
            }
        }
    }
}
