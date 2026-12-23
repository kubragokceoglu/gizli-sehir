"""Mekan listeleme/filtreleme, detay, mekan önerme, fotoğraf ve favoriler."""
import io
import uuid
from difflib import SequenceMatcher
from pathlib import Path

from fastapi import APIRouter, HTTPException, Query, UploadFile, status
from PIL import Image, ImageOps, UnidentifiedImageError
from sqlalchemy import select

from app.core.config import media_path, settings
from app.core.deps import CurrentUser, DbSession, OptionalUser
from app.core.text import normalize
from app.models import CheckIn, District, Favorite, Place, PlacePhoto, PlaceTag, Review, Tag
from app.schemas import (
    Category,
    PhotoOut,
    PlaceCreate,
    PlaceDetail,
    PlacePage,
    PlaceSummary,
    Ratings,
    SimilarPlace,
    TagOut,
)
from app.services import profile_service
from app.services.geo import bbox_around, haversine_m, locate_district
from app.services.recommender import badge_for, hidden_scores
from app.services.region_service import (
    rating_summaries,
    region_district_ids,
    region_places,
    to_stats,
)
from app.services.serializers import first_photos, media_url, place_summary, wiki_out
from app.services.tags import CATEGORY_NAMES, ensure_tags

router = APIRouter(tags=["Mekanlar"])

SIMILAR_RADIUS_M = 200


@router.get("/tags", summary="Etiket listesi", response_model=list[TagOut])
def tags(db: DbSession) -> list[TagOut]:
    ensure_tags(db)
    db.commit()
    return [TagOut.model_validate(t) for t in db.scalars(select(Tag).order_by(Tag.id))]


@router.get("/places", response_model=PlacePage, summary="Bölgedeki mekanlar: arama, filtre, sıralama")
def list_places(
    db: DbSession,
    district_id: int | None = None,
    province_id: int | None = None,
    min_lat: float | None = None,
    min_lng: float | None = None,
    max_lat: float | None = None,
    max_lng: float | None = None,
    q: str | None = Query(default=None, max_length=80),
    categories: list[Category] = Query(default=[]),
    tags: list[str] = Query(default=[]),
    min_rating: float | None = Query(default=None, ge=1, le=5),
    min_price_score: float | None = Query(default=None, ge=1, le=5),
    lat: float | None = None,
    lng: float | None = None,
    max_distance_m: float | None = Query(default=None, gt=0, le=50_000),
    sort: str = Query(default="name", pattern="^(name|distance|rating|hidden)$"),
    limit: int = Query(default=300, ge=1, le=500),
) -> PlacePage:
    """İlçeye, ile (yalnızca yüklenmiş ilçeler) veya görünen harita alanına göre sınırlı kayıt döndürür."""
    district_status = None
    if district_id is not None or province_id is not None:
        ids = region_district_ids(db, district_id, province_id)
        if district_id is not None:
            district_status = db.get(District, district_id).load_status
        places = region_places(db, ids)
    elif None not in (min_lat, min_lng, max_lat, max_lng):
        places = list(db.scalars(
            select(Place).where(
                Place.status == "approved",
                Place.lat.between(min_lat, max_lat), Place.lng.between(min_lng, max_lng),
            ).limit(settings.max_places_per_request * 4)
        ))
    else:
        raise HTTPException(400, "İlçe, il veya harita alanı belirtilmelidir.")

    if q:
        nq = normalize(q)
        places = [p for p in places if nq in p.name_norm]
    if categories:
        places = [p for p in places if p.category in categories]

    summaries = rating_summaries(db, [p.id for p in places])
    hidden = hidden_scores(to_stats(places, summaries))

    if tags:
        wanted = set(tags)
        places = [p for p in places if wanted <= summaries[p.id].tags]
    if min_rating is not None:
        places = [p for p in places if (summaries[p.id].average or 0) >= min_rating]
    if min_price_score is not None:
        places = [p for p in places if (summaries[p.id].price or 0) >= min_price_score]

    distances: dict[int, float] = {}
    if lat is not None and lng is not None:
        distances = {p.id: haversine_m(lat, lng, p.lat, p.lng) for p in places}
        if max_distance_m is not None:
            places = [p for p in places if distances[p.id] <= max_distance_m]

    if sort == "distance" and distances:
        places.sort(key=lambda p: distances[p.id])
    elif sort == "rating":
        places.sort(key=lambda p: -(summaries[p.id].average or 0))
    elif sort == "hidden":
        places.sort(key=lambda p: -(hidden.get(p.id) or -1))
    else:
        places.sort(key=lambda p: p.name_norm)

    total = len(places)
    limit = min(limit, settings.max_places_per_request)
    page = places[:limit]
    photos = first_photos(db, [p.id for p in page])
    stats_by_id = {s.place_id: s for s in to_stats(page, summaries)}
    items = [
        place_summary(
            p, summaries[p.id], distance_m=distances.get(p.id),
            badge=badge_for(stats_by_id[p.id], hidden.get(p.id)), photo_url=photos.get(p.id),
        )
        for p in page
    ]
    return PlacePage(items=items, total=total, truncated=total > limit, district_status=district_status)


