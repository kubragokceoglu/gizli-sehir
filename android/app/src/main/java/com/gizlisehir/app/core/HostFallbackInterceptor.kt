package com.gizlisehir.app.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException

/**
 * Yerel backend'e birden çok yoldan ulaşmayı dener ve çalışanı hatırlar.
 *
 * Emülatör bilgisayara iki yoldan ulaşabilir:
 *  - 127.0.0.1 → yalnızca "adb reverse tcp:8000 tcp:8000" kuruluysa (emülatör yeniden başlayınca silinir)
 *  - 10.0.2.2  → emülatörün standart adresi (bazı ağlarda/imajlarda zaman aşımına uğruyor)
 * Biri çalışmazsa istek diğerine gönderilir. Yalnızca bağlantı HİÇ kurulamadığında tekrar denenir;
 * istek sunucuya ulaşmadığı için POST gibi istekleri tekrarlamak da güvenlidir.
 */
class HostFallbackInterceptor(candidates: List<String>) : Interceptor {

    private val hosts: List<HttpUrl> = candidates.map { it.trim().toHttpUrl() }

    @Volatile
    private var activeIndex = 0

    /** Şu an çalıştığı bilinen adres (ör. "http://10.0.2.2:8000/"). */
    val activeBaseUrl: String get() = hosts[activeIndex].toString()

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        if (hosts.size < 2 || hosts.none { it.sameServer(original.url) }) return chain.proceed(original)

        val start = activeIndex
        var lastError: IOException? = null
        for (step in hosts.indices) {
            val index = (start + step) % hosts.size
            val target = hosts[index]
            val url = original.url.newBuilder().scheme(target.scheme).host(target.host).port(target.port).build()
            try {
                val response = chain.proceed(original.newBuilder().url(url).build())
                activeIndex = index
                return response
            } catch (e: IOException) {
                if (!isConnectFailure(e)) throw e // istek gitti ama yanıt gelmedi: tekrarlama
                lastError = e
            }
        }
        throw lastError ?: IOException("Sunucuya ulaşılamadı")
    }

    private fun HttpUrl.sameServer(other: HttpUrl) = host == other.host && port == other.port
}

/** Bağlantı kurulamadı mı (istek sunucuya hiç gitmedi mi)? */
internal fun isConnectFailure(e: IOException): Boolean = when (e) {
    is ConnectException, is NoRouteToHostException -> true
    is SocketTimeoutException -> e.message.orEmpty().contains("connect", ignoreCase = true)
    else -> false
}
