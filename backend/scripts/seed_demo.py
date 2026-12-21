"""Ankara için demo kullanıcı ve yorum üretir. Hepsi is_demo=True ile işaretlenir.

UYARI: Bu veriler GERÇEK DEĞİLDİR. Uygulamayı ve öneri motorunu göstermek için
rastgele (sabit tohumla, tekrarlanabilir) üretilir. Uygulamada "Demo verisi" etiketiyle görünür.

Çalıştırma:
    .venv/bin/python -m scripts.seed_demo            # üret
    .venv/bin/python -m scripts.seed_demo --delete   # tüm demo veriyi tek komutla sil
"""
import argparse
import random
import secrets

from sqlalchemy import delete, func, select

from app.core.database import SessionLocal, init_db
from app.core.security import hash_password
from app.core.text import normalize
from app.models import District, Place, PlaceTag, Province, Review, Tag, User, UserPreference
from app.services.tags import TAGS

SEED = 42
DEMO_DOMAIN = "demo.gizlisehir.local"

FIRST_NAMES = [
    "Elif", "Can", "Zeynep", "Mert", "Deniz", "Ece", "Burak", "Selin", "Kerem", "Defne", "Emre", "Ada",
    "Onur", "İpek", "Barış", "Naz", "Kaan", "Duru", "Arda", "Melis", "Ozan", "Ceren", "Umut", "Asya",
]

COMMENTS = {
    5: ["Gerçekten saklı bir hazine, tekrar geleceğim.", "Sakin ve özenli bir yer, çok beğendim.",
        "Beklentimin çok üstündeydi.", "Kalabalıktan uzak, huzurlu bir ortam."],
    4: ["Güzel bir yer, tavsiye ederim.", "Ortamı hoş, fiyatlar makul.", "Bir kez daha uğrarım."],
    3: ["Fena değil ama sıradan.", "Ortalama bir deneyimdi.", "Yoğun saatlerde biraz gürültülü."],
    2: ["Beklediğim gibi değildi.", "Hizmet yavaştı."],
    1: ["Tavsiye etmiyorum."],
}


def delete_demo() -> None:
    with SessionLocal() as db:
        n_reviews = db.execute(delete(Review).where(Review.is_demo.is_(True))).rowcount
        demo_ids = list(db.scalars(select(User.id).where(User.is_demo.is_(True))))
        db.execute(delete(UserPreference).where(UserPreference.user_id.in_(demo_ids)))
        n_users = db.execute(delete(User).where(User.is_demo.is_(True))).rowcount
        db.commit()
    print(f"Silindi: {n_reviews} demo yorum, {n_users} demo kullanıcı.")


def seed(province_name: str, n_users: int) -> None:
    rng = random.Random(SEED)
    with SessionLocal() as db:
        if db.scalar(select(func.count(User.id)).where(User.is_demo.is_(True))):
            raise SystemExit("Demo veri zaten var. Önce --delete ile silin.")
        province = db.scalar(select(Province).where(Province.name_norm == normalize(province_name)))
        if province is None:
            raise SystemExit("İl bulunamadı; önce il/ilçe ve mekan verisini yükleyin.")
        places = list(db.scalars(
            select(Place).join(District, District.id == Place.district_id)
            .where(District.province_id == province.id, Place.status == "approved")
        ))
        if not places:
            raise SystemExit("Bu ilde mekan yok; önce scripts.load_places çalıştırın.")
        place_tags: dict[int, set[str]] = {p.id: set() for p in places}
        for pid, slug in db.execute(
            select(PlaceTag.place_id, Tag.slug).join(Tag, Tag.id == PlaceTag.tag_id)
            .where(PlaceTag.place_id.in_([p.id for p in places]))
        ):
            place_tags[pid].add(slug)

        # Gizli "gerçek kalite" ve "bilinirlik": bilinirlik Zipf dağılımı (birkaç mekan çok popüler)
        order = places[:]
        rng.shuffle(order)
        exposure = {p.id: 1.0 / (rank + 1) ** 0.8 for rank, p in enumerate(order)}
        quality = {p.id: rng.betavariate(5, 2) for p in places}
        tag_slugs = [s for s, _ in TAGS]
        unusable = hash_password(secrets.token_urlsafe(24))  # demo hesaplarla giriş yapılamaz

        total_reviews = 0
        for i in range(n_users):
            name = f"{FIRST_NAMES[i % len(FIRST_NAMES)]} (demo)"
            user = User(name=name, email=f"demo{i + 1}@{DEMO_DOMAIN}", password_hash=unusable,
                        role="user", is_demo=True, survey_done=True)
            db.add(user)
            db.flush()
            likes = set(rng.sample(tag_slugs, k=rng.randint(2, 3)))
            k = rng.randint(10, 30)
            weights = [exposure[p.id] * (1 + 3 * len(likes & place_tags[p.id])) for p in places]
            chosen: set[int] = set()
            attempts = 0
            while len(chosen) < min(k, len(places)) and attempts < k * 20:
                attempts += 1
                chosen.add(rng.choices(places, weights=weights, k=1)[0].id)
            for pid in chosen:
                match = len(likes & place_tags[pid])
                base = 1.6 + 2.6 * quality[pid] + 0.4 * match + rng.gauss(0, 0.4)

                def score(offset: float = 0.0) -> int:
                    return max(1, min(5, round(base + offset + rng.gauss(0, 0.7))))

                avg_hint = max(1, min(5, round(base)))
                db.add(Review(
                    user_id=user.id, place_id=pid, ambiance=score(), price=score(-0.2),
                    quietness=score(0.3 if "sessiz" in place_tags[pid] else -0.2), service=score(),
                    comment=rng.choice(COMMENTS[avg_hint]) if rng.random() < 0.7 else None, is_demo=True,
                ))
                total_reviews += 1
        db.commit()
    print(f"{n_users} demo kullanıcı ve {total_reviews} demo yorum üretildi ({province_name}, {len(places)} mekan).")
    print("Not: Demo veri gerçek değildir; tek komutla silmek için --delete kullanın.")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--delete", action="store_true", help="Tüm demo veriyi sil")
    parser.add_argument("--province", default="Ankara")
    parser.add_argument("--users", type=int, default=60)
    args = parser.parse_args()
    init_db()
    if args.delete:
        delete_demo()
    else:
        seed(args.province, args.users)


if __name__ == "__main__":
    main()