@router.get("/places/similar", response_model=list[SimilarPlace], summary="Mekan önerirken yakındaki benzer adlı kayıtlar (mükerrer önleme)")
def similar(db: DbSession, name: str, lat: float, lng: float) -> list[SimilarPlace]:
    """Mekan önermeden önce: yakında benzer isimli mekan var mı?"""
    nn = normalize(name)
    if not nn:
        return []
    a, b, c, d = bbox_around(lat, lng, SIMILAR_RADIUS_M)
    near = db.scalars(
        select(Place).where(Place.lat.between(a, c), Place.lng.between(b, d), Place.status != "rejected")
    )
    result = []
    for p in near:
        dist = haversine_m(lat, lng, p.lat, p.lng)
        if dist > SIMILAR_RADIUS_M:
            continue
        ratio = SequenceMatcher(None, nn, p.name_norm).ratio()
        if ratio >= 0.75 or (len(nn) >= 4 and (nn in p.name_norm or p.name_norm in nn)):
            result.append(SimilarPlace(id=p.id, name=p.name, distance_m=round(dist), status=p.status))
    return sorted(result, key=lambda s: s.distance_m)


def _get_visible_place(db, place_id: int, user) -> Place:
    place = db.get(Place, place_id)
    if place is None:
        raise HTTPException(404, "Mekan bulunamadı.")
    if place.status != "approved":
        allowed = user is not None and (user.role == "admin" or place.created_by == user.id)
        if not allowed:
            raise HTTPException(404, "Mekan bulunamadı.")
    return place


