# API uç noktaları

Sunucu çalışırken etkileşimli belge: http://localhost:8000/docs (Swagger).

Kimlik doğrulama: `Authorization: Bearer <JWT>` başlığı. Hata mesajları Türkçedir (`{"detail": "..."}`).

## Üyelik

| Yöntem | Yol | Açıklama |
|---|---|---|
| `POST` | `/auth/register` | Yeni hesap oluşturur, JWT döner |
| `POST` | `/auth/login` | E-posta ve parola ile giriş, JWT döner |
| `POST` | `/auth/refresh` | Yenileme anahtarıyla yeni erişim + yenileme anahtarı (eski anahtar geçersiz olur) |
| `POST` | `/auth/logout` | Yenileme anahtarını geçersiz kılar |

## Profil

| Yöntem | Yol | Açıklama |
|---|---|---|
| `GET` | `/me` | Oturumdaki kullanıcının profili ve ilgi ağırlıkları |
| `DELETE` | `/me` | Hesabı ve tüm kişisel verileri siler (KVKK) |
| `POST` | `/me/survey` | İlk açılış anketini kaydeder (ilgi profili oluşur) |
| `PUT` | `/me/preferences` | İlgi alanlarını günceller |
| `PUT` | `/me/home-district` | Yaşanan il/ilçeyi kaydeder |
| `GET` | `/me/favorites` | Favori mekanlar |
| `GET` | `/me/checkins` | Gezilen yerler (check-in geçmişi) |
| `GET` | `/me/reviews` | Kullanıcının yorumları |
| `GET` | `/me/passport` | Keşif pasaportu: rozetler ve ilçe damgaları |
| `GET` | `/me/export` | Tüm kişisel verileri JSON olarak indirir (KVKK) |

## Coğrafya

| Yöntem | Yol | Açıklama |
|---|---|---|
| `GET` | `/provinces` | 81 il |
| `GET` | `/provinces/{province_id}/districts` | İlin ilçeleri ve yüklenme durumları |
| `GET` | `/districts/{district_id}` | İlçe bilgisi ve mekan yükleme durumu |
| `POST` | `/districts/{district_id}/load` | İlçenin mekanlarını OSM'den arka planda yüklemeye başlar |
| `GET` | `/geo/search` | İl/ilçe arama (Türkçe karakter duyarsız) |
| `GET` | `/geo/locate` | Koordinattan il/ilçe bulur (Türkiye dışı → Ankara) |
| `GET` | `/geo/default` | Varsayılan bölge (Ankara / Çankaya) |

## Mekanlar

| Yöntem | Yol | Açıklama |
|---|---|---|
| `GET` | `/tags` | Etiket listesi |
| `GET` | `/places` | Bölgedeki mekanlar: arama, filtre, sıralama |
| `POST` | `/places` | Yeni mekan önerir (yönetici onayına düşer) |
| `GET` | `/places/similar` | Mekan önerirken yakındaki benzer adlı kayıtlar (mükerrer önleme) |
| `GET` | `/places/{place_id}` | Mekan detayı: puanlar, fotoğraflar, yorumlar, gizli skor |
| `GET` | `/me/suggestions` | Kullanıcının önerdiği mekanlar ve onay durumları |
| `POST` | `/places/{place_id}/photos` | Fotoğraf yükler (JPEG/PNG/WEBP, ≤5 MB, EXIF silinir) |
| `DELETE` | `/photos/{photo_id}` | Fotoğraf siler (sahibi veya yönetici) |
| `POST` | `/places/{place_id}/favorite` | Favorilere ekler |
| `DELETE` | `/places/{place_id}/favorite` | Favorilerden çıkarır |

## Yorumlar ve check-in

| Yöntem | Yol | Açıklama |
|---|---|---|
| `POST` | `/places/{place_id}/reviews` | Yorum ve 4 boyutlu puan ekler (mekan başına bir kez) |
| `PUT` | `/reviews/{review_id}` | Kendi yorumunu düzenler |
| `DELETE` | `/reviews/{review_id}` | Kendi yorumunu siler |
| `POST` | `/places/{place_id}/checkins` | Check-in (mekana ≤150 m; konum saklanmaz) |

## Öneriler

| Yöntem | Yol | Açıklama |
|---|---|---|
| `GET` | `/recommendations/for-you` | Kişisel öneriler (ruh hali, saat ve hava durumuna göre) |
| `GET` | `/recommendations/hidden` | Bölgenin gizli mekanları (az bilinen ama iyi puanlı) |
| `GET` | `/recommendations/surprise` | Sürpriz: üst sıralardan rastgele bir gizli mekan |
| `POST` | `/routes/plan` | Yakındaki (≤3 km), etiketlere en çok uyan mekanlarla yürüyüş rotası (`stop_count` 3–10, en yakın komşu) |

## Yönetici

| Yöntem | Yol | Açıklama |
|---|---|---|
| `GET` | `/admin/overview` | Yönetici özeti |
| `GET` | `/admin/places` | Onay bekleyen / tüm önerilen mekanlar |
| `PUT` | `/admin/places/{place_id}/status` | Mekan önerisini onaylar veya reddeder |
| `GET` | `/admin/reviews` | Son yorumlar (moderasyon) |
| `DELETE` | `/admin/reviews/{review_id}` | Yorumu kaldırır (moderasyon) |
| `GET` | `/admin/stats` | İl bazında mekan ve yükleme istatistikleri |

## Sistem

| Yöntem | Yol | Açıklama |
|---|---|---|
| `GET` | `/health` | Sunucu çalışıyor mu? |
