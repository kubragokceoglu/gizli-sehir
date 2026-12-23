# Gizli Şehir

Konum tabanlı akıllı şehir ve **gizli mekan keşfi** uygulaması. Kullanıcının ilgi alanlarına göre,
az bilinen ama iyi puanlı kafeleri ve kültürel noktaları (müze, galeri, tarihi yapı, kültür merkezi)
harita üzerinde önerir, nedenini açıklar ve yürüyüş rotası planlar.

- **İstemci:** Android (Kotlin, Jetpack Compose, Material 3)
- **Sunucu:** Python FastAPI + SQLite
- **Veri:** OpenStreetMap (Overpass API). Mekan ya da puan uydurulmaz.

---

## Özellikler

| Alan | Ne yapıyor? |
|---|---|
| Giriş / kayıt | E-posta ve parola. Parola sunucuda **Argon2id** ile hash'lenir; oturum anahtarı (JWT) telefonda **Android Keystore** ile şifrelenir. |
| İlk anket | 5 adım: ilgi alanları, mekan türleri, ortam, bütçe, yaşanan yer → ilgi profili. |
| Harita | MapLibre + OpenFreeMap; kümeleme, kategori ikonları, il ve ilçe seçici, arama, filtreler. |
| 81 il / 973 ilçe | Tüm Türkiye OSM sınırlarından. Ankara hazır yüklü; diğer ilçeler ilk açıldığında arka planda yüklenir ("Bu ilçenin mekanları ilk kez hazırlanıyor"). |
| Sana Özel | Kişisel skor + **"neden önerildi"** açıklaması + skor dökümü (ilgi, gizlilik, yakınlık, bağlam). |
| Gizli mekanlar | Az yorumlu ama yüksek puanlı yerler; "Gizli mekan" / "Keşfedilmeyi bekliyor" rozetleri. |
| Ruh hali modu | Odaklan / Dinlen / İlham al: öneriler o ana göre kayar. |
| Sürpriz | Üst sıradaki gizli mekanlardan rastgele biri. |
| Akıllı rota | Başlangıca 3 km içindeki 3–10 mekan: seçilen her ilgi alanına uyan mekan 1 km daha yakınmış gibi öne çıkar, böylece rota dağılmaz. En yakın komşu sırasıyla yürüyüş rotası; her durakta hangi ilgi alanının uyduğu (doğrulanmış / tahmini) ya da bilgisinin olmadığı yazılır. |
| Mekan detayı | 4 boyutlu puan (ortam, fiyat, sessizlik, hizmet), yorumlar, fotoğraf (kamera/galeri), favori, check-in, yol tarifi. |
| Keşif pasaportu | Check-in'lerle kazanılan rozetler ve ilçe damgaları. |
| Mekan önerme | Kullanıcı yeni yer önerir → yönetici onaylar. Yakında benzer adlı kayıt varsa uyarır. |
| Yönetici paneli | Onay bekleyen mekanlar, yorum moderasyonu, istatistikler. |
| Çevrimdışı | Son görüntülenen ilçe ve favoriler **Room** veritabanında; internet yokken gösterilir. |
| Tahmini etiketler | OSM'de etiket yoksa ad ("Kütüphane Kafe" → Kitap ve okuma, "Teras" → Manzaralı) ve 150 m yakındaki OSM seyir noktası kanıtıyla etiket verilir; arayüzde **"(tahmini)"** diye ayrı gösterilir. |
| KVKK | Aydınlatma metni, hakkındaki verileri görme (tam JSON: `GET /me/export`), hesabı tamamen silme. |
| Hava durumu | Open-Meteo: yağmurda/soğukta kapalı mekanlar öne çıkar. Servis yoksa yalnızca saat kullanılır. |

## Hocanın sorularına kısa cevaplar

| Soru | Cevap |
|---|---|
| Dosyalar için hangi kütüphane? | Fotoğraf seçme: Android **Photo Picker** ve **ActivityResult** (kamera). Görsel yükleme/gösterme: **Coil**. Sunucuda yükleme: **python-multipart**, doğrulama ve EXIF silme: **Pillow**. Dosyalar sunucuda `backend/media/` klasöründe durur. |
| Kullanıcı nerede tutuluyor? | **Sunucuda (bulut tarafı)**, SQLite `users` tablosunda. Telefonda yalnızca şifreli oturum anahtarı ve önbellek var. |
| Şifreleme nasıl? | Parola: Argon2id (tuzlu, yavaş hash; geri çevrilemez). Oturum: HS256 imzalı JWT (60 dk) + 30 günlük yenileme anahtarı (sunucuda yalnızca SHA-256 özeti, her kullanımda değişir). Telefonda ikisi de Keystore'daki AES-256-GCM anahtarıyla şifrelenip DataStore'a yazılır. |
| Token nerede? | Telefonda, **DataStore**'da, **şifreli** hâlde. Room'da değil: Room yalnızca mekan önbelleği için. Anahtar Keystore'dan çıkamaz. |
| Bilgisayardan açılır mı? | Evet, Android Studio **emülatörü** ile (aşağıda). |
| Çıkış / tekrar giriş | Profil → Çıkış yap. Yenileme anahtarı sunucuda geçersiz kılınır, şifreli token'lar telefondan silinir; tekrar girişte anket sorulmaz. |

