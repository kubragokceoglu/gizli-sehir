"""Tahmine dayalı etiketleme: OSM'de etiket yoksa güvenilir ipuçlarından etiket çıkarır.

Kanıtlar:
1. Mekan adı: "Hypatia Kütüphane Kafe" -> Kitap ve okuma; "Teras Cafe" -> Manzaralı ve Açık hava.
2. OSM seyir noktası (tourism=viewpoint): 150 m yakınındaki mekan -> Manzaralı.

Bu etiketler veritabanında source="inferred" ile saklanır ve arayüzde "(tahmini)" diye gösterilir;
OSM'den ya da yorumlardan gelen doğrulanmış etiketlerle karıştırılmaz. Kurallar bilerek dar tutuldu:
yanlış etiket, eksik etiketten daha zararlıdır.
"""
from collections.abc import Iterable

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.text import normalize
from app.models import Place, PlaceTag
from app.services.geo import haversine_m
from app.services.tags import ensure_tags

INFERRED = "inferred"
VIEWPOINT_RADIUS_M = 150

# Ad içindeki kelime bu öneklerden biriyle başlıyorsa etiket verilir (Türkçe ekler için önek: "kitapligi").
NAME_PREFIXES: dict[str, tuple[str, ...]] = {
    "kitap": ("kitap", "kitab", "kutuphane", "sahaf", "edebiyat", "book", "librar"),
    "manzarali": ("manzara", "seyir", "teras", "terrace", "panorama", "rooftop"),
    "acik-hava": ("teras", "terrace", "rooftop"),
    "sanat": ("sanat",),
}
# Yalnızca tam kelime eşleşir: önek olarak fazla geniş kalırlar
# ("bahce" -> "Bahçelievler" semti, "art" -> "martı", "kule" -> kalenin burçları).
NAME_EXACT: dict[str, tuple[str, ...]] = {
    "manzarali": ("view", "cati", "catisi", "sky"),
    "acik-hava": ("bahce", "bahcesi", "bahcem", "garden", "gardens"),
    "sanat": ("art", "arts"),
    "calismaya-uygun": ("cowork", "coworking"),
}
# Kütüphane: okuma ve çalışma için kurulmuş yer (çocuk/bebek kütüphaneleri hariç)
NAME_EXTRA: dict[str, tuple[str, ...]] = {
    "calismaya-uygun": ("kutuphane", "librar"),
}
EXTRA_EXCLUDE = ("bebek", "cocuk")


def tags_from_name(name: str) -> set[str]:
    words = normalize(name).split()
    result: set[str] = set()
    for slug, prefixes in NAME_PREFIXES.items():
        if any(w.startswith(p) for w in words for p in prefixes):
            result.add(slug)
    if not any(w.startswith(x) for w in words for x in EXTRA_EXCLUDE):
        for slug, prefixes in NAME_EXTRA.items():
            if any(w.startswith(p) for w in words for p in prefixes):
                result.add(slug)
    for slug, exact in NAME_EXACT.items():
        if any(w in exact for w in words):
            result.add(slug)
    return result


def near_viewpoint(lat: float, lng: float, viewpoints: Iterable[tuple[float, float]],
                   radius_m: float = VIEWPOINT_RADIUS_M) -> bool:
    for vlat, vlng in viewpoints:
        # Ucuz ön eleme: ~0.002 derece ≈ 200 m
        if abs(vlat - lat) < 0.002 and abs(vlng - lng) < 0.003 and haversine_m(lat, lng, vlat, vlng) <= radius_m:
            return True
    return False


def viewpoints_from_elements(elements: list[dict]) -> list[tuple[float, float]]:
    """Overpass yanıtındaki seyir noktalarının konumları."""
    result = []
    for e in elements:
        if (e.get("tags") or {}).get("tourism") != "viewpoint":
            continue
        if "lat" in e:
            result.append((e["lat"], e["lon"]))
        elif "center" in e:
            result.append((e["center"]["lat"], e["center"]["lon"]))
    return result


def infer_for_places(db: Session, places: list[Place], viewpoints: list[tuple[float, float]] = ()) -> int:
    """Mekanlara tahmini etiket ekler; mekanda zaten olan etiketi tekrar eklemez. Eklenen etiket sayısı döner."""
    tag_map = ensure_tags(db)
    by_id = {t.id: slug for slug, t in tag_map.items()}
    existing: dict[int, set[str]] = {}
    ids = [p.id for p in places]
    for i in range(0, len(ids), 800):
        for pid, tag_id in db.execute(
            select(PlaceTag.place_id, PlaceTag.tag_id).where(PlaceTag.place_id.in_(ids[i:i + 800]))
        ):
            existing.setdefault(pid, set()).add(by_id[tag_id])
    added = 0
    for p in places:
        wanted = tags_from_name(p.name)
        if viewpoints and near_viewpoint(p.lat, p.lng, viewpoints):
            wanted.add("manzarali")
        for slug in sorted(wanted - existing.get(p.id, set())):
            db.add(PlaceTag(place_id=p.id, tag_id=tag_map[slug].id, source=INFERRED))
            added += 1
    return added
