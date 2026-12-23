# Gizli Şehir — Proje Kuralları ve Durum

Konum tabanlı akıllı şehir / gizli mekan keşif uygulaması (bitirme projesi).
Android (Kotlin + Compose) istemci + FastAPI backend.

## Çalışma kuralları
1. Kodlamadan önce yapılacakları özetle; her aşamadan sonra dur ve rapor ver.
2. Proje her adımda derlenebilir kalmalı.
3. Her aşamada çalıştır: `./gradlew testDebugUnitTest`, `./gradlew lintDebug` (android/), `pytest` (backend/). Çalışmayanı dürüstçe yaz.
4. Rapor: en fazla 8 maddelik checklist + kullanılan Kotlin kavramları + hocaya nasıl anlatılır.
5. Listede olmayan özellik ekleme; en basit çözüm. Redis/K8s/mikroservis yok.
6. Her yeni kütüphaneyi tek cümleyle gerekçelendir.
7. Arayüz ve hata mesajları Türkçe; kod, değişken, dosya adları İngilizce.
8. **Gizli anahtarlar koda yazılmaz**: `backend/.env` kullanılır, `.env.example` güncel tutulur, `.env` `.gitignore`'dadır.
9. Git: her aşama **kullanıcı onay verdikten sonra** ayrı commit olur.
10. Veri uydurulmaz. OSM'de olmayan mekan/puan üretilmez; demo veriler `is_demo` ile işaretlidir ve silinebilir.

## Ortam (macOS)
- Java: `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`
- adb: `~/Library/Android/sdk/platform-tools/adb`
- Backend: `cd backend && .venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8000`
- Emülatör backend'e `127.0.0.1:8000` (adb reverse) veya `10.0.2.2:8000` ile erişir; uygulama çalışanı seçer (cleartext yalnızca debug/demo).

## Mimari
- Android: MVVM — Screen → ViewModel (StateFlow) → Repository → Retrofit API / Room önbellek.
  Elle DI (`AppContainer`), Navigation Compose, MapLibre + OpenFreeMap, DataStore, Keystore AES-GCM ile şifreli JWT.
- Backend: FastAPI routers → services (saf fonksiyonlar: recommender, route_planner) → SQLAlchemy modelleri → SQLite.
- Öneri ağırlıkları tek dosyada: `backend/app/core/recommendation_settings.py`.

## Aşama planı
1. Backend iskeleti, auth (Argon2id + JWT), il/ilçe verisi (81 il / 973 ilçe) — ✅
2. Mekan yükleme (Overpass), Ankara ön yükleme, isteğe bağlı ilçe yükleme — ✅
3. Yorum, favori, check-in, mekan önerme, fotoğraf, admin — ✅
4. Gizli skor + kişisel öneri + rota planlama + değerlendirme betiği — ✅
5. Android: giriş, anket, harita, keşif, detay, yorum, rota, profil, admin — ✅
6. Room çevrimdışı önbellek, KVKK ekranı, veri dışa aktarma/hesap silme — ✅
7. Dokümanlar, demo veri, değerlendirme, emülatör testi, debug APK — ✅
8. İyileştirme turu (2026-12-20) — ✅
   - Rota: durak sayısı 3–10 (varsayılan 10), 3 km yarıçap, her uyan ilgi alanı 1 km öne alır
     (`ROUTE_MATCH_BONUS_M`), durak başına eşleşme satırı, belirgin rota çizgisi.
   - Oturum: 30 günlük yenileme anahtarı (`/auth/refresh`, `/auth/logout`, rotation, SHA-256 özeti),
     Android'de OkHttp `TokenRefresher`; açılışta JWT süresi kontrolü.
   - Tahmini etiketler: `services/tag_inference.py` (ad kuralları + 150 m'deki OSM seyir noktası),
     `PlaceTag.source="inferred"`, arayüzde "(tahmini)". Mevcut veri için `scripts.infer_tags --viewpoints`.
   - Kasma: Keşfet haritası `RetainedMap` ile sekmeler arasında yaşıyor (yeniden kurulmuyor).
   - Lint 0 uyarı.
9. Şeymanur'un eklemeleri (2026-12-23, commit `1593cd8`) — ✅
   - Vikipedi açıklaması + Wikimedia Commons fotoğrafı: `services/wiki.py`, yeni tablo `place_wiki`
     (kaynak, yazar, lisans tutulur), yükleme `scripts.load_wiki` (fotoğraflar `media/wiki/`).
   - Mekan sayfasında "Google Haritalar'da gör" düğmesi (`core/DeviceUtils.kt` → `WebLinks`).
   - Açılışta il/ilçe konumdan seçilir (`/geo/locate`); rota konumdan başlar.
   - Mekan önerirken tür zorunlu; onaylanmamış öneri geri çekilebilir (`DELETE /me/suggestions/{id}`).

## Mevcut aşama
Tüm aşamalar tamam. Proje herkese açık GitHub deposunda: https://github.com/kubragokceoglu/gizli-sehir
(2026-12-21 başlangıç commit'i `c6d38f9`). İki kişi çalışıyor: Kübra Gökçeoğlu (depo sahibi, git kimliği yalnızca bu
depoda ayarlı) ve Şeymanur Temel (`seymanurtemel`, yazma yetkili ortak). Çalışmadan önce `git pull`.
Veritabanı (`backend/*.db`) ve `media/` depoda yok; yeni makinede README'deki veri adımları + `scripts.load_wiki`.
Sunum hazır (PowerPoint/PDF, depo dışında).

## Bilinen ortam notları
- İlçe merkezi, yüklemeden sonra mekanların medyan konumuna taşınır (`place_loader.refresh_hub`).
- Emülatör: `Hafif_API_34` (API 34 google_apis, 3 GB RAM, 720×1280). Varsayılan derleme türü `demo`
  (R8, debug kapalı); debug derlemesi Compose yüzünden emülatörde çok yavaş.
- Sunucu bağlantısı (2026-12-21 kalıcı çözüm): uygulama `BuildConfig.API_URLS` içindeki adresleri sırayla dener
  (`127.0.0.1:8000` → `10.0.2.2:8000`) ve çalışanı hatırlar (`core/HostFallbackInterceptor.kt`; yalnızca bağlantı
  kurulamazsa yeniden dener). `10.0.2.2` bu makinede bazen zaman aşımına uğruyor, `adb reverse` ise emülatör yeniden
  başlayınca siliniyor; ikisinin birden bozulması gerekir. Ayrıca `assembleDebug`/`assembleDemo` sonunda
  `startBackend` (sunucu kapalıysa nohup ile başlatır) ve `adbReverse` görevleri çalışır. Doğrulandı: sunucu kapalı +
  yönlendirme silinmişken Studio tarzı derleme ikisini de kurdu; yönlendirme yokken uygulama 10.0.2.2'den veri aldı.
  Tek adres zorlamak için `-PapiUrl=...` (gerçek telefon).
- Emülatör testi hesabı: `test.emulator@example.com` (demo hesaplarla giriş kapalıdır).
- Yenileme akışını hızlı denemek için: `ACCESS_TOKEN_MINUTES=1 .venv/bin/uvicorn ...` (ortam değişkeni `.env`'i ezer).
- Veri gerçeği: Ankara'da OSM'de "manzaralı"/"kitap" etiketi neredeyse yok; bu yüzden tahmini etiketler var.