---

## Kurulum

### Gereksinimler
- Python 3.11+ (3.13 ile test edildi)
- Android Studio (JDK'sı yeterli), Android SDK 37
- İnternet (OSM verisi, harita ve hava durumu için)

### 1. Sunucu (backend)

```bash
cd backend
python3 -m venv .venv
.venv/bin/pip install -r requirements.txt
cp .env.example .env
# .env içindeki SECRET_KEY'i değiştirin:
.venv/bin/python -c "import secrets; print(secrets.token_urlsafe(48))"
```

Veriyi hazırlama (bir kez):

```bash
.venv/bin/python -m scripts.load_admin_areas     # 81 il, 973 ilçe (data/admin_areas.json'dan)
.venv/bin/python -m scripts.load_places          # Ankara'nın tüm ilçeleri (birkaç dakika sürer)
.venv/bin/python -m scripts.load_places --retry-failed   # Overpass yanıt vermeyen ilçeler için
.venv/bin/python -m scripts.infer_tags --viewpoints      # Tahmini etiketler (yeni yüklenen ilçelerde otomatik)
.venv/bin/python -m scripts.load_wiki            # İsteğe bağlı: Vikipedi açıklaması ve Commons fotoğrafları (kaynak ve lisansıyla)
.venv/bin/python -m scripts.seed_demo            # İsteğe bağlı: demo kullanıcı ve yorumlar
.venv/bin/python -m scripts.create_admin --email yonetici@example.com   # Yönetici (parolayı sorar)
```

Çalıştırma:

```bash
.venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8000
```

Kontrol: tarayıcıda http://localhost:8000/health ve API belgesi için http://localhost:8000/docs.

> Windows'ta `.venv/bin/...` yerine `.venv\Scripts\...` kullanın.

### 2. Android uygulaması

1. Android Studio → **Open** → `android/` klasörü.
2. Device Manager'dan emülatörü başlat. Önerilen: **Hafif API 34** (API 34, 3 GB RAM, Play Store'suz, 720×1280). 8 GB RAM'li bilgisayarlarda büyük API 37 emülatörü "System UI isn't responding" uyarısı verebiliyor.
3. ▶ **Run 'app'**. Başka bir şey yapmak gerekmez:
   - Sunucu kapalıysa derleme onu arka planda başlatır (`startBackend` görevi, günlük `backend/server.log`).
   - Derleme `adb reverse tcp:8000 tcp:8000` yönlendirmesini kurar (`adbReverse`). Emülatör kapalıysa Android Studio onu
     açarken derleme çevrimiçi olmasını bekler.
   - Uygulama sunucuyu iki adresten dener: önce `127.0.0.1:8000` (yönlendirme), olmazsa `10.0.2.2:8000`
     (emülatörün standart yolu). Çalışanı hatırlar (`HostFallbackInterceptor`). Yönlendirme kaybolsa bile bağlantı kopmaz.

**Kısayol:** `./start_demo.sh` backend'i başlatır, emülatörü açar, yönlendirmeyi kurar, uygulamayı açar ve
bağlantıyı doğrular. Uygulamayı Android Studio olmadan ikonundan açacaksanız önce bunu çalıştırın.

#### Derleme türleri (Build Variants)

| Tür | Ne zaman? | Hız |
|---|---|---|
| **demo** (varsayılan) | Sunum ve günlük kullanım | R8 ile optimize; debug kapalı. Hızlı. |
| debug | Kod ayıklama (breakpoint, ağ günlüğü) | Yavaş: Compose debug modunda belirgin şekilde yavaş çalışır |
| release | Yayın (gerçek HTTPS sunucusu gerekir) | Hızlı |

Ölçüm (Hafif API 34 emülatörü, aynı kaydırma testi):

| | debug | demo |
|---|---|---|
| Açılış süresi | 5,1 sn | 1,8 sn |
| Takılan kare oranı | %81 | %20 |
| Ortanca kare süresi | 93 ms | 31 ms |

Komut satırından:

```bash
cd android
./gradlew assembleDemo
adb install -r app/build/outputs/apk/demo/app-demo.apk
```

#### Uygulama sunucuya nasıl bağlanıyor?
Varsayılan olarak iki adres derlemeye yazılır ve sırayla denenir: `http://127.0.0.1:8000/` (`adb reverse` ile) ve
`http://10.0.2.2:8000/` (emülatörün bilgisayara standart yolu). Biri çalışmazsa istek diğerine gider. Yalnızca bağlantı
hiç kurulamadığında yeniden denenir, bu yüzden aynı istek sunucuya iki kez gitmez.

