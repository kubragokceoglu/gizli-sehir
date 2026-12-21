"""Bir ilçenin mekanlarını OpenStreetMap'ten (Overpass) çekip veritabanına kaydeder.

- Ankara ilçeleri scriptle önceden yüklenir; diğer ilçeler ilk seçildiğinde yüklenir.
- Aynı ilçe için aynı anda iki yükleme yapılmaz (ilçe başına kilit + load_status).
- Adsız kayıtlar alınmaz, aynı OSM kaydı ve yakın konumdaki aynı adlı kayıtlar elenir.
"""
import logging
import threading
from collections.abc import Callable
from datetime import UTC, datetime

from sqlalchemy import select
from sqlalchemy.orm import Session, sessionmaker

from app.core.text import normalize
from app.models import District, Place, PlaceTag, Province
from app.services.geo import haversine_m
from app.services.overpass import OverpassError, run_query
from app.services.tag_inference import infer_for_places, viewpoints_from_elements
from app.services.tags import ensure_tags, tags_from_osm

log = logging.getLogger(__name__)

HISTORIC_VALUES = (
    "castle|monument|ruins|archaeological_site|building|fort|city_gate|tomb|mosque|church|"
    "aqueduct|bridge|manor|palace|caravanserai|bath|fountain|citywalls|tower|house"
)

DUPLICATE_RADIUS_M = 60

_locks: dict[int, threading.Lock] = {}
_locks_guard = threading.Lock()


def _lock_for(district_id: int) -> threading.Lock:
    with _locks_guard:
        return _locks.setdefault(district_id, threading.Lock())


def build_query(district_osm_id: int) -> str:
    area_id = 3_600_000_000 + district_osm_id
    return f"""
[out:json][timeout:180];
area(id:{area_id})->.a;
(
  nwr(area.a)["amenity"="cafe"]["name"];
  nwr(area.a)["tourism"="museum"]["name"];
  nwr(area.a)["tourism"="gallery"]["name"];
  nwr(area.a)["amenity"~"^(arts_centre|theatre|library)$"]["name"];
  nwr(area.a)["historic"~"^({HISTORIC_VALUES})$"]["name"];
  node(area.a)["tourism"="viewpoint"];
);
out tags center;
"""


def category_of(tags: dict[str, str]) -> str | None:
    if tags.get("tourism") == "museum":
        return "museum"
    if tags.get("tourism") == "gallery":
        return "gallery"
    if tags.get("amenity") == "cafe":
        return "cafe"
    if tags.get("amenity") in ("arts_centre", "theatre", "library"):
        return "culture"
    if tags.get("historic"):
        return "historic"
    return None


def _address(tags: dict[str, str]) -> str | None:
    parts = [
        tags.get("addr:neighbourhood") or tags.get("addr:suburb"),
        " ".join(p for p in (tags.get("addr:street"), tags.get("addr:housenumber")) if p),
    ]
    text = ", ".join(p for p in parts if p)
    return text or None


def parse_elements(elements: list[dict]) -> list[dict]:
    """Overpass öğelerini mekan sözlüklerine çevirir; adsız ve tekrar edenleri eler."""
    result: list[dict] = []
    seen_osm: set[tuple[str, int]] = set()
    for e in elements:
        tags = e.get("tags") or {}
        name = (tags.get("name") or "").strip()
        if not name:
            continue
        category = category_of(tags)
        if category is None:
            continue
        if "lat" in e:
            lat, lng = e["lat"], e["lon"]
        elif "center" in e:
            lat, lng = e["center"]["lat"], e["center"]["lon"]
        else:
            continue
        key = (e["type"], e["id"])
        if key in seen_osm:
            continue
        seen_osm.add(key)
        name_norm = normalize(name)
        # Aynı ad + aynı kategori + çok yakın: aynı mekanın iki kaydı (ör. bina ve nokta)
        if any(
            r["name_norm"] == name_norm and r["category"] == category
            and haversine_m(r["lat"], r["lng"], lat, lng) < DUPLICATE_RADIUS_M
            for r in result
        ):
            continue
        result.append({
            "osm_type": e["type"],
            "osm_id": e["id"],
            "name": name,
            "name_norm": name_norm,
            "category": category,
            "lat": lat,
            "lng": lng,
            "address": _address(tags),
            "opening_hours": tags.get("opening_hours"),
            "website": tags.get("website") or tags.get("contact:website"),
            "description": tags.get("description:tr") or tags.get("description"),
            "tag_slugs": sorted(tags_from_osm(category, tags)),
        })
    return result


