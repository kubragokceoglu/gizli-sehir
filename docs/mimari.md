# Mimari

## Genel bakış

```mermaid
flowchart LR
    subgraph Telefon["Android uygulaması (Kotlin + Compose)"]
        UI["Ekranlar<br/>(Compose)"] --> VM["ViewModel<br/>(StateFlow)"]
        VM --> REPO["Repository"]
        REPO --> API["Retrofit<br/>+ OkHttp"]
        REPO --> ROOM[("Room<br/>çevrimdışı önbellek")]
        SESSION["SessionManager"] --> DS[("DataStore<br/>şifreli JWT + yenileme anahtarı")]
        DS -.anahtar.- KS["Android Keystore<br/>AES-256-GCM"]
        MAP["MapLibre"]
    end

    subgraph Sunucu["Backend (FastAPI)"]
        R["Routers<br/>(API uç noktaları)"] --> S["Services<br/>öneri · rota · OSM yükleyici · hava"]
        S --> M["SQLAlchemy modelleri"]
        M --> DB[("SQLite")]
        R --> MEDIA[/"media/<br/>fotoğraflar"/]
    end

    API -- "HTTPS / JSON<br/>Bearer JWT" --> R
    S -- "mekan verisi" --> OVP["Overpass API<br/>(OpenStreetMap)"]
    S -- "hava durumu" --> OM["Open-Meteo"]
    MAP -- "harita karoları" --> OFM["OpenFreeMap"]
```

### Android katmanları (MVVM)

| Katman | Görev | Örnek |
|---|---|---|
| Screen (Compose) | Durumu çizer, kullanıcı olayını ViewModel'e iletir | `ExploreScreen`, `PlaceDetailScreen` |
| ViewModel | Ekran durumunu `StateFlow` ile tutar, coroutine ile iş yapar | `ExploreViewModel` |
| Repository | Veri nereden gelir kararı: ağ mı, önbellek mi | `PlaceRepository` (ağ yoksa Room) |
| API / DB | Retrofit arayüzü, Room DAO | `GizliSehirApi`, `CacheDao` |
| AppContainer | Elle bağımlılık enjeksiyonu (Hilt yok) | Tek yerde nesne üretimi |

### Backend katmanları

| Katman | Görev |
|---|---|
| `routers/` | HTTP: doğrulama, yetki, Türkçe hata mesajları |
| `services/` | İş mantığı. `recommender.py` ve `route_planner.py` veritabanı bilmeyen saf fonksiyonlardır, bu yüzden kolay test edilir. `tag_inference.py` OSM'de olmayan etiketleri ad ve seyir noktası kanıtıyla tahmin eder (`source="inferred"`) |
| `models/` | Tablolar ve ilişkiler (SQLAlchemy) |
| `schemas/` | Giriş/çıkış sözleşmesi (Pydantic) |
| `core/` | Ayarlar (.env), güvenlik, öneri ağırlıkları |

## Giriş ve oturum akışı

```mermaid
sequenceDiagram
    actor K as Kullanıcı
    participant A as Android
    participant KS as Keystore
    participant S as Sunucu
    participant DB as SQLite

    K->>A: e-posta + parola
    A->>S: POST /auth/login
    S->>DB: kullanıcıyı bul
    S->>S: Argon2id ile parolayı doğrula
    S->>DB: yenileme anahtarının SHA-256 özetini kaydet
    S-->>A: JWT (60 dk) + yenileme anahtarı (30 gün)
    A->>KS: AES-GCM ile şifrele
    A->>A: şifreli anahtarlar → DataStore
    Note over A: Uygulama yeniden açılınca anahtarlar çözülür, giriş ekranı atlanır
    A->>S: GET /me (Authorization: Bearer JWT)
    S-->>A: 401 (JWT süresi doldu)
    A->>S: POST /auth/refresh (TokenRefresher, kullanıcı fark etmez)
    S->>DB: eski anahtarı sil, yenisini kaydet (tek kullanımlık)
    S-->>A: yeni JWT + yeni yenileme anahtarı
    A->>S: GET /me tekrar → 200
    Note over A,S: Yenileme de reddedilirse oturum kapanır, "Oturum süresi doldu" gösterilir
```

## İlçe mekanlarının isteğe bağlı yüklenmesi

```mermaid
sequenceDiagram
    participant A as Android
    participant S as Sunucu
    participant O as Overpass (OSM)

    A->>S: GET /districts/{id}
    S-->>A: load_status = not_loaded
    A->>S: POST /districts/{id}/load
    S->>S: ilçe kilidi alınır (aynı anda ikinci yükleme yok)
    S-->>A: loading
    S->>O: kafe, müze, galeri, tarihi yapı, kültür merkezi sorgusu
    loop her 2 saniyede
        A->>S: GET /districts/{id}
    end
    O-->>S: OSM öğeleri
    S->>S: isimsizleri ve tekrarları ele, kaydet, merkezi mekanların medyanına taşı
    S-->>A: loaded → mekanlar gösterilir
    Note over A,S: Overpass yanıt vermezse: failed → "Tekrar dene"
```