Gerçek telefon, aynı Wi-Fi: `./gradlew assembleDemo -PapiUrl=http://<bilgisayarın IP'si>:8000/`
(ya da `android/gradle.properties` içine `apiUrl=...` satırı).

Şifresiz HTTP **yalnızca debug ve demo** derlemelerinde açıktır. Release derlemesi yalnızca HTTPS kullanır.

---

## Testler

```bash
cd backend && .venv/bin/pytest -q                 # 40 test
cd android && ./gradlew testDebugUnitTest lintDebug
```

Öneri motorunun değerlendirmesi (Precision@5/@10, ortalama popülerlik):

```bash
cd backend && .venv/bin/python -m scripts.evaluate
```

Sonuç: [docs/degerlendirme-sonuclari.md](docs/degerlendirme-sonuclari.md). Demo veri kullanıldığı için bu sonuçlar
gerçek başarının kanıtı **değildir**.

---

## Öneri motoru (özet)

**Gizli skor** (ilçedeki mekanlara göre 0–1'e normalize edilir):

```
kalite      = (ortalama puan − 1) / 4
popülerlik  = log(1 + yorum) / log(1 + bölgedeki en çok yorum)
güven       = yorum / (yorum + 5)
gizli       = kalite × (1 − popülerlik) × güven
```

Yorumu olmayan mekanın gizli skoru yoktur. Bu mekanlar "Keşfedilmeyi bekliyor" rozeti alır.

**Kişisel skor** = 0,45·ilgi + 0,25·gizli + 0,15·yakınlık + 0,15·bağlam

- **İlgi:** kullanıcı ve mekan etiket vektörlerinin kosinüs benzerliği (scikit-learn).
- **Yakınlık:** 0 m'de 1, 5 km'de 0. Kullanıcı seçili bölgede değilse kullanılmaz.
- **Bağlam:** saat ve hava durumu uyumu.
- Eksik bileşen çıkarılır ve kalan ağırlıklar toplamı 1 olacak şekilde ölçeklenir.

Tüm ağırlıklar tek dosyadadır: `backend/app/core/recommendation_settings.py`.

Profil öğrenir: favori +0,10, yüksek puan +0,08, check-in +0,05 (ilgili etiketlere).

---

## Proje yapısı

```
backend/
  app/core/        ayarlar, veritabanı, güvenlik (Argon2id, JWT), öneri ağırlıkları
  app/models/      SQLAlchemy tabloları
  app/schemas/     Pydantic giriş/çıkış modelleri
  app/routers/     API uç noktaları
  app/services/    öneri motoru, rota, OSM yükleyici, hava durumu
  scripts/         veri yükleme, demo veri, değerlendirme, yönetici oluşturma
  tests/           pytest
android/app/src/main/java/com/gizlisehir/app/
  core/            token şifreleme, oturum, konum, yardımcılar, AppContainer (elle DI)
  data/            API (Retrofit), Room önbelleği, repository'ler
  ui/              Compose ekranları (auth, map, places, recommendations, routes, profile, admin)
docs/              mimari, API, KVKK, demo senaryosu, değerlendirme, gelecek çalışmalar
```

Ayrıntı: [docs/mimari.md](docs/mimari.md) · [docs/api.md](docs/api.md) · [docs/kvkk-aydinlatma-metni.md](docs/kvkk-aydinlatma-metni.md) · [docs/demo-senaryosu.md](docs/demo-senaryosu.md) · [docs/gelecek-calismalar.md](docs/gelecek-calismalar.md)

---

## Bilinen sınırlamalar (dürüst liste)

- OSM'de Türkiye'deki kafe/kültür verisi eksiktir. Bazı ilçelerde 0–5 mekan çıkar ve uygulama bunu açıkça söyler. Örneğin Ankara'nın 25 ilçesinde 1041 mekan var; Ayaş, Evren, Güdül ve Kahramankazan'da 0.
- Mekanların yalnızca yaklaşık üçte birinde OSM etiketi var. Etiketsiz mekanlarda ilgi bileşeni 0'dır.
- Yorumlar demo veridir (`is_demo`, `--delete` ile silinir). Gerçek kullanıcı verisi olmadan öneri başarısı kanıtlanamaz.
- Rota mesafeleri kuş uçuşudur; gerçek yürüme yolu hesaplanmaz.
- Overpass zaman zaman yoğun olur. Bu durumda ilçe "Tekrar dene" ile yeniden yüklenir.
- SQLite tek sunucu içindir. PostGIS'e geçiş kolay tutuldu: lat/lng indeksli, Haversine tek fonksiyonda.

## Lisans ve atıf
Harita verisi © OpenStreetMap katkıcıları (ODbL). Harita stili: OpenFreeMap. Hava durumu: Open-Meteo.
