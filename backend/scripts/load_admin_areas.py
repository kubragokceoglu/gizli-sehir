"""data/admin_areas.json dosyasındaki il ve ilçeleri veritabanına yükler.

Filtreler (incelemede bulunan gerçek sorunlar):
- ISO3166-2 kodu "TR-" ile başlamayan admin_level=4 kayıtları elenir
  (ör. Yunanistan'ın Ege idari bölgesi, adaları sorgu alanına girdiği için geliyordu).
- type=boundary olmayan admin_level=6 kayıtları elenir (ör. Muğla'daki "Kara Ada" adası).

Sonuç resmi sayılarla (81 il, 973 ilçe) karşılaştırılıp raporlanır.

Çalıştırma: .venv/bin/python -m scripts.load_admin_areas
"""
import json
from pathlib import Path

from sqlalchemy import select

from app.core.database import SessionLocal, init_db
from app.core.text import normalize
from app.models import District, Province
from app.services.tags import ensure_tags

DATA = Path(__file__).resolve().parents[1] / "data" / "admin_areas.json"
OFFICIAL_PROVINCES = 81
OFFICIAL_DISTRICTS = 973


def clean_name(name: str) -> str:
    return name.strip()


def main() -> None:
    init_db()
    raw = json.loads(DATA.read_text())
    skipped_provinces, skipped_districts = [], []
    with SessionLocal() as db:
        ensure_tags(db)
        existing_p = {p.osm_id: p for p in db.scalars(select(Province))}
        existing_d = {d.osm_id: d for d in db.scalars(select(District))}
        p_count = d_count = 0
        for item in raw:
            p = item["province"]
            tags = p["tags"]
            if not tags.get("ISO3166-2", "").startswith("TR-"):
                skipped_provinces.append(tags.get("name"))
                continue
            b, c = p["bounds"], p["center"]
            prov = existing_p.get(p["id"]) or Province(osm_id=p["id"])
            prov.name = clean_name(tags.get("name:tr") or tags["name"])
            prov.name_norm = normalize(prov.name)
            prov.lat, prov.lng = c["lat"], c["lon"]
            prov.min_lat, prov.min_lng, prov.max_lat, prov.max_lng = b["minlat"], b["minlon"], b["maxlat"], b["maxlon"]
            db.add(prov)
            db.flush()
            p_count += 1
            for d in item["districts"]:
                dt = d["tags"]
                if dt.get("type") != "boundary":
                    skipped_districts.append(f"{prov.name} / {dt.get('name')} (type={dt.get('type')})")
                    continue
                db_d = existing_d.get(d["id"]) or District(osm_id=d["id"], load_status="not_loaded")
                db_d.province_id = prov.id
                db_d.name = clean_name(dt.get("name:tr") or dt["name"])
                db_d.name_norm = normalize(db_d.name)
                db_d.lat, db_d.lng = d["center"]["lat"], d["center"]["lon"]
                bb = d["bounds"]
                db_d.min_lat, db_d.min_lng, db_d.max_lat, db_d.max_lng = bb["minlat"], bb["minlon"], bb["maxlat"], bb["maxlon"]
                db.add(db_d)
                d_count += 1
        db.commit()

    print(f"İl: {p_count} (resmi: {OFFICIAL_PROVINCES})")
    print(f"İlçe: {d_count} (resmi: {OFFICIAL_DISTRICTS})")
    if skipped_provinces:
        print("Türkiye dışı olduğu için elenen il kayıtları:", ", ".join(map(str, skipped_provinces)))
    if skipped_districts:
        print("İlçe olmadığı için elenen kayıtlar:", "; ".join(skipped_districts))
    if p_count != OFFICIAL_PROVINCES or d_count != OFFICIAL_DISTRICTS:
        print("UYARI: Sayılar resmi sayılarla uyuşmuyor; eksikler yukarıda. Veri uydurulmadı.")
    else:
        print("Sayılar resmi sayılarla uyuşuyor.")


if __name__ == "__main__":
    main()
