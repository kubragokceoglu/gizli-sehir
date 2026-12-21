"""Öneri yöntemini "en popüler" ve "rastgele" ile karşılaştırır (Precision@5, @10, ortalama popülerlik).

Yöntem:
- Her kullanıcının beğenileri (ortalama puan >= 4) karıştırılır; %20'si TEST için ayrılır.
- Profil ve gizli skor YALNIZCA eğitim yorumlarıyla hesaplanır (test yorumları hiç görülmez).
- Kullanıcının eğitimde yorum yaptığı mekanlar aday listesinden çıkarılır.
- Precision@K = ilk K önerideki test beğenisi sayısı / K (kullanıcılar üzerinden ortalama).
- Ortalama popülerlik = önerilen mekanların eğitim yorum sayısı / bölgedeki en yüksek yorum sayısı.

ÖNEMLİ: Ankara'daki yorumlar demo veridir (scripts.seed_demo). Bu sonuçlar yöntemin
çalıştığını gösterir, gerçek kullanıcılar üzerindeki başarının kanıtı DEĞİLDİR.

Çalıştırma: .venv/bin/python -m scripts.evaluate [--province Ankara]
Sonuç: ../docs/degerlendirme-sonuclari.md
"""
import argparse
import random
from collections import defaultdict
from pathlib import Path

from sqlalchemy import select

from app.core.database import SessionLocal, init_db
from app.core.text import normalize
from app.models import District, Place, PlaceTag, Province, Review, Tag
from app.services.recommender import Context, PlaceStats, score_places

SEED = 7
TEST_RATIO = 0.2
MIN_LIKES = 5
LIKE_THRESHOLD = 4.0
OUT = Path(__file__).resolve().parents[2] / "docs" / "degerlendirme-sonuclari.md"


