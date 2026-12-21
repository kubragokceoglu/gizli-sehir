package com.gizlisehir.app

import com.gizlisehir.app.core.formatDistance
import com.gizlisehir.app.core.formatMinutes
import com.gizlisehir.app.core.formatOpeningHours
import com.gizlisehir.app.core.haversineMeters
import com.gizlisehir.app.core.normalizeTr
import com.gizlisehir.app.core.parseErrorBody
import com.gizlisehir.app.data.model.District
import com.gizlisehir.app.data.model.Province
import com.gizlisehir.app.data.model.SelectedRegion
import com.gizlisehir.app.data.repository.PlaceFilter
import com.gizlisehir.app.ui.auth.AuthViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreLogicTest {

    @Test
    fun turkishSearchNormalization() {
        assertEquals("istanbul", normalizeTr("İstanbul"))
        assertEquals("istanbul", normalizeTr("istanbul"))
        assertEquals("istanbul", normalizeTr("ISTANBUL"))
        assertEquals("cankaya", normalizeTr("Çankaya"))
        assertEquals(normalizeTr("cankaya"), normalizeTr("ÇANKAYA"))
        assertEquals("sereflikochisar", normalizeTr("Şereflikoçhisar"))
        assertEquals("bala", normalizeTr("Balâ"))
    }

    @Test
    fun distanceAndDurationFormatting() {
        assertEquals("400 m", formatDistance(380.0))
        assertEquals("50 m", formatDistance(10.0))
        assertEquals("1,2 km", formatDistance(1234.0))
        assertNull(formatDistance(null))
        assertEquals("45 dk", formatMinutes(45.0))
        assertEquals("2 sa", formatMinutes(120.0))
        assertEquals("1 sa 30 dk", formatMinutes(90.0))
        assertEquals("1 dk'dan az", formatMinutes(0.4))
    }

    @Test
    fun haversineMatchesBackend() {
        val d = haversineMeters(39.9208, 32.8541, 39.9420, 32.8543)
        assertTrue(d in 2300.0..2500.0)
    }

    @Test
    fun authValidationMessagesAreTurkish() {
        assertEquals("Ad en az 2 karakter olmalı.", AuthViewModel.validate(true, "A", "a@b.co", "parola123"))
        assertEquals("Geçerli bir e-posta adresi girin.", AuthViewModel.validate(false, "", "yanlis", "x"))
        assertEquals("Parola en az 8 karakter olmalı.", AuthViewModel.validate(true, "Ayşe", "a@b.co", "kisa1"))
        assertEquals("Parola hem harf hem rakam içermeli.", AuthViewModel.validate(true, "Ayşe", "a@b.co", "sadeceharf"))
        assertNull(AuthViewModel.validate(true, "Ayşe", "ayse@example.com", "parola123"))
        assertNull(AuthViewModel.validate(false, "", "ayse@example.com", "x"))
    }

    @Test
    fun backendErrorBodyIsParsed() {
        assertEquals("E-posta veya parola hatalı.", parseErrorBody("""{"detail":"E-posta veya parola hatalı."}""", 401))
        assertEquals("Bu işlem için yetkiniz yok.", parseErrorBody(null, 403))
        assertEquals("Sunucuda bir hata oluştu. Biraz sonra tekrar deneyin.", parseErrorBody("<html>", 500))
    }

    @Test
    fun regionLabelAndAllDistricts() {
        val p = Province(1, "Ankara", 39.9, 32.8, 39.0, 31.0, 40.9, 34.0)
        val d = District(2, 1, "Çankaya", 39.9, 32.8, 39.8, 32.7, 40.0, 32.9, "loaded")
        assertEquals("Ankara / Çankaya", SelectedRegion.of(p, d).label)
        val all = SelectedRegion.of(p, null)
        assertEquals("Ankara / Tüm ilçeler", all.label)
        assertNull(all.districtId)
    }

    @Test
    fun filterActiveCount() {
        assertEquals(0, PlaceFilter().activeCount)
        assertEquals(3, PlaceFilter(categories = setOf("cafe"), tags = setOf("sessiz"), minRating = 4.0).activeCount)
    }

    @Test
    fun openingHoursAreTurkish() {
        assertEquals(
            "Pzt–Çar 10:00–23:00 · Per–Paz 09:00–23:00",
            formatOpeningHours("Mo-We 10:00-23:00; Th-Su 09:00-23:00"),
        )
        assertEquals("7/24 açık", formatOpeningHours("24/7"))
        assertEquals("Pzt–Cum 08:00–18:00 · resmî tatil kapalı", formatOpeningHours("Mo-Fr 08:00-18:00; PH off"))
        assertNull(formatOpeningHours("  "))
    }
}
