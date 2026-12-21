"""Var olan mekanlara tahmini etiketleri uygular (yeni yüklenen ilçelerde bu otomatik yapılır).

Çalıştırma:
  .venv/bin/python -m scripts.infer_tags                 # yalnızca ad kuralları (internet gerekmez)
  .venv/bin/python -m scripts.infer_tags --viewpoints    # + OSM seyir noktaları (her yüklü il için 1 Overpass sorgusu)
  .venv/bin/python -m scripts.infer_tags --reset         # önce tüm tahmini etiketleri siler
"""
import argparse
import time

from sqlalchemy import delete, func, select

from app.core.database import SessionLocal, init_db
from app.models import District, Place, PlaceTag, Province, Tag
from app.services.overpass import OverpassError, run_query
from app.services.tag_inference import INFERRED, infer_for_places, viewpoints_from_elements


def viewpoint_query(province_osm_id: int) -> str:
    return f"""
[out:json][timeout:120];
area(id:{3_600_000_000 + province_osm_id})->.a;
node(area.a)["tourism"="viewpoint"];
out;
"""


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--viewpoints", action="store_true", help="OSM seyir noktalarını da kullan (internet gerekir)")
    parser.add_argument("--reset", action="store_true", help="Önce tüm tahmini etiketleri sil")
    args = parser.parse_args()

    init_db()
    with SessionLocal() as db:
        if args.reset:
            n = db.execute(delete(PlaceTag).where(PlaceTag.source == INFERRED)).rowcount
            print(f"{n} tahmini etiket silindi")
        provinces = list(db.scalars(
            select(Province).where(Province.id.in_(
                select(District.province_id).where(District.load_status == "loaded")
            )).order_by(Province.name)
        ))
        total = 0
        for province in provinces:
            places = list(db.scalars(
                select(Place).join(District, District.id == Place.district_id).where(District.province_id == province.id)
            ))
            viewpoints: list[tuple[float, float]] = []
            if args.viewpoints:
                try:
                    viewpoints = viewpoints_from_elements(
                        run_query(viewpoint_query(province.osm_id), timeout_s=150, rounds=2).get("elements", [])
                    )
                except OverpassError as exc:
                    print(f"{province.name}: seyir noktaları alınamadı ({exc}); yalnızca ad kuralları uygulandı")
                time.sleep(1)  # Overpass'a nazik davran
            added = infer_for_places(db, places, viewpoints)
            db.commit()
            total += added
            print(f"{province.name:15s} {len(places):5d} mekan, {len(viewpoints):4d} seyir noktası, {added} etiket eklendi")
        print(f"Toplam {total} tahmini etiket eklendi.")
        for slug, n in db.execute(
            select(Tag.slug, func.count()).join(PlaceTag, PlaceTag.tag_id == Tag.id)
            .where(PlaceTag.source == INFERRED).group_by(Tag.slug).order_by(Tag.slug)
        ):
            print(f"  {slug:20s} {n}")


if __name__ == "__main__":
    main()
