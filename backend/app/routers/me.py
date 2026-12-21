"""Profil, tercihler (anket), favoriler, gezilen yerler, pasaport ve KVKK işlemleri."""
from pathlib import Path

from fastapi import APIRouter, HTTPException
from sqlalchemy import func, select

from app.core.config import media_path
from app.core.deps import CurrentUser, DbSession
from app.models import CheckIn, District, Favorite, Place, PlacePhoto, Review
from app.schemas import (
    CheckInOut,
    HomeDistrictIn,
    PlaceSummary,
    PreferenceOut,
    PreferencesIn,
    ProfileOut,
    ReviewOut,
    SurveyIn,
    UserOut,
)
from app.services import profile_service
from app.services.region_service import rating_summaries, user_weights
from app.services.serializers import first_photos, place_summary, user_out
from app.services.tags import TAGS

router = APIRouter(prefix="/me", tags=["Profil"])
VALID_TAGS = {slug for slug, _ in TAGS}


def _preferences(db, user) -> list[PreferenceOut]:
    names = profile_service.tag_names(db)
    weights = user_weights(db, user)
    return [
        PreferenceOut(slug=s, name=names.get(s, s), weight=round(w, 3))
        for s, w in sorted(weights.items(), key=lambda x: -x[1])
    ]


@router.get("", summary="Oturumdaki kullanıcının profili ve ilgi ağırlıkları", response_model=ProfileOut)
def profile(user: CurrentUser, db: DbSession) -> ProfileOut:
    count = lambda model: db.scalar(select(func.count()).select_from(model).where(model.user_id == user.id))  # noqa: E731
    return ProfileOut(
        user=user_out(user), preferences=_preferences(db, user),
        favorite_count=count(Favorite), checkin_count=count(CheckIn), review_count=count(Review),
    )


def _check_district(db, district_id: int | None) -> None:
    if district_id is not None and db.get(District, district_id) is None:
        raise HTTPException(404, "İlçe bulunamadı.")


@router.post("/survey", summary="İlk açılış anketini kaydeder (ilgi profili oluşur)", response_model=UserOut)
def submit_survey(body: SurveyIn, user: CurrentUser, db: DbSession) -> UserOut:
    unknown = set(body.interests) - VALID_TAGS
    if unknown:
        raise HTTPException(422, f"Bilinmeyen ilgi alanı: {', '.join(sorted(unknown))}")
    _check_district(db, body.home_district_id)
    weights = profile_service.survey_to_weights(body.interests, body.place_types, body.atmosphere, body.budget)
    profile_service.set_preferences(db, user, weights)
    if body.home_district_id is not None:
        user.home_district_id = body.home_district_id
    user.survey_done = True
    db.commit()
    db.refresh(user)
    return user_out(user)


@router.put("/preferences", summary="İlgi alanlarını günceller", response_model=list[PreferenceOut])
def update_preferences(body: PreferencesIn, user: CurrentUser, db: DbSession) -> list[PreferenceOut]:
    unknown = set(body.weights) - VALID_TAGS
    if unknown:
        raise HTTPException(422, f"Bilinmeyen etiket: {', '.join(sorted(unknown))}")
    profile_service.set_preferences(db, user, body.weights)
    db.commit()
    return _preferences(db, user)


@router.put("/home-district", summary="Yaşanan il/ilçeyi kaydeder", response_model=UserOut)
def update_home(body: HomeDistrictIn, user: CurrentUser, db: DbSession) -> UserOut:
    _check_district(db, body.home_district_id)
    user.home_district_id = body.home_district_id
    db.commit()
    db.refresh(user)
    return user_out(user)


def _summaries_for(db, places: list[Place]) -> list[PlaceSummary]:
    ids = [p.id for p in places]
    sums = rating_summaries(db, ids)
    photos = first_photos(db, ids)
    return [place_summary(p, sums[p.id], photo_url=photos.get(p.id)) for p in places]


@router.get("/favorites", summary="Favori mekanlar", response_model=list[PlaceSummary])
def favorites(user: CurrentUser, db: DbSession) -> list[PlaceSummary]:
    places = list(db.scalars(
        select(Place).join(Favorite, Favorite.place_id == Place.id)
        .where(Favorite.user_id == user.id).order_by(Favorite.created_at.desc())
    ))
    return _summaries_for(db, places)


@router.get("/checkins", summary="Gezilen yerler (check-in geçmişi)", response_model=list[CheckInOut])
def checkins(user: CurrentUser, db: DbSession) -> list[CheckInOut]:
    rows = db.execute(
        select(CheckIn, Place).join(Place, Place.id == CheckIn.place_id)
        .where(CheckIn.user_id == user.id).order_by(CheckIn.created_at.desc())
    ).all()
    return [
        CheckInOut(id=c.id, place_id=p.id, place_name=p.name, category=p.category, created_at=c.created_at)
        for c, p in rows
    ]


@router.get("/reviews", summary="Kullanıcının yorumları", response_model=list[ReviewOut])
def my_reviews(user: CurrentUser, db: DbSession) -> list[ReviewOut]:
    from app.routers.reviews import review_out

    reviews = db.scalars(select(Review).where(Review.user_id == user.id).order_by(Review.created_at.desc()))
    return [review_out(db, r) for r in reviews]


@router.get("/passport", summary="Keşif pasaportu: rozetler ve ilçe damgaları")
def passport(user: CurrentUser, db: DbSession) -> dict:
    return profile_service.passport(db, user)


@router.get("/export", summary="Tüm kişisel verileri JSON olarak indirir (KVKK)")
def export_data(user: CurrentUser, db: DbSession) -> dict:
    """KVKK: kullanıcının hakkımızda tuttuğumuz tüm verisini görme hakkı."""
    return {
        "user": user_out(user).model_dump(mode="json"),
        "preferences": [p.model_dump() for p in _preferences(db, user)],
        "favorites": [p.model_dump() for p in favorites(user, db)],
        "checkins": [c.model_dump(mode="json") for c in checkins(user, db)],
        "reviews": [r.model_dump(mode="json") for r in my_reviews(user, db)],
        "note": "Anlık konumunuz hiçbir zaman kaydedilmez. Check-in kayıtlarında yalnızca mekan ve zaman tutulur.",
    }


@router.delete("", status_code=204, summary="Hesabı ve tüm kişisel verileri siler (KVKK)")
def delete_account(user: CurrentUser, db: DbSession) -> None:
    """KVKK: hesabı ve kişisel verileri siler. Önerdiği mekanlar anonim olarak kalır."""
    paths = list(db.scalars(select(PlacePhoto.file_path).where(PlacePhoto.uploaded_by == user.id)))
    db.delete(user)
    db.commit()
    root = media_path()
    for rel in paths:
        try:
            (root / Path(rel)).unlink(missing_ok=True)
        except OSError:
            pass
