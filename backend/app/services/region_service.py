"""Bölge (ilçe veya il) bazlı mekan ve istatistik sorguları."""
from dataclasses import dataclass, field

from fastapi import HTTPException
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.models import District, Place, PlaceTag, Review, Tag, User, UserPreference
from app.services.geo import locate_district
from app.services.recommender import PlaceStats

# Yorumlardan türetilen etiketler için en az yorum sayısı
DERIVED_MIN_REVIEWS = 2


@dataclass
class RatingSummary:
    count: int = 0
    average: float | None = None
    ambiance: float | None = None
    price: float | None = None
    quietness: float | None = None
    service: float | None = None
    tags: set[str] = field(default_factory=set)
    # Yalnızca tahmine dayalı (source=inferred) olan etiketler; tags'in alt kümesi
    inferred_tags: set[str] = field(default_factory=set)


def region_district_ids(db: Session, district_id: int | None, province_id: int | None) -> list[int]:
    """İlçe seçiliyse o ilçe; 'Tüm ilçeler' seçiliyse ilin yalnızca yüklenmiş ilçeleri."""
    if district_id is not None:
        if db.get(District, district_id) is None:
            raise HTTPException(404, "İlçe bulunamadı.")
        return [district_id]
    if province_id is not None:
        return list(db.scalars(
            select(District.id).where(District.province_id == province_id, District.load_status == "loaded")
        ))
    raise HTTPException(400, "İlçe veya il seçilmelidir.")


def region_places(db: Session, district_ids: list[int]) -> list[Place]:
    if not district_ids:
        return []
    return list(db.scalars(
        select(Place).where(Place.district_id.in_(district_ids), Place.status == "approved")
    ))


def rating_summaries(db: Session, place_ids: list[int]) -> dict[int, RatingSummary]:
    """Mekan başına yorum sayısı, dört puanın ortalamaları ve kalıcı + türetilmiş etiketler."""
    result = {pid: RatingSummary() for pid in place_ids}
    if not place_ids:
        return result
    # SQLite'ın parametre sınırına takılmamak için parçalara böl
    for i in range(0, len(place_ids), 800):
        chunk = place_ids[i:i + 800]
        rows = db.execute(
            select(
                Review.place_id,
                func.count(Review.id),
                func.avg(Review.ambiance), func.avg(Review.price),
                func.avg(Review.quietness), func.avg(Review.service),
            ).where(Review.place_id.in_(chunk)).group_by(Review.place_id)
        )
        for pid, cnt, amb, pri, qui, ser in rows:
            s = result[pid]
            s.count = cnt
            s.ambiance, s.price, s.quietness, s.service = amb, pri, qui, ser
            s.average = (amb + pri + qui + ser) / 4
            if cnt >= DERIVED_MIN_REVIEWS:
                if qui >= 4.0:
                    s.tags.add("sessiz")
                if pri >= 4.0:
                    s.tags.add("ekonomik")
        verified: dict[int, set[str]] = {pid: set(result[pid].tags) for pid in chunk}  # yorumdan türetilenler
        for pid, slug, source in db.execute(
            select(PlaceTag.place_id, Tag.slug, PlaceTag.source)
            .join(Tag, Tag.id == PlaceTag.tag_id).where(PlaceTag.place_id.in_(chunk))
        ):
            result[pid].tags.add(slug)
            if source == "inferred":
                result[pid].inferred_tags.add(slug)
            else:
                verified[pid].add(slug)
        for pid in chunk:
            result[pid].inferred_tags -= verified[pid]
    return result


def to_stats(places: list[Place], summaries: dict[int, RatingSummary]) -> list[PlaceStats]:
    return [
        PlaceStats(
            place_id=p.id, category=p.category, lat=p.lat, lng=p.lng,
            tags=set(summaries[p.id].tags), review_count=summaries[p.id].count,
            avg_rating=summaries[p.id].average,
        )
        for p in places
    ]


def user_weights(db: Session, user: User | None) -> dict[str, float]:
    if user is None:
        return {}
    rows = db.execute(
        select(Tag.slug, UserPreference.weight)
        .join(Tag, Tag.id == UserPreference.tag_id)
        .where(UserPreference.user_id == user.id)
    )
    return {slug: w for slug, w in rows}


def user_in_region(db: Session, lat: float, lng: float, district_ids: list[int]) -> bool:
    district = locate_district(db, lat, lng)
    return district is not None and district.id in district_ids
