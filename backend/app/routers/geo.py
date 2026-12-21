"""İl, ilçe, bölge arama, konumdan il/ilçe bulma ve isteğe bağlı ilçe yükleme."""
from fastapi import APIRouter, HTTPException, Query
from sqlalchemy import case, func, select

from app.core.database import SessionLocal
from app.core.deps import DbSession
from app.core.text import normalize
from app.models import District, Province
from app.schemas import DistrictOut, GeoSearchItem, LocateOut, ProvinceOut
from app.services import place_loader
from app.services.geo import default_region, in_turkey, locate_district

router = APIRouter(tags=["Coğrafya"])

# Testlerde değiştirilebilsin diye modül düzeyinde
session_factory = SessionLocal


def _province_out(p: Province, counts: dict[int, tuple[int, int]] | None = None) -> ProvinceOut:
    out = ProvinceOut.model_validate(p)
    if counts and p.id in counts:
        out.district_count, out.loaded_district_count = counts[p.id]
    return out


@router.get("/provinces", summary="81 il", response_model=list[ProvinceOut])
def provinces(db: DbSession) -> list[ProvinceOut]:
    counts = {
        pid: (total, loaded)
        for pid, total, loaded in db.execute(
            select(
                District.province_id, func.count(District.id),
                func.sum(case((District.load_status == "loaded", 1), else_=0)),
            ).group_by(District.province_id)
        )
    }
    rows = db.scalars(select(Province)).all()
    # Türkçe alfabeye uygun sıralama için normalize edilmiş ad yeterli
    return [_province_out(p, counts) for p in sorted(rows, key=lambda p: p.name_norm)]


@router.get("/provinces/{province_id}/districts", summary="İlin ilçeleri ve yüklenme durumları", response_model=list[DistrictOut])
def districts(province_id: int, db: DbSession) -> list[DistrictOut]:
    if db.get(Province, province_id) is None:
        raise HTTPException(404, "İl bulunamadı.")
    rows = db.scalars(select(District).where(District.province_id == province_id)).all()
    return [DistrictOut.model_validate(d) for d in sorted(rows, key=lambda d: d.name_norm)]


@router.get("/districts/{district_id}", summary="İlçe bilgisi ve mekan yükleme durumu", response_model=DistrictOut)
def district(district_id: int, db: DbSession) -> DistrictOut:
    d = db.get(District, district_id)
    if d is None:
        raise HTTPException(404, "İlçe bulunamadı.")
    return DistrictOut.model_validate(d)


@router.post("/districts/{district_id}/load", response_model=DistrictOut, summary="İlçenin mekanlarını OSM'den arka planda yüklemeye başlar")
def load(district_id: int, db: DbSession) -> DistrictOut:
    """İlçe ilk kez seçildiğinde mekanlarını arka planda Overpass'tan çeker.

    Zaten yüklüyse veya yükleniyorsa yeni istek atılmaz. İstemci durumu
    GET /districts/{id} ile takip eder ('loading' -> 'loaded' / 'failed').
    """
    d = db.get(District, district_id)
    if d is None:
        raise HTTPException(404, "İlçe bulunamadı.")
    out = DistrictOut.model_validate(d)
    if d.load_status in ("not_loaded", "failed"):
        # Kilit ve durum kontrolü yükleyicinin içinde: ikinci istek yeni bir yükleme başlatmaz
        place_loader.start_background_load(session_factory, district_id)
        out.load_status = "loading"
    return out


@router.get("/geo/search", response_model=list[GeoSearchItem], summary="İl/ilçe arama (Türkçe karakter duyarsız)")
def search(db: DbSession, q: str = Query(min_length=1, max_length=60)) -> list[GeoSearchItem]:
    """'istanbul', 'İstanbul', 'cankaya' ve 'Çankaya' aynı sonucu bulur."""
    nq = normalize(q)
    if not nq:
        return []
    items: list[GeoSearchItem] = []
    for p in db.scalars(select(Province).where(Province.name_norm.like(f"%{nq}%"))):
        items.append(GeoSearchItem(kind="province", province_id=p.id, province_name=p.name))
    for d in db.scalars(select(District).where(District.name_norm.like(f"%{nq}%")).limit(40)):
        items.append(GeoSearchItem(
            kind="district", province_id=d.province_id, province_name=d.province.name,
            district_id=d.id, district_name=d.name,
        ))

    # Tam eşleşme ve baştan eşleşme önce
    def rank(i: GeoSearchItem) -> tuple:
        name = normalize(i.district_name or i.province_name)
        return (name != nq, not name.startswith(nq), i.kind != "province", name)

    return sorted(items, key=rank)[:30]


@router.get("/geo/locate", response_model=LocateOut, summary="Koordinattan il/ilçe bulur (Türkiye dışı → Ankara)")
def locate(lat: float, lng: float, db: DbSession) -> LocateOut:
    """Konumdan il/ilçe bulur. Türkiye dışındaysa varsayılan bölgeyi (Ankara) döndürür."""
    d = locate_district(db, lat, lng) if in_turkey(lat, lng) else None
    if d is None:
        p, dd = default_region(db)
        return LocateOut(
            in_turkey=False, province=_province_out(p) if p else None,
            district=DistrictOut.model_validate(dd) if dd else None,
            message="Konumunuz Türkiye dışında görünüyor; Ankara gösteriliyor.",
        )
    return LocateOut(in_turkey=True, province=_province_out(d.province), district=DistrictOut.model_validate(d))


@router.get("/geo/default", summary="Varsayılan bölge (Ankara / Çankaya)", response_model=LocateOut)
def default(db: DbSession) -> LocateOut:
    p, d = default_region(db)
    if p is None:
        raise HTTPException(503, "İl/ilçe verisi henüz yüklenmemiş.")
    return LocateOut(in_turkey=True, province=_province_out(p), district=DistrictOut.model_validate(d) if d else None)
