"""Model -> şema dönüştürücüler (router'larda tekrar etmemek için)."""
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models import District, Place, PlacePhoto, User
from app.schemas import DistrictRef, PlaceSummary, UserOut
from app.services.region_service import RatingSummary


def media_url(file_path: str) -> str:
    return f"/media/{file_path}"


def user_out(user: User) -> UserOut:
    home = None
    if user.home_district is not None:
        d: District = user.home_district
        home = DistrictRef(id=d.id, name=d.name, province_id=d.province_id, province_name=d.province.name)
    return UserOut(
        id=user.id, name=user.name, email=user.email, role=user.role,
        survey_done=user.survey_done, home_district=home, created_at=user.created_at,
    )


def first_photos(db: Session, place_ids: list[int]) -> dict[int, str]:
    result: dict[int, str] = {}
    if not place_ids:
        return result
    for i in range(0, len(place_ids), 800):
        rows = db.execute(
            select(PlacePhoto.place_id, PlacePhoto.file_path)
            .where(PlacePhoto.place_id.in_(place_ids[i:i + 800]))
            .order_by(PlacePhoto.id)
        )
        for pid, path in rows:
            result.setdefault(pid, media_url(path))
    return result


def place_summary(
    place: Place,
    summary: RatingSummary | None,
    *,
    distance_m: float | None = None,
    badge: str | None = None,
    photo_url: str | None = None,
) -> PlaceSummary:
    summary = summary or RatingSummary()
    return PlaceSummary(
        id=place.id, name=place.name, category=place.category, lat=place.lat, lng=place.lng,
        district_id=place.district_id, tags=sorted(summary.tags),
        inferred_tags=sorted(summary.inferred_tags),
        rating=round(summary.average, 2) if summary.average is not None else None,
        review_count=summary.count, price_level=place.price_level,
        distance_m=round(distance_m) if distance_m is not None else None,
        badge=badge, status=place.status, photo_url=photo_url,
    )
