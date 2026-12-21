# KVKK Aydınlatma Metni (taslak)

> Bu metin bir bitirme projesi için hazırlanmış örnek taslaktır; hukuki danışmanlık yerine geçmez.
> Uygulama içinde: Profil → Gizlilik, KVKK ve hesap.

6698 sayılı Kişisel Verilerin Korunması Kanunu kapsamında, Gizli Şehir uygulamasında işlenen
kişisel verilere ilişkin bilgilendirme aşağıdadır.

## 1. Hangi verileri işliyoruz?

| Veri | Neden | Nerede saklanır |
|---|---|---|
| Ad, e-posta | Hesap oluşturma ve giriş | Sunucu (SQLite) |
| Parola | Giriş doğrulama | Sunucuda **yalnızca Argon2id özeti**; parolanın kendisi saklanmaz |
| İlgi alanları, anket cevapları | Kişisel öneri | Sunucu |
| Yaşanan il/ilçe (isteğe bağlı) | Varsayılan bölge | Sunucu |
| Yorumlar ve puanlar | Mekan değerlendirmesi, gizli skor | Sunucu |
| Favoriler, check-in'ler | Öneriyi iyileştirme, keşif pasaportu | Sunucu (check-in'de **konum saklanmaz**, yalnızca mekan ve zaman) |
| Fotoğraflar | Mekan sayfası | Sunucu (`media/`), **konum (EXIF) bilgisi silinerek** |
| Anlık konum (izin verilirse) | Yakınlık hesabı, check-in doğrulama (≤150 m) | **Saklanmaz**; istekte kullanılır ve atılır |
| Oturum anahtarı (JWT) | Oturumu açık tutma | Telefonda, Android Keystore anahtarıyla şifreli |
| Mekan önbelleği | Çevrimdışı kullanım | Telefonda (Room) |

## 2. Hukuki sebep
Verileriniz, üyelik sözleşmesinin kurulması ve ifası (KVKK m.5/2-c) ile açık rızanıza (konum izni,
fotoğraf yükleme) dayanılarak işlenir.

## 3. Aktarım
Kişisel verileriniz üçüncü kişilere aktarılmaz ve satılmaz. Harita karoları (OpenFreeMap) ve hava
durumu (Open-Meteo) isteklerinde kimliğiniz gönderilmez. Hava durumu isteği yalnızca bölge merkezinin
koordinatıyla yapılır, sizin konumunuzla değil.

## 4. Saklama süresi
Hesabınız açık olduğu sürece saklanır. Hesabı sildiğinizde tüm kişisel verileriniz ve
yüklediğiniz fotoğraf dosyaları **hemen ve kalıcı olarak** silinir.

## 5. Haklarınız (KVKK m.11)
- **Verilerinizi görme:** Profil → Gizlilik → "Hakkımdaki verileri göster". Tam döküm JSON olarak `GET /me/export` ile alınır.
- **Silme:** Profil → Gizlilik → "Hesabımı ve verilerimi sil".
- **Düzeltme:** İlgi alanları, yorumlar ve yaşanan yer uygulama içinden değiştirilebilir.
- **Konum izni:** İstediğiniz zaman telefon ayarlarından kapatabilirsiniz; uygulama konumsuz da çalışır.

## 6. Güvenlik önlemleri
- Parolalar Argon2id ile hash'lenir.
- Oturum anahtarı 60 dakika geçerlidir ve telefonda şifreli saklanır.
- Gizli anahtarlar kodda değil, `.env` dosyasındadır; depoya eklenmez.
- Yayın sürümü yalnızca HTTPS kullanır. Şifresiz HTTP yalnızca geliştirme (debug) sürümünde yerel sunucu için açıktır.
- Telefon yedeklemesi kapalıdır; şifreli token başka cihaza taşınmaz.

## Projeye ilişkin dürüst not
Geliştirme ortamında sunucunun erişim günlüğü (uvicorn access log) istek adreslerini, dolayısıyla
yakınlık için gönderilen koordinatları da yazabilir. Gerçek yayında bu günlük kapatılmalı ya da
koordinatlar maskelenmelidir (`uvicorn --no-access-log`).
