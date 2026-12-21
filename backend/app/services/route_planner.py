"""Akıllı rota: başlangıca yakın, seçilen ilgi alanlarına en çok uyan mekanları seçer
ve en yakın komşu yöntemiyle yürüyüş sırasına koyar.

Seçim kuralı: uzaklık - eşleşen ilgi alanı sayısı × 1 km (küçük olan önce). Yani uyan mekan öne çıkar
ama rota şehrin iki ucuna dağılmaz.
Mesafeler kuş uçuşudur (Haversine), süreler tahminidir:
yürüme 4.5 km/s, kafede 45 dk, kültürel noktada 40 dk.
"""
from dataclasses import dataclass, field

from app.core import recommendation_settings as cfg
from app.services.geo import haversine_m


@dataclass
class RouteCandidate:
    place_id: int
    name: str
    category: str
    lat: float
    lng: float
    tags: frozenset[str] = field(default_factory=frozenset)


@dataclass
class RouteStop:
    order: int
    candidate: RouteCandidate
    walk_m: float
    walk_min: float
    visit_min: int
    arrive_at_min: float


def visit_minutes(category: str) -> int:
    return cfg.VISIT_MINUTES.get(category, cfg.VISIT_MINUTES["default"])


def walk_minutes(distance_m: float) -> float:
    return distance_m / 1000 / cfg.WALK_SPEED_KMH * 60


def pick_stops(
    candidates: list[RouteCandidate],
    start_lat: float,
    start_lng: float,
    wanted_tags: set[str],
    max_stops: int = cfg.ROUTE_DEFAULT_STOPS,
    radius_m: float = cfg.ROUTE_RADIUS_M,
    match_bonus_m: float = cfg.ROUTE_MATCH_BONUS_M,
) -> list[RouteCandidate]:
    """Yarıçap içindeki adaylardan "etkin uzaklığı" en küçük `max_stops` tanesi.

    Etkin uzaklık = gerçek uzaklık - uyan ilgi alanı sayısı × match_bonus_m.
    """
    nearby = []
    for c in candidates:
        d = haversine_m(start_lat, start_lng, c.lat, c.lng)
        if d <= radius_m:
            nearby.append((d - match_bonus_m * len(wanted_tags & c.tags), c.place_id, c))
    nearby.sort(key=lambda t: t[:2])
    return [t[2] for t in nearby[:max_stops]]


def plan_route(chosen: list[RouteCandidate], start_lat: float, start_lng: float) -> list[RouteStop]:
    """Seçilen mekanları en yakın komşu ile sıralar: her adımda şu anki noktaya en yakın durağa gidilir."""
    stops: list[RouteStop] = []
    used_min = 0.0
    cur_lat, cur_lng = start_lat, start_lng
    remaining = list(chosen)
    while remaining:
        c = min(remaining, key=lambda x: haversine_m(cur_lat, cur_lng, x.lat, x.lng))
        dist = haversine_m(cur_lat, cur_lng, c.lat, c.lng)
        walk = walk_minutes(dist)
        stops.append(RouteStop(
            order=len(stops) + 1, candidate=c, walk_m=dist, walk_min=walk,
            visit_min=visit_minutes(c.category), arrive_at_min=used_min + walk,
        ))
        used_min += walk + visit_minutes(c.category)
        cur_lat, cur_lng = c.lat, c.lng
        remaining.remove(c)
    return stops
