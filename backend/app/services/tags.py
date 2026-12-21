"""Etiket listesi ve OSM etiketlerinden çıkarım kuralları."""
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models import Tag

TAGS: list[tuple[str, str]] = [
    ("sessiz", "Sessiz"),
    ("manzarali", "Manzaralı"),
    ("tarihi", "Tarihi"),
    ("sanat", "Sanat"),
    ("calismaya-uygun", "Çalışmaya uygun"),
    ("ekonomik", "Ekonomik"),
    ("evcil-hayvan-dostu", "Evcil hayvan dostu"),
    ("acik-hava", "Açık hava"),
    ("engelsiz", "Engelsiz erişim"),
    ("kitap", "Kitap ve okuma"),
]

CATEGORY_NAMES = {
    "cafe": "Kafe",
    "museum": "Müze",
    "gallery": "Galeri",
    "historic": "Tarihi yapı",
    "culture": "Kültür merkezi",
}

INDOOR_CATEGORIES = {"cafe", "museum", "gallery", "culture"}


def ensure_tags(db: Session) -> dict[str, Tag]:
    existing = {t.slug: t for t in db.scalars(select(Tag))}
    for slug, name in TAGS:
        if slug not in existing:
            tag = Tag(slug=slug, name=name)
            db.add(tag)
            existing[slug] = tag
    db.flush()
    return existing


def tags_from_osm(category: str, osm: dict[str, str]) -> set[str]:
    """OSM etiketlerinden güvenle çıkarılabilen etiketler. Kanıt yoksa etiket eklenmez."""
    result: set[str] = set()
    if category == "historic" or "historic" in osm or osm.get("heritage"):
        result.add("tarihi")
    if category in ("gallery",) or osm.get("tourism") == "gallery" or osm.get("amenity") == "arts_centre":
        result.add("sanat")
    if osm.get("museum") in ("art",):
        result.add("sanat")
    if osm.get("museum") in ("history", "archaeological", "military"):
        result.add("tarihi")
    if osm.get("internet_access") in ("wlan", "yes", "wifi") and category == "cafe":
        result.add("calismaya-uygun")
    if osm.get("dog") in ("yes", "leashed") or osm.get("pets") == "yes":
        result.add("evcil-hayvan-dostu")
    if osm.get("outdoor_seating") == "yes" or osm.get("garden") == "yes":
        result.add("acik-hava")
    if category == "historic" and osm.get("historic") in ("castle", "ruins", "archaeological_site", "fort", "city_gate"):
        result.add("acik-hava")
    if osm.get("wheelchair") == "yes":
        result.add("engelsiz")
    if osm.get("amenity") == "library" or osm.get("books") or osm.get("shop") == "books":
        result.add("kitap")
    if osm.get("tourism") == "viewpoint" or osm.get("viewpoint") == "yes":
        result.add("manzarali")
    return result
