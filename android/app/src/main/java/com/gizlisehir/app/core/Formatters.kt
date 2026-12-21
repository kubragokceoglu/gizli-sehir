package com.gizlisehir.app.core

import java.text.Normalizer
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Backend'deki normalize() ile aynı mantık: "İstanbul" = "istanbul", "Çankaya" = "cankaya". */
fun normalizeTr(text: String): String {
    val mapped = buildString {
        for (c in text) {
            append(
                when (c) {
                    'İ', 'I', 'ı' -> 'i'
                    'Ç', 'ç' -> 'c'
                    'Ğ', 'ğ' -> 'g'
                    'Ö', 'ö' -> 'o'
                    'Ş', 'ş' -> 's'
                    'Ü', 'ü' -> 'u'
                    else -> c
                },
            )
        }
    }
    val noAccents = Normalizer.normalize(mapped, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    return noAccents.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()
}

fun formatDistance(meters: Double?): String? {
    if (meters == null) return null
    return if (meters < 1000) {
        "${((meters / 50.0).roundToInt() * 50).coerceAtLeast(50)} m"
    } else {
        String.format(Locale.forLanguageTag("tr"), "%.1f km", meters / 1000)
    }
}

fun formatRating(value: Double?): String =
    value?.let { String.format(Locale.forLanguageTag("tr"), "%.1f", it) } ?: "–"

fun formatMinutes(minutes: Double): String {
    val total = minutes.roundToInt()
    val h = total / 60
    val m = total % 60
    return when {
        minutes > 0 && total == 0 -> "1 dk'dan az"
        h == 0 -> "$m dk"
        m == 0 -> "$h sa"
        else -> "$h sa $m dk"
    }
}

/** Kuş uçuşu mesafe (metre), backend ile aynı Haversine formülü. */
private val OSM_DAYS = mapOf(
    "Mo" to "Pzt", "Tu" to "Sal", "We" to "Çar", "Th" to "Per", "Fr" to "Cum", "Sa" to "Cmt", "Su" to "Paz",
    "PH" to "resmî tatil",
)

/**
 * OSM opening_hours biçimini Türkçe okunur hâle getirir.
 * "Mo-We 10:00-23:00; Th-Su 09:00-23:00" → "Pzt–Çar 10:00–23:00 · Per–Paz 09:00–23:00"
 * Tanınmayan ifadeler olduğu gibi bırakılır (bilgi kaybolmaz).
 */
fun formatOpeningHours(raw: String?): String? {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (text == "24/7") return "7/24 açık"
    return text.split(";").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ") { part ->
        part.replace(Regex("\\b(Mo|Tu|We|Th|Fr|Sa|Su|PH)\\b")) { OSM_DAYS.getValue(it.value) }
            .replace(Regex("\\b(off|closed)\\b"), "kapalı")
            .replace(Regex("(?<=[0-9A-Za-zçğıöşüÇĞİÖŞÜ])-(?=[0-9A-Za-zçğıöşüÇĞİÖŞÜ])"), "–")
    }
}

fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val r = 6_371_000.0
    val p1 = Math.toRadians(lat1)
    val p2 = Math.toRadians(lat2)
    val dp = Math.toRadians(lat2 - lat1)
    val dl = Math.toRadians(lng2 - lng1)
    val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
    return 2 * r * asin(sqrt(a))
}

object Categories {
    val all = listOf("cafe", "museum", "gallery", "historic", "culture")

    fun name(category: String): String = when (category) {
        "cafe" -> "Kafe"
        "museum" -> "Müze"
        "gallery" -> "Galeri"
        "historic" -> "Tarihi yapı"
        "culture" -> "Kültür merkezi"
        else -> category
    }

    fun emoji(category: String): String = when (category) {
        "cafe" -> "☕"
        "museum" -> "🏛"
        "gallery" -> "🎨"
        "historic" -> "🏰"
        "culture" -> "🎭"
        else -> "📍"
    }

    /** Harita işaretçi renkleri (ARGB) */
    fun color(category: String): Int = when (category) {
        "cafe" -> 0xFFB4481A.toInt()
        "museum" -> 0xFF2F5D62.toInt()
        "gallery" -> 0xFF7A4E9C.toInt()
        "historic" -> 0xFF8A6D1F.toInt()
        "culture" -> 0xFF2D6A9F.toInt()
        else -> 0xFF555555.toInt()
    }
}

object Tags {
    val names = linkedMapOf(
        "sessiz" to "Sessiz",
        "manzarali" to "Manzaralı",
        "tarihi" to "Tarihi",
        "sanat" to "Sanat",
        "calismaya-uygun" to "Çalışmaya uygun",
        "ekonomik" to "Ekonomik",
        "evcil-hayvan-dostu" to "Evcil hayvan dostu",
        "acik-hava" to "Açık hava",
        "engelsiz" to "Engelsiz erişim",
        "kitap" to "Kitap ve okuma",
    )

    fun name(slug: String) = names[slug] ?: slug

    /** Etiket adı; tahmine dayalıysa "(tahmini)" eklenir ki doğrulanmış bilgiyle karışmasın. */
    fun label(slug: String, inferred: Collection<String>) = if (slug in inferred) "${name(slug)} (tahmini)" else name(slug)

    // Room önbelleğinde etiketler virgülle saklanır; tahmini olanlar "~" ile işaretlenir (şema değişmeden).
    fun encode(tags: List<String>, inferred: List<String>) =
        tags.joinToString(",") { if (it in inferred) "$it~" else it }

    /** encode'un tersi: (etiketler, tahmini olanlar). */
    fun decode(text: String): Pair<List<String>, List<String>> {
        val parts = text.split(",").filter { it.isNotBlank() }
        return parts.map { it.removeSuffix("~") } to parts.filter { it.endsWith("~") }.map { it.removeSuffix("~") }
    }
}
