# Öneri motoru değerlendirme sonuçları

- Bölge: Ankara (1041 onaylı mekan)
- Yorum sayısı: 1231 (bunların 1231 tanesi demo veri)
- Değerlendirilen kullanıcı: 44 (en az 5 beğenisi olanlar)
- Test oranı: beğenilerin %20'si, tohum=7
- Etiketi olan mekan: 356 / 1041 (etiketsiz mekanlarda ilgi bileşeni boştur)

| Yöntem | Precision@5 | Precision@10 | Ortalama popülerlik (ilk 10) |
|---|---|---|---|
| Gizli Şehir (kişisel skor) | 0.000 | 0.000 | 0.017 |
| Yalnız ilgi bileşeni | 0.000 | 0.000 | 0.031 |
| En popüler | 0.018 | 0.016 | 0.323 |
| Rastgele | 0.005 | 0.002 | 0.025 |

Ortalama popülerlik 0 ile 1 arasındadır; düşük değer, yöntemin az bilinen mekanları önerdiğini gösterir.

**Yorum:** Gizli Şehir bilerek popüler mekanları geri iter (gizli skor). Demo veride kullanıcıların
gittiği yerler büyük ölçüde popülerliğe (Zipf dağılımı) göre seçildiği için "En popüler" yöntemi
Precision@K'da önde olabilir. Gizli Şehir'in amacı isabet ile keşif arasında denge kurmaktır:
ortalama popülerlik sütunu bu dengenin diğer yarısını gösterir.
"Yalnız ilgi bileşeni" satırı ablasyondur: yalnızca etiket benzerliğiyle sıralar. Bunun da düşük
çıkması, demo üreticide popülerliğin etiket eşleşmesinden çok daha baskın olduğunu ve etiket
kapsamının dar olduğunu gösterir.

**Uyarı:** Yorumlar demo veridir ve demo üretici, kullanıcıların etiket tercihlerine göre
mekan seçecek şekilde kurgulanmıştır. Bu nedenle sonuçlar gerçek kullanıcı başarısının kanıtı
değildir; yalnızca değerlendirme düzeneğinin doğru çalıştığını ve yöntemlerin nasıl
karşılaştırılacağını gösterir. Gerçek değerlendirme için gerçek kullanıcı yorumları gerekir.
