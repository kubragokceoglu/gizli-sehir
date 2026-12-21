# 5 dakikalık demo senaryosu

**Hazırlık (sunumdan önce):**
1. `./start_demo.sh` → dört satırın hepsi ✓ olmalı (backend, emülatör, yönlendirme, "uygulama backend'e bağlandı").
   Android Studio'dan ▶ Run ile açmak da yeterli: derleme yönlendirmeyi kendisi kurar.
2. Derleme türü **demo** olsun (debug emülatörde yavaştır).
3. Emülatörde konum: Extended Controls (⋯) → Location → Kızılay, Ankara (39.92, 32.85).
4. Uygulamada bir kez çıkış yapılmış olsun (giriş ekranından başlamak için).
5. Yönetici hesabı hazır olsun: `.venv/bin/python -m scripts.create_admin --email yonetici@example.com`

**Sunum günü kontrol listesi ("Sunucuya ulaşılamadı" hatası almamak için):**

| Kontrol | Neden | Nasıl |
|---|---|---|
| Sunumdan ~10 dk önce `./start_demo.sh` | Mac uyku/yeniden başlatma sonrası backend kapanmış ya da emülatör yeniden açılmış olabilir | Dört ✓ görene kadar başlama |
| Gösterilecek ekranları bir kez gez | Harita karoları ve hava durumu **internetten** gelir; gezilen bölgeler önbelleğe alınır | Çankaya, Kızılay rotası, bir mekan detayı |
| İnternet | Okul ağı kısıtlıysa harita boş görünür | Telefonun kişisel erişim noktası yedekte |
| Yeni il/ilçe yükleme | Overpass servisi zaman zaman yanıt vermiyor (502/504) | Sunumda zaten yüklü Ankara ve İstanbul'u kullan |
| Mac uykuya geçmesin | Uykuda backend yanıt vermez | Sistem Ayarları → Kilit Ekranı / Pil; ya da terminalde `caffeinate -d` |
| Yedek | Her şeye rağmen bir sorun çıkarsa | Demo senaryosunun ekran kaydı (emülatör ⋯ → Record and Playback) |

Yine de hata çıkarsa: uygulamadaki **Tekrar dene**'ye basmadan önce terminalde `./start_demo.sh` çalıştır; birkaç saniye sürer.

| Süre | Adım | Ne gösterilir / ne söylenir |
|---|---|---|
| 0:00 | **Giriş ekranı** → Kayıt ol | "Parola sunucuda Argon2id ile hash'leniyor, token telefonda Keystore ile şifreli." |
| 0:30 | **Anket** (5 adım) | Sessiz + Tarihi + Kitap, Kafe, Sakin, Ekonomik, Ankara/Çankaya. "İlgi profili buradan başlıyor." |
| 1:00 | **Harita** | Kümeler, yakınlaştırınca kategori ikonları. OSM atfı. Filtre: "Sessiz" etiketi. |
| 1:30 | **Bölge değiştir** → Eskişehir → Odunpazarı (henüz yüklenmemiş bir ilçe; Ankara ve Kadıköy hazır) | "Bu ilçenin mekanları ilk kez hazırlanıyor": OSM'den canlı yükleme. Gerçek veri, uydurma yok. |
| 2:15 | **Sana Özel** | Açıklamalı öneri ("Sessiz yerleri sevdiğin ve az bilinen ama yüksek puanlı olduğu için"), skor dökümü, hava durumu satırı. Ruh hali: **Odaklan** → liste değişir. **Sürpriz** butonu. |
| 3:00 | **Mekan detayı** | 4 boyutlu puan, gizli skor, yorum yaz, favori ❤, fotoğraf ekle (kamera), **Yol tarifi** (harita uygulaması). |
| 3:40 | **Rota** | Konumum, 10 durak, Kafe + "Kitap ve okuma" + "Manzaralı" → rota oluştur: haritada numaralı duraklar; her durakta "Kitap ve okuma ✓ · Manzaralı: bilgi yok" gibi dürüst eşleşme satırı. |
| 4:10 | **Profil → Keşif pasaportu** | Rozetler; check-in yapınca dolduğunu anlat. **Gizlilik**: verileri göster / hesabı sil. |
| 4:30 | **Çıkış yap → tekrar giriş** | Anket tekrar sorulmaz; tercihler sunucuda. |
| 4:45 | **Çevrimdışı** (isteğe bağlı) | Sunucuyu durdur, uygulamayı yeniden aç: "Çevrimdışı: cihazda kayıtlı veriler gösteriliyor" (Room). |

**Olası sorular için hazır cevaplar:**
- *Kullanıcı nerede?* Sunucuda, SQLite `users` tablosunda. Telefonda yalnızca şifreli token ve önbellek var.
- *Token Room'da mı?* Hayır: DataStore'da, Keystore anahtarıyla AES-GCM şifreli. Room yalnızca mekan önbelleği.
- *Öneri gerçekten iyi mi?* Bkz. `docs/degerlendirme-sonuclari.md`: demo veride "en popüler" isabette önde, Gizli Şehir ise popüler olmayan yerleri öneriyor. Gerçek kanıt için gerçek kullanıcı verisi gerekir.
- *Zorluklar?* Overpass'ın yoğunluk hataları (çoklu sunucu ve yeniden deneme ile çözüldü); OSM'de Türkiye verisinin eksikliği; OSM sınır merkezinin kırsala düşmesi (mekanların medyanı kullanıldı); 500 mekan sınırı yüzünden önbelleğe yazılmama hatası (test sırasında bulundu ve düzeltildi).
