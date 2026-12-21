package com.gizlisehir.app.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.io.IOException

/** Ağ hatası: kullanıcıya gösterilecek Türkçe mesaj ve çevrimdışı olup olmadığı. */
class AppError(message: String, val code: Int? = null, val offline: Boolean = false) : Exception(message)

private val errorJson = Json { ignoreUnknownKeys = true }

/** Backend'in {"detail": "..."} yanıtından Türkçe mesajı çıkarır. */
fun parseErrorBody(body: String?, code: Int): String {
    val fallback = when (code) {
        401 -> "Oturum süresi doldu, lütfen tekrar giriş yapın."
        403 -> "Bu işlem için yetkiniz yok."
        404 -> "Aradığınız kayıt bulunamadı."
        413 -> "Dosya çok büyük."
        in 500..599 -> "Sunucuda bir hata oluştu. Biraz sonra tekrar deneyin."
        else -> "İstek tamamlanamadı (kod $code)."
    }
    if (body.isNullOrBlank()) return fallback
    return try {
        when (val detail = (errorJson.parseToJsonElement(body) as? JsonObject)?.get("detail")) {
            is JsonPrimitive -> detail.content
            is JsonArray -> detail.joinToString("; ") {
                ((it as? JsonObject)?.get("msg")?.jsonPrimitive?.content) ?: it.toString()
            }
            else -> fallback
        }
    } catch (e: Exception) {
        fallback
    }
}

/** Retrofit çağrısını güvenle çalıştırır; istisnaları Türkçe AppError'a çevirir. */
suspend fun <T> apiCall(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: HttpException) {
    val body = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
    Result.failure(AppError(parseErrorBody(body, e.code()), e.code()))
} catch (e: IOException) {
    Result.failure(
        AppError(
            "Sunucuya ulaşılamadı. İnternet bağlantınızı ve sunucunun çalıştığını kontrol edin.",
            offline = true,
        ),
    )
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(AppError("Beklenmeyen bir hata oluştu: ${e.localizedMessage ?: e.javaClass.simpleName}"))
}

val Throwable.userMessage: String get() = message ?: "Bilinmeyen hata"