def precision_at(ranked: list[int], relevant: set[int], k: int) -> float:
    return len(set(ranked[:k]) & relevant) / k


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--province", default="Ankara")
    args = parser.parse_args()
    init_db()
    rng = random.Random(SEED)

    with SessionLocal() as db:
        province = db.scalar(select(Province).where(Province.name_norm == normalize(args.province)))
        places = list(db.scalars(
            select(Place).join(District, District.id == Place.district_id)
            .where(District.province_id == province.id, Place.status == "approved")
        ))
        place_ids = {p.id for p in places}
        tags: dict[int, set[str]] = defaultdict(set)
        for pid, slug in db.execute(select(PlaceTag.place_id, Tag.slug).join(Tag, Tag.id == PlaceTag.tag_id)):
            if pid in place_ids:
                tags[pid].add(slug)
        reviews = [r for r in db.scalars(select(Review)) if r.place_id in place_ids]
        n_demo = sum(1 for r in reviews if r.is_demo)

    by_user: dict[int, list[Review]] = defaultdict(list)
    for r in reviews:
        by_user[r.user_id].append(r)

    train: list[Review] = []
    test_likes: dict[int, set[int]] = {}
    for uid, rs in by_user.items():
        likes = [r for r in rs if r.average >= LIKE_THRESHOLD]
        if len(likes) < MIN_LIKES:
            train.extend(rs)
            continue
        rng.shuffle(likes)
        n_test = max(1, int(len(likes) * TEST_RATIO))
        held = {r.id for r in likes[:n_test]}
        test_likes[uid] = {r.place_id for r in likes[:n_test]}
        train.extend(r for r in rs if r.id not in held)

    # Eğitim verisinden mekan istatistikleri
    count: dict[int, int] = defaultdict(int)
    total: dict[int, float] = defaultdict(float)
    for r in train:
        count[r.place_id] += 1
        total[r.place_id] += r.average
    stats = [
        PlaceStats(place_id=p.id, category=p.category, lat=p.lat, lng=p.lng, tags=tags[p.id],
                   review_count=count[p.id], avg_rating=(total[p.id] / count[p.id]) if count[p.id] else None)
        for p in places
    ]
    max_count = max(count.values(), default=1) or 1
    popular_order = sorted(place_ids, key=lambda pid: -count[pid])

    train_by_user: dict[int, list[Review]] = defaultdict(list)
    for r in train:
        train_by_user[r.user_id].append(r)

    results = {name: {"p5": [], "p10": [], "pop": []} for name in ("Gizli Şehir (kişisel skor)", "Yalnız ilgi bileşeni", "En popüler", "Rastgele")}
    for uid, relevant in test_likes.items():
        seen = {r.place_id for r in train_by_user[uid]}
        # Profil: eğitimdeki beğenilerin etiketlerinden (0-1 normalize)
        weights: dict[str, float] = defaultdict(float)
        for r in train_by_user[uid]:
            if r.average >= LIKE_THRESHOLD:
                for t in tags[r.place_id]:
                    weights[t] += 1
        top = max(weights.values(), default=0)
        weights = {k: v / top for k, v in weights.items()} if top else {}

        ours = [s.place_id for s in score_places(stats, user_weights=weights, ctx=Context(hour=12)) if s.place_id not in seen]
        interest_only = [s.place_id for s in score_places(stats, user_weights=weights, ctx=Context(hour=12),
                                                          weights={"interest": 1.0}) if s.place_id not in seen]
        pop = [pid for pid in popular_order if pid not in seen]
        rnd = [pid for pid in place_ids if pid not in seen]
        rng.shuffle(rnd)
        for name, ranked in zip(results, (ours, interest_only, pop, rnd)):
            results[name]["p5"].append(precision_at(ranked, relevant, 5))
            results[name]["p10"].append(precision_at(ranked, relevant, 10))
            results[name]["pop"].append(sum(count[pid] for pid in ranked[:10]) / 10 / max_count)

    mean = lambda xs: sum(xs) / len(xs) if xs else 0.0  # noqa: E731
    lines = [
        "# Öneri motoru değerlendirme sonuçları",
        "",
        f"- Bölge: {args.province} ({len(places)} onaylı mekan)",
        f"- Yorum sayısı: {len(reviews)} (bunların {n_demo} tanesi demo veri)",
        f"- Değerlendirilen kullanıcı: {len(test_likes)} (en az {MIN_LIKES} beğenisi olanlar)",
        f"- Test oranı: beğenilerin %{int(TEST_RATIO * 100)}'si, tohum={SEED}",
        f"- Etiketi olan mekan: {sum(1 for p in places if tags[p.id])} / {len(places)} (etiketsiz mekanlarda ilgi bileşeni boştur)",
        "",
        "| Yöntem | Precision@5 | Precision@10 | Ortalama popülerlik (ilk 10) |",
        "|---|---|---|---|",
    ]
    for name, r in results.items():
        lines.append(f"| {name} | {mean(r['p5']):.3f} | {mean(r['p10']):.3f} | {mean(r['pop']):.3f} |")
    lines += [
        "",
        "Ortalama popülerlik 0 ile 1 arasındadır; düşük değer, yöntemin az bilinen mekanları önerdiğini gösterir.",
        "",
        "**Yorum:** Gizli Şehir bilerek popüler mekanları geri iter (gizli skor). Demo veride kullanıcıların",
        "gittiği yerler büyük ölçüde popülerliğe (Zipf dağılımı) göre seçildiği için \"En popüler\" yöntemi",
        "Precision@K'da önde olabilir. Gizli Şehir'in amacı isabet ile keşif arasında denge kurmaktır:",
        "ortalama popülerlik sütunu bu dengenin diğer yarısını gösterir.",
        "\"Yalnız ilgi bileşeni\" satırı ablasyondur: yalnızca etiket benzerliğiyle sıralar. Bunun da düşük",
        "çıkması, demo üreticide popülerliğin etiket eşleşmesinden çok daha baskın olduğunu ve etiket",
        "kapsamının dar olduğunu gösterir.",
        "",
        "**Uyarı:** Yorumlar demo veridir ve demo üretici, kullanıcıların etiket tercihlerine göre",
        "mekan seçecek şekilde kurgulanmıştır. Bu nedenle sonuçlar gerçek kullanıcı başarısının kanıtı",
        "değildir; yalnızca değerlendirme düzeneğinin doğru çalıştığını ve yöntemlerin nasıl",
        "karşılaştırılacağını gösterir. Gerçek değerlendirme için gerçek kullanıcı yorumları gerekir.",
    ]
    if not test_likes:
        lines.insert(2, "**Değerlendirilecek kullanıcı yok** (önce scripts.seed_demo çalıştırın).")
    OUT.parent.mkdir(exist_ok=True)
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines))
    print(f"\nKaydedildi: {OUT}")


if __name__ == "__main__":
    main()
