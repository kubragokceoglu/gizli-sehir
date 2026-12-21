package com.gizlisehir.app

import com.gizlisehir.app.ui.routes.matchLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteMatchLineTest {
    @Test
    fun showsMatchedAndMissingInterests() {
        assertEquals(
            "Kitap ve okuma ✓ · Manzaralı: bilgi yok",
            matchLine(listOf("kitap"), listOf("manzarali")),
        )
    }

    @Test
    fun marksInferredMatches() {
        assertEquals(
            "Kitap ve okuma ✓ (tahmini) · Manzaralı: bilgi yok",
            matchLine(listOf("kitap"), listOf("manzarali"), inferred = listOf("kitap")),
        )
    }

    @Test
    fun cacheEncodingKeepsInferredMarker() {
        val text = com.gizlisehir.app.core.Tags.encode(listOf("kitap", "sessiz"), inferred = listOf("kitap"))
        assertEquals("kitap~,sessiz", text)
        assertEquals(listOf("kitap", "sessiz") to listOf("kitap"), com.gizlisehir.app.core.Tags.decode(text))
        assertEquals(emptyList<String>() to emptyList<String>(), com.gizlisehir.app.core.Tags.decode(""))
    }

    @Test
    fun hiddenWhenNoInterestSelected() {
        assertNull(matchLine(emptyList(), emptyList()))
    }
}
