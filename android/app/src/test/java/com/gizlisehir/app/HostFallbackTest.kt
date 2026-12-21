package com.gizlisehir.app

import com.gizlisehir.app.core.HostFallbackInterceptor
import com.gizlisehir.app.core.isConnectFailure
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.ServerSocket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

class HostFallbackTest {

    /** Her bağlantıya "200 ok" dönen küçük bir HTTP sunucusu (ek kütüphane gerekmesin diye elle). */
    private fun startServer(requests: Int): ServerSocket {
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            repeat(requests) {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (reader.readLine().orEmpty().isNotEmpty()) Unit // istek başlıklarını oku
                    socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".toByteArray())
                }
            }
        }
        return server
    }

    /** Kapalı bir port: bağlanmaya çalışınca hemen "connection refused" alınır. */
    private fun closedPort(): Int = ServerSocket(0).use { it.localPort }

    @Test
    fun switchesToWorkingHostAndRemembersIt() {
        val server = startServer(requests = 2)
        val dead = "http://127.0.0.1:${closedPort()}/"
        val alive = "http://127.0.0.1:${server.localPort}/"
        val fallback = HostFallbackInterceptor(listOf(dead, alive))
        val client = OkHttpClient.Builder().addInterceptor(fallback).build()

        repeat(2) {
            client.newCall(Request.Builder().url(dead + "health").build()).execute().use { response ->
                assertEquals(200, response.code)
                assertEquals(server.localPort, response.request.url.port)
            }
        }
        assertEquals(alive, fallback.activeBaseUrl)
        server.close()
    }

    @Test
    fun otherHostsAreNotRewritten() {
        val server = startServer(requests = 1)
        val fallback = HostFallbackInterceptor(listOf("http://10.0.2.2:8000/", "http://127.0.0.1:1/"))
        val client = OkHttpClient.Builder().addInterceptor(fallback).build()
        val url = "http://127.0.0.1:${server.localPort}/x"
        client.newCall(Request.Builder().url(url).build()).execute().use { assertEquals(200, it.code) }
        server.close()
    }

    @Test
    fun onlyConnectionFailuresAreRetried() {
        assertTrue(isConnectFailure(ConnectException("Failed to connect")))
        assertTrue(isConnectFailure(SocketTimeoutException("failed to connect to /10.0.2.2 after 5000ms")))
        assertFalse(isConnectFailure(SocketTimeoutException("timeout"))) // istek gitti, yanıt gecikti
    }
}
