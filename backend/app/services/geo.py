"""Mesafe hesabı ve nokta -> il/ilçe bulma."""
import math

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models import District, Province

EARTH_RADIUS_M = 6_371_000

# Türkiye'yi kabaca çevreleyen kutu
TURKEY_BBOX = (35.8, 25.6, 42.2, 44.9)  # min_lat, min_lng, max_lat, max_lng


def haversine_m(lat1: float, lng1: float, lat2: float, lng2: float) -> float:
    """İki koordinat arası kuş uçuşu mesafe (metre)."""
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dphi = math.radians(lat2 - lat1)
    dlmb = math.radians(lng2 - lng1)
    a = math.sin(dphi / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dlmb / 2) ** 2
    return 2 * EARTH_RADIUS_M * math.asin(math.sqrt(a))


def bbox_around(lat: float, lng: float, radius_m: float) -> tuple[float, float, float, float]:
    dlat = radius_m / 111_320
    dlng = radius_m / (111_320 * max(math.cos(math.radians(lat)), 0.01))
    return lat - dlat, lng - dlng, lat + dlat, lng + dlng


def in_turkey(lat: float, lng: float) -> bool:
    min_lat, min_lng, max_lat, max_lng = TURKEY_BBOX
    return min_lat <= lat <= max_lat and min_lng <= lng <= max_lng


def locate_district(db: Session, lat: float, lng: float) -> District | None:
    """Noktayı içeren ilçeyi bulur.

    Sınır kutusu noktayı içeren ilçeler arasından merkezi en yakın olanı seçer.
    Poligon yerine kutu kullandığı için sınıra çok yakın noktalarda yaklaşık sonuç verir.
    """
    if not in_turkey(lat, lng):
        return None
    candidates = db.scalars(
        select(District).where(
            District.min_lat <= lat, District.max_lat >= lat,
            District.min_lng <= lng, District.max_lng >= lng,
        )
    ).all()
    if not candidates:
        return None

    def score(d: District) -> float:
        # Kutuya göre normalize edilmiş merkez uzaklığı: küçük ilçeler haksız yere kaybetmesin
        h = max(d.max_lat - d.min_lat, 1e-6)
        w = max(d.max_lng - d.min_lng, 1e-6)
        return ((lat - d.lat) / h) ** 2 + ((lng - d.lng) / w) ** 2

    return min(candidates, key=score)


def default_region(db: Session) -> tuple[Province | None, District | None]:
    from app.core.config import settings
    from app.core.text import normalize

    province = db.scalar(select(Province).where(Province.name_norm == normalize(settings.default_province)))
    district = None
    if province:
        district = db.scalar(
            select(District).where(
                District.province_id == province.id,
                District.name_norm == normalize(settings.default_district),
            )
        )
    return province, district
