"""Yönetici işlemleri. Yetki her uçta backend'de kontrol edilir (AdminUser bağımlılığı)."""
from fastapi import APIRouter, HTTPException, Query
from sqlalchemy import case, func, select

from app.core.deps import AdminUser, DbSession
from app.models import District, Place, Province, Review, User
from app.schemas import (
    AdminOverview,
    DistrictStat,
    PlaceSummary,
    ProvinceStat,
    ReviewOut,
    StatusIn,
)
from app.routers.reviews import review_out
from app.services.region_service import rating_summaries
from app.services.serializers import place_summary

router = APIRouter(prefix="/admin", tags=["Yönetici"])


@router.get("/overview", summary="Yönetici özeti", response_model=AdminOverview)
def overview(_: AdminUser, db: DbSession) -> AdminOverview:
    count = lambda stmt: db.scalar(stmt) or 0  # noqa: E731
    return AdminOverview(
        users=count(select(func.count(User.id)).where(User.is_demo.is_(False))),
        places=count(select(func.count(Place.id)).where(Place.status == "approved")),
        pending_places=count(select(func.count(Place.id)).where(Place.status == "pending")),
        reviews=count(select(func.count(Review.id))),
        demo_reviews=count(select(func.count(Review.id)).where(Review.is_demo.is_(True))),
        loaded_districts=count(select(func.count(District.id)).where(District.load_status == "loaded")),
    )


@router.get("/places", summary="Onay bekleyen / tüm önerilen mekanlar", response_model=list[PlaceSummary])
def places_by_status(
    _: AdminUser, db: DbSession, status: str = Query(default="pending", pattern="^(pending|approved|rejected)$")
) -> list[PlaceSummary]:
    places = list(db.scalars(select(Place).where(Place.status == status).order_by(Place.created_at.desc()).limit(200)))
    sums = rating_summaries(db, [p.id for p in places])
    return [place_summary(p, sums[p.id]) for p in places]


@router.put("/places/{place_id}/status", summary="Mekan önerisini onaylar veya reddeder", response_model=PlaceSummary)
def set_status(place_id: int, body: StatusIn, _: AdminUser, db: DbSession) -> PlaceSummary:
    place = db.get(Place, place_id)
    if place is None:
        raise HTTPException(404, "Mekan bulunamadı.")
    place.status = body.status
    db.commit()
    return place_summary(place, None)


@router.get("/reviews", summary="Son yorumlar (moderasyon)", response_model=list[ReviewOut])
def recent_reviews(_: AdminUser, db: DbSession, include_demo: bool = False) -> list[ReviewOut]:
    stmt = select(Review).order_by(Review.created_at.desc()).limit(100)
    if not include_demo:
        stmt = stmt.where(Review.is_demo.is_(False))
    return [review_out(db, r) for r in db.scalars(stmt)]


@router.delete("/reviews/{review_id}", summary="Yorumu kaldırır (moderasyon)", status_code=204)
def delete_review(review_id: int, _: AdminUser, db: DbSession) -> None:
    review = db.get(Review, review_id)
    if review is None:
        raise HTTPException(404, "Yorum bulunamadı.")
    db.delete(review)
    db.commit()


@router.get("/stats", response_model=list[ProvinceStat], summary="İl bazında mekan ve yükleme istatistikleri")
def stats(_: AdminUser, db: DbSession, province_id: int | None = None) -> list[ProvinceStat]:
    """İl/ilçe bazlı istatistik. İl verilmezse yalnızca mekanı olan iller listelenir."""
    place_rows = db.execute(
        select(
            Place.district_id,
            func.sum(case((Place.status == "approved", 1), else_=0)),
            func.sum(case((Place.status == "pending", 1), else_=0)),
        ).group_by(Place.district_id)
    ).all()
    review_rows = db.execute(
        select(Place.district_id, func.count(Review.id)).join(Place, Place.id == Review.place_id).group_by(Place.district_id)
    ).all()
    user_rows = db.execute(
        select(User.home_district_id, func.count(User.id))
        .where(User.home_district_id.is_not(None), User.is_demo.is_(False))
        .group_by(User.home_district_id)
    ).all()
    places_by = {d: (a or 0, p or 0) for d, a, p in place_rows}
    reviews_by = dict(review_rows)
    users_by = dict(user_rows)

    stmt = select(Province)
    if province_id is not None:
        stmt = stmt.where(Province.id == province_id)
    result = []
    for prov in db.scalars(stmt):
        dstats = []
        for d in sorted(prov.districts, key=lambda x: x.name_norm):
            a, p = places_by.get(d.id, (0, 0))
            ds = DistrictStat(
                district_id=d.id, district_name=d.name, load_status=d.load_status, places=a, pending=p,
                reviews=reviews_by.get(d.id, 0), users=users_by.get(d.id, 0),
            )
            if province_id is not None or ds.places or ds.pending or ds.users:
                dstats.append(ds)
        if not dstats:
            continue
        result.append(ProvinceStat(
            province_id=prov.id, province_name=prov.name,
            places=sum(x.places for x in dstats), pending=sum(x.pending for x in dstats),
            reviews=sum(x.reviews for x in dstats), users=sum(x.users for x in dstats),
            districts=dstats,
        ))
    return sorted(result, key=lambda r: -r.places)
