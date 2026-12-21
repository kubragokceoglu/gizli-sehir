"""Bir ilin tüm ilçelerindeki mekanları OSM'den önceden yükler (varsayılan: Ankara).

Çalıştırma: .venv/bin/python -m scripts.load_places [--province Ankara] [--retry-failed]
"""
import argparse
import time

from sqlalchemy import func, select

from app.core.database import SessionLocal, init_db
from app.core.text import normalize
from app.models import District, Place, Province
from app.services.overpass import run_query
from app.services.place_loader import load_district


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--province", default="Ankara")
    parser.add_argument("--retry-failed", action="store_true", help="Yalnızca başarısız ilçeleri tekrar dene")
    args = parser.parse_args()

    init_db()
    with SessionLocal() as db:
        province = db.scalar(select(Province).where(Province.name_norm == normalize(args.province)))
        if province is None:
            raise SystemExit(f"İl bulunamadı: {args.province}. Önce scripts.load_admin_areas çalıştırın.")
        districts = list(db.scalars(select(District).where(District.province_id == province.id).order_by(District.name)))
        # Yarıda kalmış yüklemeleri sıfırla
        for d in districts:
            if d.load_status == "loading":
                d.load_status = "not_loaded"
        db.commit()

    fetch = lambda q: run_query(q, timeout_s=240, rounds=4)  # noqa: E731
    failed = []
    for d in districts:
        if d.load_status == "loaded":
            continue
        if args.retry_failed and d.load_status != "failed":
            continue
        if d.load_status == "failed":
            with SessionLocal() as db:
                db.get(District, d.id).load_status = "not_loaded"
                db.commit()
        status = load_district(SessionLocal, d.id, fetch=fetch)
        with SessionLocal() as db:
            n = db.scalar(select(func.count(Place.id)).where(Place.district_id == d.id))
        print(f"{d.name:20s} {status:8s} {n} mekan", flush=True)
        if status != "loaded":
            failed.append(d.name)
        time.sleep(1)  # Overpass'a nazik davran

    with SessionLocal() as db:
        total = db.scalar(
            select(func.count(Place.id)).join(District, District.id == Place.district_id)
            .where(District.province_id == province.id)
        )
        by_cat = db.execute(
            select(Place.category, func.count(Place.id)).join(District, District.id == Place.district_id)
            .where(District.province_id == province.id).group_by(Place.category)
        ).all()
    print(f"\n{args.province}: toplam {total} mekan; kategoriler: {dict(by_cat)}")
    if failed:
        print("Yüklenemeyen ilçeler (Overpass yanıt vermedi):", ", ".join(failed))
        print("Tekrar denemek için: .venv/bin/python -m scripts.load_places --retry-failed")


if __name__ == "__main__":
    main()
