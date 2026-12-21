package com.gizlisehir.app

import com.gizlisehir.app.core.isJwtExpired
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class JwtExpiryTest {
    private fun jwt(exp: Long): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val header = enc.encodeToString("""{"alg":"HS256"}""".toByteArray())
        val payload = enc.encodeToString("""{"sub":"1","exp":$exp}""".toByteArray())
        return "$header.$payload.imza"
    }

    @Test
    fun validTokenIsNotExpired() = assertFalse(isJwtExpired(jwt(exp = 10_000), nowEpochSeconds = 5_000))

    @Test
    fun pastTokenIsExpired() = assertTrue(isJwtExpired(jwt(exp = 10_000), nowEpochSeconds = 10_001))

    @Test
    fun tokenAboutToExpireCountsAsExpired() = assertTrue(isJwtExpired(jwt(exp = 10_000), nowEpochSeconds = 9_990))

    @Test
    fun malformedTokenIsExpired() = assertTrue(isJwtExpired("bozuk", nowEpochSeconds = 0))
}
