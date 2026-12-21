"""Yorumlar ve check-in. Kullanıcı yalnızca kendi yorumunu değiştirebilir; admin silebilir."""
from datetime import UTC, datetime, timedelta

from fastapi import APIRouter, HTTPException, status
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError

from app.core import recommendation_settings as cfg
from app.core.config import settings
from app.core.deps import CurrentUser, DbSession
from app.models import CheckIn, Place, Review
from app.schemas import CheckInIn, CheckInOut, ReviewIn, ReviewOut
from app.services import profile_service
from app.services.geo import haversine_m

router = APIRouter(tags=["Yorumlar ve check-in"])

CHECKIN_COOLDOWN = timedelta(hours=6)


def review_out(db, r: Review) -> ReviewOut:
    visited = db.scalar(
        select(CheckIn.id).where(CheckIn.user_id == r.user_id, CheckIn.place_id == r.place_id).limit(1)
    ) is not None
    return ReviewOut(
        id=r.id, user_id=r.user_id, user_name=r.user.name, place_id=r.place_id,
        ambiance=r.ambiance, price=r.price, quietness=r.quietness, service=r.service,
        average=r.average, comment=r.comment, is_demo=r.is_demo, visited=visited,
        created_at=r.created_at, updated_at=r.updated_at,
    )


def _approved_place(db, place_id: int) -> Place:
    place = db.get(Place, place_id)
    if place is None or place.status != "approved":
        raise HTTPException(404, "Mekan bulunamadı.")
    return place


@router.post("/places/{place_id}/reviews", summary="Yorum ve 4 boyutlu puan ekler (mekan başına bir kez)", response_model=ReviewOut, status_code=201)
def create_review(place_id: int, body: ReviewIn, user: CurrentUser, db: DbSession) -> ReviewOut:
    place = _approved_place(db, place_id)
    review = Review(user_id=user.id, place_id=place.id, **body.model_dump())
    review.comment = (review.comment or "").strip() or None
    db.add(review)
    try:
        db.flush()
    except IntegrityError:
        db.rollback()
        raise HTTPException(status.HTTP_409_CONFLICT, "Bu mekana zaten yorum yaptınız; mevcut yorumunuzu düzenleyebilirsiniz.")
    if review.average >= cfg.HIGH_RATING_THRESHOLD:
        profile_service.reinforce(db, user, place, "high_rating")
    db.commit()
    db.refresh(review)
    return review_out(db, review)


def _own_review(db, review_id: int, user) -> Review:
    review = db.get(Review, review_id)
    if review is None:
        raise HTTPException(404, "Yorum bulunamadı.")
    if review.user_id != user.id:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Yalnızca kendi yorumunuzu değiştirebilirsiniz.")
    return review


@router.put("/reviews/{review_id}", summary="Kendi yorumunu düzenler", response_model=ReviewOut)
def update_review(review_id: int, body: ReviewIn, user: CurrentUser, db: DbSession) -> ReviewOut:
    review = _own_review(db, review_id, user)
    for k, v in body.model_dump().items():
        setattr(review, k, v)
    review.comment = (review.comment or "").strip() or None
    review.updated_at = datetime.now(UTC)
    db.commit()
    return review_out(db, review)


@router.delete("/reviews/{review_id}", summary="Kendi yorumunu siler", status_code=204)
def delete_review(review_id: int, user: CurrentUser, db: DbSession) -> None:
    review = db.get(Review, review_id)
    if review is None:
        raise HTTPException(404, "Yorum bulunamadı.")
    if review.user_id != user.id and user.role != "admin":
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Yalnızca kendi yorumunuzu silebilirsiniz.")
    db.delete(review)
    db.commit()


@router.post("/places/{place_id}/checkins", response_model=CheckInOut, status_code=201, summary="Check-in (mekana ≤150 m; konum saklanmaz)")
def check_in(place_id: int, body: CheckInIn, user: CurrentUser, db: DbSession) -> CheckInOut:
    """En fazla 150 m uzaklıkta kabul edilir. Gönderilen konum yalnızca kontrol için kullanılır, kaydedilmez."""
    place = _approved_place(db, place_id)
    distance = haversine_m(body.lat, body.lng, place.lat, place.lng)
    if distance > settings.checkin_max_distance_m:
        raise HTTPException(
            400,
            f"Check-in için mekana en fazla {int(settings.checkin_max_distance_m)} m yakın olmalısınız "
            f"(şu an yaklaşık {int(distance)} m uzaktasınız).",
        )
    recent = db.scalar(
        select(CheckIn).where(
            CheckIn.user_id == user.id, CheckIn.place_id == place.id,
            CheckIn.created_at >= datetime.now(UTC) - CHECKIN_COOLDOWN,
        ).limit(1)
    )
    if recent is not None:
        raise HTTPException(status.HTTP_409_CONFLICT, "Bu mekana kısa süre önce zaten check-in yaptınız.")
    checkin = CheckIn(user_id=user.id, place_id=place.id)
    db.add(checkin)
    profile_service.reinforce(db, user, place, "checkin")
    db.commit()
    return CheckInOut(
        id=checkin.id, place_id=place.id, place_name=place.name, category=place.category,
        created_at=checkin.created_at, distance_m=round(distance),
    )
