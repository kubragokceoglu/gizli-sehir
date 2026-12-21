"""Öneri motorunun tüm ağırlıkları ve sabitleri bu tek dosyadadır."""

# Kişisel skor ağırlıkları (toplamı 1)
WEIGHTS = {
    "interest": 0.45,   # ilgi alanı uyumu (etiketler arası kosinüs benzerliği)
    "hidden": 0.25,     # gizli mekan skoru
    "proximity": 0.15,  # yakınlık
    "context": 0.15,    # bağlam (saat ve hava durumu)
}

# Gizli mekan skorunda güven terimi: yorum / (yorum + CONFIDENCE_K)
CONFIDENCE_K = 5

# Yakınlık: bu mesafede 0'a iner (metre)
PROXIMITY_ZERO_AT_M = 5000

# Profil güncelleme: olay başına etiket ağırlığına eklenen miktar
PROFILE_STEP = {"favorite": 0.10, "high_rating": 0.08, "checkin": 0.05}
HIGH_RATING_THRESHOLD = 4.0

# Ruh hali modunda kullanıcı vektörüne karıştırılan etiketler ve karışım oranı
MOOD_TAGS = {
    "focus": ["sessiz", "calismaya-uygun"],
    "relax": ["acik-hava", "manzarali", "evcil-hayvan-dostu"],
    "inspire": ["sanat", "tarihi"],
}
MOOD_BLEND = 0.5

# Akıllı rota
WALK_SPEED_KMH = 4.5
VISIT_MINUTES = {"cafe": 45, "default": 40}
ROUTE_MIN_STOPS = 3
ROUTE_MAX_STOPS = 10
ROUTE_DEFAULT_STOPS = 10
ROUTE_RADIUS_M = 3000  # "Yakın": başlangıca en fazla bu kadar kuş uçuşu uzaklık
# Seçilen her ilgi alanına uyan mekan, bu kadar metre daha yakınmış gibi öne alınır.
# Böylece 300 m'deki kitap kafe kapıdaki sıradan kafeyi geçer, 2,5 km'deki geçemez (rota dağılmaz).
ROUTE_MATCH_BONUS_M = 1000
