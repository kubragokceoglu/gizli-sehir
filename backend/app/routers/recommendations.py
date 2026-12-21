"""Sana Özel, Gizli Mekanlar, Sürpriz Mekan ve Akıllı Rota."""
import random
from datetime import datetime
from zoneinfo import ZoneInfo

from fastapi import APIRouter, HTTPException, Query
from sqlalchemy.orm import Session

from app.core import recommendation_settings as cfg
from app.core.deps import DbSession, OptionalUser
from app.models import District, Place, Province, User
from app.schemas import (
    Recommendation,
    RecommendationPage,
    RouteIn,
    RouteOut,
    RouteStopOut,
)
from app.services import weather as weather_service
from app.services.geo import haversine_m
from app.services.recommender import Context, PlaceStats, ScoredPlace, rank_hidden, score_places
from app.services.region_service import (
    RatingSummary,
    rating_summaries,
    region_district_ids,
    region_places,
    to_stats,
    user_in_region,
    user_weights,
)
from app.services.route_planner import RouteCandidate, pick_stops, plan_route
from app.services.tags import TAGS
from app.services.serializers import first_photos, place_summary

router = APIRouter(tags=["Öneriler"])

TZ = ZoneInfo("Europe/Istanbul")
TAG_NAMES = dict(TAGS)


def _region_center(db: Session, district_id: int | None, province_id: int | None) -> tuple[float, float]:
    if district_id is not None:
        d = db.get(District, district_id)
        return d.lat, d.lng
    p = db.get(Province, province_id)
    if p is None:
        raise HTTPException(404, "İl bulunamadı.")
    return p.lat, p.lng


def _now_hour(hour: int | None) -> int:
    return hour if hour is not None else datetime.now(TZ).hour


def _score_region(
    db: Session, user: User | None, district_id: int | None, province_id: int | None,
    lat: float | None, lng: float | None, mood: str | None, hour: int | None,
) -> tuple[list[Place], dict[int, RatingSummary], list[PlaceStats], list[ScoredPlace], dict | None, bool]:
    ids = region_district_ids(db, district_id, province_id)
    places = region_places(db, ids)
    summaries = rating_summaries(db, [p.id for p in places])
    stats = to_stats(places, summaries)
    clat, clng = _region_center(db, district_id, province_id)
    weather = weather_service.get_weather(clat, clng)
    # Kullanıcı seçili bölgede değilse yakınlık hesaba katılmaz
    used_location = lat is not None and lng is not None and user_in_region(db, lat, lng, ids)
    distances = {p.id: haversine_m(lat, lng, p.lat, p.lng) for p in places} if used_location else None
    scored = score_places(
        stats, user_weights=user_weights(db, user), ctx=Context(hour=_now_hour(hour), weather=weather),
        distances=distances, mood=mood,
    )
    return places, summaries, stats, scored, weather, used_location


@router.get("/recommendations/for-you", summary="Kişisel öneriler (ruh hali, saat ve hava durumuna göre)", response_model=RecommendationPage)
def for_you(
    db: DbSession,
    user: OptionalUser,
    district_id: int | None = None,
    province_id: int | None = None,
    lat: float | None = None,
    lng: float | None = None,
    mood: str | None = Query(default=None, pattern="^(focus|relax|inspire)$"),
    hour: int | None = Query(default=None, ge=0, le=23),
    limit: int = Query(default=20, ge=1, le=50),
) -> RecommendationPage:
    places, summaries, _, scored, weather, used_location = _score_region(
        db, user, district_id, province_id, lat, lng, mood, hour
    )
    by_id = {p.id: p for p in places}
    top = scored[:limit]
    photos = first_photos(db, [s.place_id for s in top])
    items = [
        Recommendation(
            place=place_summary(by_id[s.place_id], summaries[s.place_id], distance_m=s.distance_m,
                                badge=s.badge, photo_url=photos.get(s.place_id)),
            score=round(s.score, 4),
            components={k: (round(v, 4) if v is not None else None) for k, v in s.components.items()},
            weights_used={k: round(v, 4) for k, v in s.weights_used.items()},
            explanation=s.explanation,
        )
        for s in top
    ]
    message = None
    if not places:
        message = "Bu bölgede henüz mekan yok. İlçenin mekanları yükleniyor olabilir."
    elif user is None:
        message = "Giriş yaparsan öneriler ilgi alanlarına göre kişiselleşir."
    return RecommendationPage(items=items, weather=weather, used_location=used_location, message=message)