## Veritabanı (ER diyagramı)

```mermaid
erDiagram
    PROVINCE ||--o{ DISTRICT : "içerir"
    DISTRICT ||--o{ PLACE : "içerir"
    PLACE ||--o{ PLACE_TAG : ""
    TAG ||--o{ PLACE_TAG : ""
    USER ||--o{ USER_PREFERENCE : "ilgi ağırlıkları"
    TAG ||--o{ USER_PREFERENCE : ""
    USER ||--o{ REVIEW : "yazar"
    PLACE ||--o{ REVIEW : ""
    USER ||--o{ FAVORITE : ""
    PLACE ||--o{ FAVORITE : ""
    USER ||--o{ CHECK_IN : ""
    PLACE ||--o{ CHECK_IN : ""
    PLACE ||--o{ PLACE_PHOTO : ""
    USER ||--o{ PLACE_PHOTO : "yükler"
    USER ||--o{ PLACE : "önerir (created_by)"
    DISTRICT ||--o{ USER : "yaşanan yer (home_district_id)"

    PROVINCE {
        int id PK
        bigint osm_id UK
        string name
        string name_norm
        float lat
        float lng
        float min_lat "sınır kutusu (min/max lat/lng)"
    }
    DISTRICT {
        int id PK
        bigint osm_id UK
        int province_id FK
        string name
        string load_status "not_loaded|loading|loaded|failed"
        datetime loaded_at
    }
    PLACE {
        int id PK
        string osm_type
        bigint osm_id
        int district_id FK
        string name
        string category "cafe|museum|gallery|historic|culture"
        float lat "indeksli"
        float lng "indeksli"
        string status "approved|pending|rejected"
        string source "osm|user"
    }
    TAG {
        int id PK
        string slug UK
        string name
    }
    PLACE_TAG {
        int place_id FK
        int tag_id FK
        string source "osm|csv|user"
    }
    USER {
        int id PK
        string email UK
        string password_hash "Argon2id"
        string name
        string role "user|admin"
        int home_district_id FK
        bool survey_done
        bool is_demo
    }
    USER_PREFERENCE {
        int user_id FK
        int tag_id FK
        float weight "0-1"
    }
    REVIEW {
        int id PK
        int user_id FK
        int place_id FK
        int ambiance "1-5"
        int price "1-5"
        int quietness "1-5"
        int service "1-5"
        string comment
        bool is_demo
    }
    FAVORITE {
        int user_id FK
        int place_id FK
    }
    CHECK_IN {
        int id PK
        int user_id FK
        int place_id FK
        datetime created_at "konum saklanmaz"
    }
    PLACE_PHOTO {
        int id PK
        int place_id FK
        int uploaded_by FK
        string file_path
    }
```

Notlar:
- Bir kullanıcı bir mekana tek yorum yazabilir (`user_id + place_id` benzersiz).
- Kullanıcı silinince yorumları, favorileri, check-in'leri ve fotoğrafları (dosyalarıyla birlikte) silinir. Önerdiği onaylı mekanlar kalır, yalnızca `created_by` boşaltılır.
- OSM kayıtları `osm_type + osm_id` ile eşleşir, isimle değil; yeniden yüklemede kopya oluşmaz.
- Telefondaki Room önbelleğinde iki tablo var: `cached_places` (ilçe bazında) ve `cached_favorites`.

## Neden bu teknolojiler? (birer cümle)

| Seçim | Neden |
|---|---|
| Jetpack Compose | Arayüzü durumdan türeten modern Android UI aracı; XML'e göre daha az kod. |
| MVVM + StateFlow | Ekran döndürülünce durum kaybolmaz, iş mantığı ekrandan ayrı test edilir. |
| Elle DI (AppContainer) | Proje boyutu için Hilt'in getireceği karmaşıklığa gerek yok. |
| Retrofit + kotlinx.serialization | API'yi Kotlin arayüzü gibi çağırmayı sağlar; Kotlin'e özgü, reflection kullanmayan JSON. |
| Room | Çevrimdışı önbellek için SQLite üzerinde tip güvenli katman. |
| DataStore + Keystore | Token'ı şifreli saklamak için; anahtar cihazdan dışarı çıkarılamaz. |
| MapLibre + OpenFreeMap | Açık kaynak, API anahtarı ve ücret gerektirmeyen harita. |
| Coil | Compose ile uyumlu, hafif görsel yükleme kütüphanesi. |
| FastAPI + Pydantic | Otomatik doğrulama ve Swagger belgesi; Python'da hızlı geliştirme. |
| SQLAlchemy + SQLite | Kurulumsuz veritabanı; ileride PostgreSQL/PostGIS'e geçiş kolay. |
| Argon2id (pwdlib) | Güncel parola hash standardı (OWASP önerisi). |
| scikit-learn / NumPy | Kosinüs benzerliği için standart, test edilmiş kütüphane. |
| Overpass API | OSM verisini ilçe sınırına göre sorgulamanın ücretsiz yolu. |