@router.get("/places/{place_id}", summary="Mekan detayı: puanlar, fotoğraflar, yorumlar, gizli skor", response_model=PlaceDetail)
def detail(place_id: int, db: DbSession, user: OptionalUser) -> PlaceDetail:
    from app.routers.reviews import review_out

    place = _get_visible_place(db, place_id, user)
    # Gizli skor bölgeye göre hesaplanır: mekanın ilçesindeki onaylı mekanlar
    region = region_places(db, [place.district_id]) if place.district_id else [place]
    if place not in region:
        region.append(place)
    summaries = rating_summaries(db, [p.id for p in region])
    stats = to_stats(region, summaries)
    hidden = hidden_scores(stats)
    s = summaries[place.id]
    reviews = list(db.scalars(
        select(Review).where(Review.place_id == place.id).order_by(Review.created_at.desc())
    ))
    my_review = next((r.id for r in reviews if user and r.user_id == user.id), None)
    district = place.district
    tag_rows = db.execute(
        select(Tag).join(PlaceTag, PlaceTag.tag_id == Tag.id).where(PlaceTag.place_id == place.id)
    ).scalars().all()
    stored = {t.slug for t in tag_rows}
    return PlaceDetail(
        id=place.id, name=place.name, category=place.category,
        category_name=CATEGORY_NAMES[place.category], description=place.description,
        lat=place.lat, lng=place.lng, address=place.address, opening_hours=place.opening_hours,
        price_level=place.price_level, website=place.website, district_id=place.district_id,
        district_name=district.name if district else None,
        province_name=district.province.name if district else None,
        status=place.status, source=place.source,
        tags=[TagOut.model_validate(t) for t in tag_rows],
        derived_tags=sorted(s.tags - stored),
        inferred_tags=sorted(s.inferred_tags),
        ratings=Ratings(
            count=s.count, average=s.average, ambiance=s.ambiance, price=s.price,
            quietness=s.quietness, service=s.service,
        ),
        hidden_score=hidden.get(place.id),
        badge=badge_for(next(x for x in stats if x.place_id == place.id), hidden.get(place.id)),
        photos=[
            PhotoOut(id=ph.id, url=media_url(ph.file_path), uploaded_by=ph.uploaded_by,
                     is_mine=bool(user and ph.uploaded_by == user.id))
            for ph in place.photos
        ],
        wiki=wiki_out(place.wiki),
        reviews=[review_out(db, r) for r in reviews],
        is_favorite=bool(user and db.get(Favorite, (user.id, place.id))),
        my_review_id=my_review,
        visited_by_me=bool(user and db.scalar(
            select(CheckIn.id).where(CheckIn.user_id == user.id, CheckIn.place_id == place.id).limit(1)
        )),
    )


@router.post("/places", response_model=PlaceSummary, status_code=201, summary="Yeni mekan önerir (yönetici onayına düşer)")
def suggest_place(body: PlaceCreate, user: CurrentUser, db: DbSession) -> PlaceSummary:
    """Kullanıcı mekan önerir: ilçe konumdan otomatik bulunur, kayıt 'pending' başlar."""
    district = locate_district(db, body.lat, body.lng)
    if district is None:
        raise HTTPException(400, "Seçilen konum Türkiye'deki bir ilçeye ait görünmüyor.")
    tag_map = ensure_tags(db)
    unknown = set(body.tag_slugs) - set(tag_map)
    if unknown:
        raise HTTPException(422, f"Bilinmeyen etiket: {', '.join(sorted(unknown))}")
    name = body.name.strip()
    place = Place(
        name=name, name_norm=normalize(name), category=body.category, lat=body.lat, lng=body.lng,
        description=body.description, address=body.address, district_id=district.id,
        status="approved" if user.role == "admin" else "pending", source="user", created_by=user.id,
    )
    for slug in set(body.tag_slugs):
        place.tags.append(PlaceTag(tag_id=tag_map[slug].id, source="user"))
    db.add(place)
    db.commit()
    db.refresh(place)
    return place_summary(place, None)


@router.get("/me/suggestions", summary="Kullanıcının önerdiği mekanlar ve onay durumları", response_model=list[PlaceSummary], tags=["Profil"])
def my_suggestions(user: CurrentUser, db: DbSession) -> list[PlaceSummary]:
    places = list(db.scalars(select(Place).where(Place.created_by == user.id).order_by(Place.created_at.desc())))
    sums = rating_summaries(db, [p.id for p in places])
    return [place_summary(p, sums[p.id]) for p in places]


@router.delete("/me/suggestions/{place_id}", summary="Kendi önerisini geri çeker (onaylanmadıysa)", status_code=204, tags=["Profil"])
def withdraw_suggestion(place_id: int, user: CurrentUser, db: DbSession) -> None:
    """Onaylanmış mekan herkese ait olduğundan (yorum, favori) geri çekilemez."""
    place = db.get(Place, place_id)
    if place is None or place.created_by != user.id:
        raise HTTPException(404, "Öneri bulunamadı.")
    if place.status == "approved":
        raise HTTPException(409, "Onaylanmış mekan geri çekilemez.")
    paths = [ph.file_path for ph in place.photos]
    db.delete(place)
    db.commit()
    for path in paths:
        (media_path() / path).unlink(missing_ok=True)