@router.get("/recommendations/hidden", summary="Bölgenin gizli mekanları (az bilinen ama iyi puanlı)", response_model=RecommendationPage)
def hidden_places(
    db: DbSession,
    district_id: int | None = None,
    province_id: int | None = None,
    lat: float | None = None,
    lng: float | None = None,
    limit: int = Query(default=20, ge=1, le=50),
) -> RecommendationPage:
    ids = region_district_ids(db, district_id, province_id)
    places = region_places(db, ids)
    summaries = rating_summaries(db, [p.id for p in places])
    by_id = {p.id: p for p in places}
    ranked = rank_hidden(to_stats(places, summaries))[:limit]
    photos = first_photos(db, [pid for pid, _ in ranked])
    items = []
    for pid, score in ranked:
        s = summaries[pid]
        dist = haversine_m(lat, lng, by_id[pid].lat, by_id[pid].lng) if lat is not None and lng is not None else None
        explanation = (
            f"Ortalama {s.average:.1f}/5 puan, yalnızca {s.count} yorum: kaliteli ama az bilinen."
        ).replace(".", ",", 1)
        items.append(Recommendation(
            place=place_summary(by_id[pid], s, distance_m=dist,
                                badge="Gizli mekan" if score >= 0.5 else None, photo_url=photos.get(pid)),
            score=round(score, 4), components={"hidden": round(score, 4)}, weights_used={"hidden": 1.0},
            explanation=explanation,
        ))
    message = None
    if not items:
        message = "Bu bölgede henüz yeterli yorum yok. Yorumu olmayan mekanlar 'Keşfedilmeyi bekliyor' etiketiyle haritada."
    return RecommendationPage(items=items, weather=None, used_location=False, message=message)


@router.get("/recommendations/surprise", response_model=Recommendation, summary="Sürpriz: üst sıralardan rastgele bir gizli mekan")
def surprise(
    db: DbSession,
    user: OptionalUser,
    district_id: int | None = None,
    province_id: int | None = None,
    lat: float | None = None,
    lng: float | None = None,
) -> Recommendation:
    """Sürpriz mekan: kişisel skoru en yüksek 10 mekandan rastgele biri."""
    page = for_you(db, user, district_id, province_id, lat, lng, None, None, 10)
    if not page.items:
        raise HTTPException(404, "Bu bölgede önerilecek mekan bulunamadı.")
    return random.choice(page.items)


@router.post("/routes/plan", summary="Yakındaki, ilgi alanlarına en çok uyan mekanlarla yürüyüş rotası (≤10 durak)", response_model=RouteOut)
def plan(body: RouteIn, db: DbSession) -> RouteOut:
    if body.district_id is None and body.province_id is None:
        raise HTTPException(400, "İlçe veya il seçilmelidir.")
    # "Yakın" ilçe sınırına takılmasın: ilin yüklenmiş tüm ilçeleri aday, yarıçap filtreyi yapar
    province_id = body.province_id
    if body.district_id is not None:
        district = db.get(District, body.district_id)
        if district is None:
            raise HTTPException(404, "İlçe bulunamadı.")
        province_id = district.province_id
    ids = set(region_district_ids(db, None, province_id))
    if body.district_id is not None:
        ids.add(body.district_id)
    places = region_places(db, list(ids))
    summaries = rating_summaries(db, [p.id for p in places])
    stats_by_id = {s.place_id: s for s in to_stats(places, summaries)}
    by_id = {p.id: p for p in places}
    wanted = set(body.tag_slugs)
    candidates = [
        RouteCandidate(p.id, p.name, p.category, p.lat, p.lng, frozenset(stats_by_id[p.id].tags))
        for p in places
        if not body.categories or p.category in body.categories
    ]
    chosen = pick_stops(candidates, body.start_lat, body.start_lng, wanted, max_stops=body.stop_count)
    stops = plan_route(chosen, body.start_lat, body.start_lng)
    out = [
        RouteStopOut(
            order=st.order,
            place=place_summary(by_id[st.candidate.place_id], summaries[st.candidate.place_id]),
            walk_m=round(st.walk_m), walk_min=round(st.walk_min, 1), visit_min=st.visit_min,
            arrive_at_min=round(st.arrive_at_min, 1),
            matched_tags=sorted(wanted & st.candidate.tags),
            missing_tags=sorted(wanted - st.candidate.tags),
            inferred_tags=sorted(wanted & summaries[st.candidate.place_id].inferred_tags),
        )
        for st in stops
    ]
    total_walk = sum(s.walk_m for s in stops)
    total_min = sum(s.walk_min + s.visit_min for s in stops)
    radius_km = f"{cfg.ROUTE_RADIUS_M / 1000:g}".replace(".", ",")
    notes = []
    if not out:
        notes.append(f"Başlangıca {radius_km} km içinde uygun mekan bulunamadı. Mekan türü filtresini azaltmayı "
                     "ya da başka bir başlangıç noktası seçmeyi deneyin.")
    elif len(out) < body.stop_count:
        notes.append(f"Başlangıca {radius_km} km içinde uygun yalnızca {len(out)} mekan var.")
    # Hiçbir durağın sağlamadığı etiketleri açıkça söyle (veri uydurulmaz)
    absent = [TAG_NAMES[t] for t in sorted(wanted) if t in TAG_NAMES and not any(t in st.candidate.tags for st in stops)]
    if out and absent:
        names = ", ".join(f"'{n}'" for n in absent)
        notes.append(f"{names} bilgisi bu çevredeki mekanlarda yok (OpenStreetMap'te az girilmiş); "
                     "en çok uyan mekanlar gösteriliyor.")
    notes.append("Mesafeler kuş uçuşudur, süreler tahminidir (yürüme 4,5 km/s, kafe 45 dk, kültürel nokta 40 dk).")
    return RouteOut(
        stops=out, total_walk_m=round(total_walk), total_min=round(total_min, 1),
        stop_count=body.stop_count, note=" ".join(notes),
    )