def save_places(db: Session, district: District, items: list[dict]) -> int:
    tag_map = ensure_tags(db)
    existing = {
        (t, i) for t, i in db.execute(
            select(Place.osm_type, Place.osm_id).where(Place.osm_id.is_not(None))
        )
    }
    added = 0
    for item in items:
        if (item["osm_type"], item["osm_id"]) in existing:
            continue
        place = Place(
            osm_type=item["osm_type"], osm_id=item["osm_id"], district_id=district.id,
            name=item["name"][:200], name_norm=item["name_norm"][:200], category=item["category"],
            description=item["description"], lat=item["lat"], lng=item["lng"],
            address=item["address"], opening_hours=item["opening_hours"],
            website=item["website"], status="approved", source="osm",
        )
        for slug in item["tag_slugs"]:
            place.tags.append(PlaceTag(tag_id=tag_map[slug].id, source="osm"))
        db.add(place)
        added += 1
    return added


FetchFn = Callable[[str], dict]


HUB_MIN_PLACES = 5


def _median(values: list[float]) -> float:
    v = sorted(values)
    mid = len(v) // 2
    return v[mid] if len(v) % 2 else (v[mid - 1] + v[mid]) / 2


def refresh_hub(db: Session, district: District) -> None:
    """İlçe ve ilin "merkez" noktasını mekanların medyan konumuna çeker.

    OSM'den gelen merkez, sınırın kutu ortasıdır; Çankaya gibi kırsala uzanan ilçelerde bu nokta
    şehirden kilometrelerce uzakta kalır. Rota başlangıcı ve yakınlık için mekanların yoğunlaştığı
    nokta daha anlamlıdır. Medyan, uçtaki tek tük mekanlardan etkilenmez. Yeterli mekan yoksa
    OSM merkezi korunur.
    """
    db.flush()  # oturumda autoflush kapalı: yeni eklenen mekanlar sorguda görünsün
    rows = db.execute(select(Place.lat, Place.lng).where(Place.district_id == district.id)).all()
    if len(rows) >= HUB_MIN_PLACES:
        district.lat = _median([r.lat for r in rows])
        district.lng = _median([r.lng for r in rows])
    rows = db.execute(
        select(Place.lat, Place.lng).join(District, District.id == Place.district_id)
        .where(District.province_id == district.province_id)
    ).all()
    if len(rows) >= HUB_MIN_PLACES:
        province = db.get(Province, district.province_id)
        province.lat = _median([r.lat for r in rows])
        province.lng = _median([r.lng for r in rows])


def load_district(
    session_factory: sessionmaker, district_id: int, fetch: FetchFn | None = None
) -> str:
    """İlçeyi yükler. Dönüş: son load_status. Başka bir yükleme sürüyorsa beklemeden döner."""
    fetch = fetch or (lambda q: run_query(q, timeout_s=200, rounds=2))
    lock = _lock_for(district_id)
    if not lock.acquire(blocking=False):
        return "loading"
    try:
        with session_factory() as db:
            district = db.get(District, district_id)
            if district is None:
                return "failed"
            if district.load_status == "loaded":
                return "loaded"
            district.load_status = "loading"
            db.commit()
            try:
                data = fetch(build_query(district.osm_id))
                elements = data.get("elements", [])
                items = parse_elements(elements)
                added = save_places(db, district, items)
                refresh_hub(db, district)  # flush: yeni mekanlar sorguda görünür
                places = list(db.scalars(select(Place).where(Place.district_id == district.id)))
                infer_for_places(db, places, viewpoints_from_elements(elements))
                district.load_status = "loaded"
                district.loaded_at = datetime.now(UTC)
                db.commit()
                log.info("%s: %d mekan eklendi", district.name, added)
            except (OverpassError, KeyError, ValueError) as exc:
                db.rollback()
                district = db.get(District, district_id)
                district.load_status = "failed"
                db.commit()
                log.warning("%s yüklenemedi: %s", district.name, exc)
            return district.load_status
    finally:
        lock.release()


def start_background_load(session_factory: sessionmaker, district_id: int) -> None:
    threading.Thread(target=load_district, args=(session_factory, district_id), daemon=True).start()
