"""Mekanlara Vikipedi açıklaması ve Wikimedia Commons fotoğrafı ekler (internet gerekir).

Bulunamayan mekanlar boş kalır. Tekrar çalıştırılabilir: yalnızca eksikler denenir.

Çalıştırma:
  .venv/bin/python -m scripts.load_wiki                      # Ankara
  .venv/bin/python -m scripts.load_wiki --province İzmir
  .venv/bin/python -m scripts.load_wiki --refresh            # daha önce bulunanları da güncelle
"""
import argparse

import httpx
from sqlalchemy import select

from app.core.database import SessionLocal, init_db
from app.core.text import normalize
from app.models import District, Place, PlaceWiki, Province
from app.services.overpass import OverpassError
from app.services.wiki import enrich_places


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--province", default="Ankara")
    parser.add_argument("--refresh", action="store_true", help="Daha önce bulunan bilgileri de yenile")
    args = parser.parse_args()

    init_db()
    with SessionLocal() as db:
        province = db.scalar(select(Province).where(Province.name_norm == normalize(args.province)))
        if province is None:
            raise SystemExit("İl bulunamadı.")
        query = (
            select(Place).join(District, District.id == Place.district_id)
            .where(District.province_id == province.id, Place.status == "approved")
        )
        if not args.refresh:
            query = query.where(Place.id.not_in(select(PlaceWiki.place_id)))
        places = list(db.scalars(query))
        db.commit()  # okuma işlemini kapat
        print(f"{province.name}: {len(places)} mekan aranıyor (birkaç dakika sürebilir)…", flush=True)
        try:
            counts = enrich_places(db, places, progress=lambda m: print(m, flush=True))
        except OverpassError as exc:
            raise SystemExit(f"{exc}\nHarita sunucusu yoğun; birkaç dakika sonra aynı komutu tekrar çalıştırın.")
        except httpx.HTTPError as exc:
            raise SystemExit(f"Vikipedi'ye ulaşılamadı: {exc}\nAynı komutu tekrar çalıştırabilirsiniz.")
    print(f"Bitti: {counts['summary']} açıklama, {counts['image']} fotoğraf eklendi.")


if __name__ == "__main__":
    main()
