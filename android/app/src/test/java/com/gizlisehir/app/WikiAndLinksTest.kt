package com.gizlisehir.app

import com.gizlisehir.app.core.WebLinks
import com.gizlisehir.app.data.model.WikiInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class WikiAndLinksTest {

    @Test
    fun googleMapsUrlIsEncoded() {
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=Kent+M%C3%BCzesi%2C+%C3%87ankaya%2C+Ankara",
            WebLinks.googleMapsUrl("Kent Müzesi", "Çankaya", "Ankara"),
        )
        assertEquals("https://www.google.com/maps/search/?api=1&query=A%26B", WebLinks.googleMapsUrl("A&B", null, null))
    }

    @Test
    fun imageCreditShowsAuthorAndLicense() {
        assertEquals(
            "Fotoğraf: Ayşe · CC BY-SA 4.0 · Wikimedia Commons",
            WikiInfo(imageAuthor = "Ayşe", imageLicense = "CC BY-SA 4.0").imageCredit,
        )
        assertEquals("Fotoğraf: yazar belirtilmemiş · CC0 · Wikimedia Commons", WikiInfo(imageLicense = "CC0").imageCredit)
    }
}
