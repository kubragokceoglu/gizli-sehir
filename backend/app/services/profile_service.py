"""Kullanıcı tercih profili: anketten başlangıç profili, favori/puan/check-in ile güncelleme."""
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core import recommendation_settings as cfg
from app.models import CheckIn, Place, PlaceTag, Tag, User, UserPreference
from app.services.tags import ensure_tags

# Anket cevaplarının etiket ağırlıklarına karşılığı
SURVEY_ATMOSPHERE = {
    "quiet": {"sessiz": 1.0, "calismaya-uygun": 0.6, "kitap": 0.5},
    "lively": {"acik-hava": 0.7, "sanat": 0.5},
    "nature": {"acik-hava": 1.0, "manzarali": 0.9, "evcil-hayvan-dostu": 0.5},
}
SURVEY_BUDGET = {"low": {"ekonomik": 1.0}, "medium": {"ekonomik": 0.4}, "high": {}}
SURVEY_PLACE_TYPES = {
    "cafe": {"calismaya-uygun": 0.4},
    "museum": {"tarihi": 0.6, "sanat": 0.4},
    "gallery": {"sanat": 0.8},
    "historic": {"tarihi": 0.9, "acik-hava": 0.3},
    "culture": {"sanat": 0.6, "kitap": 0.4},
}


def survey_to_weights(
    interests: list[str], place_types: list[str], atmosphere: str | None, budget: str | None
) -> dict[str, float]:
    """Anket cevaplarını 0-1 aralığında etiket ağırlıklarına çevirir (en yüksek değer alınır)."""
    weights: dict[str, float] = {}

    def bump(mapping: dict[str, float]) -> None:
        for slug, w in mapping.items():
            weights[slug] = max(weights.get(slug, 0.0), w)

    bump({slug: 1.0 for slug in interests})
    for t in place_types:
        bump(SURVEY_PLACE_TYPES.get(t, {}))
    if atmosphere:
        bump(SURVEY_ATMOSPHERE.get(atmosphere, {}))
    if budget:
        bump(SURVEY_BUDGET.get(budget, {}))
    return {k: round(min(1.0, v), 3) for k, v in weights.items()}


def set_preferences(db: Session, user: User, weights: dict[str, float]) -> None:
    tag_map = ensure_tags(db)
    db.query(UserPreference).filter(UserPreference.user_id == user.id).delete()
    for slug, w in weights.items():
        if slug in tag_map and w > 0:
            db.add(UserPreference(user_id=user.id, tag_id=tag_map[slug].id, weight=min(1.0, max(0.0, w))))


def reinforce(db: Session, user: User, place: Place, event: str) -> None:
    """Favori, yüksek puan veya check-in sonrası mekanın etiketlerini kullanıcı profilinde güçlendirir."""
    step = cfg.PROFILE_STEP[event]
    tag_ids = list(db.scalars(select(PlaceTag.tag_id).where(PlaceTag.place_id == place.id)))
    if not tag_ids:
        return
    prefs = {
        p.tag_id: p for p in db.scalars(select(UserPreference).where(UserPreference.user_id == user.id))
    }
    for tag_id in tag_ids:
        pref = prefs.get(tag_id)
        if pref is None:
            db.add(UserPreference(user_id=user.id, tag_id=tag_id, weight=step))
        else:
            pref.weight = min(1.0, pref.weight + step)


BADGES = [
    ("first-step", "İlk adım", "İlk check-in'ini yaptın", lambda s: s["total"] >= 1),
    ("explorer", "Kâşif", "5 farklı mekanı ziyaret ettin", lambda s: s["places"] >= 5),
    ("traveler", "Gezgin", "3 farklı ilçede check-in yaptın", lambda s: s["districts"] >= 3),
    ("culture-hunter", "Kültür avcısı", "3 müze, galeri ya da kültür merkezi", lambda s: s["culture"] >= 3),
    ("coffee-lover", "Kahve tutkunu", "5 farklı kafe", lambda s: s["cafe"] >= 5),
    ("history-buff", "Tarih meraklısı", "3 tarihi yapı", lambda s: s["historic"] >= 3),
]


def passport(db: Session, user: User) -> dict:
    """Keşif pasaportu: check-in özetinden kazanılan rozetler ve ilçe damgaları."""
    rows = db.execute(
        select(CheckIn.place_id, Place.category, Place.district_id)
        .join(Place, Place.id == CheckIn.place_id)
        .where(CheckIn.user_id == user.id)
    ).all()
    places = {r[0]: r for r in rows}
    stats = {
        "total": len(rows),
        "places": len(places),
        "districts": len({r[2] for r in places.values() if r[2]}),
        "culture": sum(1 for r in places.values() if r[1] in ("museum", "gallery", "culture")),
        "cafe": sum(1 for r in places.values() if r[1] == "cafe"),
        "historic": sum(1 for r in places.values() if r[1] == "historic"),
    }
    from app.models import District

    district_counts: dict[int, int] = {}
    for r in places.values():
        if r[2]:
            district_counts[r[2]] = district_counts.get(r[2], 0) + 1
    stamps = []
    for did, n in sorted(district_counts.items(), key=lambda x: -x[1]):
        d = db.get(District, did)
        stamps.append({"district_id": did, "district": d.name, "province": d.province.name, "visits": n})
    badges = [
        {"code": code, "title": title, "description": desc, "earned": rule(stats)}
        for code, title, desc, rule in BADGES
    ]
    return {"stats": stats, "badges": badges, "stamps": stamps}


def tag_names(db: Session) -> dict[str, str]:
    return {t.slug: t.name for t in db.scalars(select(Tag))}
