# Gelecek çalışmalar

Bu özellikler kapsamı dar ve bitirilebilir tutmak için bilerek **bu sürüme alınmadı**.

| Özellik | Neden ertelendi | Nasıl yapılabilir |
|---|---|---|
| Ödeme / rezervasyon | Ticari altyapı ve yasal yükümlülük gerektirir | iyzico / Stripe entegrasyonu |
| Mesajlaşma | Moderasyon ve gerçek zamanlı altyapı ister | WebSocket + bildirim |
| Takip sistemi (sosyal) | Gizlilik etkisi büyük; çekirdek değer keşif | `follows` tablosu, akış ekranı |
| Mekan sahibi paneli | Sahiplik doğrulaması gerekir | Doğrulanmış hesap + mekan düzenleme yetkisi |
| Push bildirimleri | Sunucu tarafı servis ve izin akışı | Firebase Cloud Messaging |
| Sesli anlatım | İçerik üretimi gerekir | Android TextToSpeech ile mekan açıklaması |
| Türkçe BERT ile yorum analizi | Model boyutu ve eğitim verisi | Yorumlardan otomatik etiket (ör. "sessiz") çıkarımı |
| Kalabalık tahmini | Gerçek zamanlı veri yok | Check-in yoğunluğundan saat bazlı tahmin |
| iOS sürümü | Ayrı kod tabanı | Kotlin Multiplatform veya SwiftUI |

## Teknik iyileştirmeler
- **Gerçek yürüme rotası:** Şu an mesafeler kuş uçuşu. OSRM/GraphHopper ile yol ağı üzerinden hesaplanabilir.
- **Rota optimizasyonu:** En yakın komşu yerine 2-opt iyileştirmesi.
- **PostGIS:** Çok kullanıcılı yayında SQLite yerine PostgreSQL + PostGIS (mesafe sorguları veritabanında).
- **Etiket kapsamı:** Mekanların yalnızca yaklaşık üçte birinde OSM etiketi var. Ad kuralları ve seyir noktası yakınlığıyla tahmini etiket veriliyor; yorum metinlerinden etiket türetme (ör. Türkçe BERT) kapsamı genişletebilir.
- **Gerçek kullanıcı değerlendirmesi:** Demo veri yerine gerçek kullanıcılarla A/B testi.
- **İl merkezi:** İl merkezi, o ilde yüklenmiş ilçelerin mekanlarının medyanıdır. Az ilçe yüklüyse il merkezi o ilçelere kayar. OSM `admin_centre` düğümü kullanılabilir.