# ------------------------------------------------------------------ Fotoğraflar

def _validated_image(raw: bytes) -> tuple[bytes, str]:
    """Tür ve boyut kontrolü; EXIF (konum dahil) silinerek yeniden kaydedilir."""
    try:
        with Image.open(io.BytesIO(raw)) as probe:
            fmt = probe.format
            probe.verify()
    except (UnidentifiedImageError, OSError, SyntaxError):
        raise HTTPException(415, "Dosya bir resim değil ya da bozuk.")
    if fmt not in settings.allowed_photo_formats:
        raise HTTPException(415, "Yalnızca JPEG, PNG veya WEBP yükleyebilirsiniz.")
    with Image.open(io.BytesIO(raw)) as img:
        img = ImageOps.exif_transpose(img)
        img.thumbnail((2048, 2048))
        out = io.BytesIO()
        if fmt == "PNG":
            img.save(out, "PNG", optimize=True)
            ext = "png"
        elif fmt == "WEBP":
            img.save(out, "WEBP", quality=85)
            ext = "webp"
        else:
            img.convert("RGB").save(out, "JPEG", quality=85)
            ext = "jpg"
    return out.getvalue(), ext


@router.post("/places/{place_id}/photos", summary="Fotoğraf yükler (JPEG/PNG/WEBP, ≤5 MB, EXIF silinir)", response_model=PhotoOut, status_code=201)
async def upload_photo(place_id: int, file: UploadFile, user: CurrentUser, db: DbSession) -> PhotoOut:
    place = _get_visible_place(db, place_id, user)
    raw = await file.read(settings.max_photo_bytes + 1)
    if len(raw) > settings.max_photo_bytes:
        raise HTTPException(413, f"Fotoğraf en fazla {settings.max_photo_bytes // (1024 * 1024)} MB olabilir.")
    if not raw:
        raise HTTPException(400, "Dosya boş.")
    data, ext = _validated_image(raw)
    rel = Path("places") / str(place.id) / f"{uuid.uuid4().hex}.{ext}"
    target = media_path() / rel
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(data)
    photo = PlacePhoto(place_id=place.id, file_path=rel.as_posix(), uploaded_by=user.id)
    db.add(photo)
    db.commit()
    return PhotoOut(id=photo.id, url=media_url(photo.file_path), uploaded_by=user.id, is_mine=True)


@router.delete("/photos/{photo_id}", summary="Fotoğraf siler (sahibi veya yönetici)", status_code=204)
def delete_photo(photo_id: int, user: CurrentUser, db: DbSession) -> None:
    photo = db.get(PlacePhoto, photo_id)
    if photo is None:
        raise HTTPException(404, "Fotoğraf bulunamadı.")
    if photo.uploaded_by != user.id and user.role != "admin":
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Yalnızca kendi fotoğrafınızı silebilirsiniz.")
    (media_path() / photo.file_path).unlink(missing_ok=True)
    db.delete(photo)
    db.commit()


# ------------------------------------------------------------------ Favoriler

@router.post("/places/{place_id}/favorite", summary="Favorilere ekler", status_code=204)
def add_favorite(place_id: int, user: CurrentUser, db: DbSession) -> None:
    place = _get_visible_place(db, place_id, user)
    if db.get(Favorite, (user.id, place.id)) is None:
        db.add(Favorite(user_id=user.id, place_id=place.id))
        profile_service.reinforce(db, user, place, "favorite")
        db.commit()


@router.delete("/places/{place_id}/favorite", summary="Favorilerden çıkarır", status_code=204)
def remove_favorite(place_id: int, user: CurrentUser, db: DbSession) -> None:
    fav = db.get(Favorite, (user.id, place_id))
    if fav is not None:
        db.delete(fav)
        db.commit()
