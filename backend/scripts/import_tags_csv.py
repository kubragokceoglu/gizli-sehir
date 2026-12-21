"""OSM'den çıkarılamayan etiketleri elle girmek için CSV içe/dışa aktarma.

1) Şablon oluştur (bir ilçenin mekanları, mevcut etiketleriyle):
   .venv/bin/python -m scripts.import_tags_csv --export data/etiketler.csv --district Çankaya
2) CSV'yi Excel/LibreOffice ile doldurun. "tags" sütununa noktalı virgülle etiket kodları yazın:
   sessiz;manzarali;calismaya-uygun
3) İçe aktar:
   .venv/bin/python -m scripts.import_tags_csv --import data/etiketler.csv

Geçerli etiket kodları: sessiz, manzarali, tarihi, sanat, calismaya-uygun, ekonomik,
evcil-hayvan-dostu, acik-hava, engelsiz, kitap
"""
import argparse
import csv
from pathlib import Path

from sqlalchemy import delete, select

from app.core.database import SessionLocal, init_db
from app.core.text import normalize
from app.models import District, Place, PlaceTag, Tag
from app.services.tags import ensure_tags


def export_template(path: Path, district_name: str) -> None:
    with SessionLocal() as db:
        districts = list(db.scalars(select(District).where(District.name_norm == normalize(district_name))))
        if not districts:
            raise SystemExit(f"İlçe bulunamadı: {district_name}")
        ids = [d.id for d in districts]
        places = list(db.scalars(select(Place).where(Place.district_id.in_(ids)).order_by(Place.name_norm)))
        tags = {}
        for pid, slug in db.execute(select(PlaceTag.place_id, Tag.slug).join(Tag, Tag.id == PlaceTag.tag_id)):
            tags.setdefault(pid, []).append(slug)
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("w", newline="", encoding="utf-8-sig") as f:
            w = csv.writer(f)
            w.writerow(["place_id", "name", "category", "tags"])
            for p in places:
                w.writerow([p.id, p.name, p.category, ";".join(sorted(tags.get(p.id, [])))])
    print(f"{len(places)} mekan yazıldı: {path}")


def import_csv(path: Path) -> None:
    with SessionLocal() as db:
        tag_map = ensure_tags(db)
        updated, errors = 0, []
        with path.open(encoding="utf-8-sig") as f:
            for line_no, row in enumerate(csv.DictReader(f), start=2):
                try:
                    place = db.get(Place, int(row["place_id"]))
                except (KeyError, ValueError):
                    errors.append(f"satır {line_no}: place_id geçersiz")
                    continue
                if place is None:
                    errors.append(f"satır {line_no}: mekan bulunamadı")
                    continue
                slugs = {s.strip() for s in (row.get("tags") or "").split(";") if s.strip()}
                unknown = slugs - set(tag_map)
                if unknown:
                    errors.append(f"satır {line_no}: bilinmeyen etiket {', '.join(sorted(unknown))}")
                    continue
                # Yalnızca elle girilen (csv) etiketler değiştirilir; OSM'den gelenler korunur
                db.execute(delete(PlaceTag).where(PlaceTag.place_id == place.id, PlaceTag.source == "csv"))
                existing = set(db.scalars(select(PlaceTag.tag_id).where(PlaceTag.place_id == place.id)))
                for s in slugs:
                    if tag_map[s].id not in existing:
                        db.add(PlaceTag(place_id=place.id, tag_id=tag_map[s].id, source="csv"))
                updated += 1
        db.commit()
    print(f"{updated} mekanın etiketleri güncellendi.")
    for e in errors:
        print("HATA:", e)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--export", type=Path)
    parser.add_argument("--district", default="Çankaya")
    parser.add_argument("--import", dest="import_path", type=Path)
    args = parser.parse_args()
    init_db()
    if args.export:
        export_template(args.export, args.district)
    elif args.import_path:
        import_csv(args.import_path)
    else:
        parser.print_help()


if __name__ == "__main__":
    main()
