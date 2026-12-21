"""Türkiye'nin il (admin_level=4) ve ilçe (admin_level=6) sınırlarını OSM'den indirir.

Çıktı: data/admin_areas.json (veritabanına yüklemek için load_admin_areas.py).
İlçeler, ilin alt alanı olarak sorgulanır; komşu ilden sızan ilçeler,
merkez noktası il kutusunun dışında kalıyorsa elenir ve rapor edilir.

Çalıştırma (backend klasöründe):  .venv/bin/python -m scripts.fetch_admin_areas
"""
import json
import sys
from pathlib import Path

from app.services.overpass import run_query

OUT = Path(__file__).resolve().parents[1] / "data" / "admin_areas.json"

PROVINCE_QUERY = """
[out:json][timeout:600];
area["ISO3166-1"="TR"][admin_level=2]->.tr;
rel(area.tr)["boundary"="administrative"]["admin_level"="4"];
out tags bb;
out tags center;
"""

DISTRICT_QUERY = """
[out:json][timeout:600];
area["ISO3166-1"="TR"][admin_level=2]->.tr;
rel(area.tr)["boundary"="administrative"]["admin_level"="4"]->.provinces;
foreach.provinces->.p(
  .p out ids;
  .p map_to_area->.pa;
  rel(area.pa)["boundary"="administrative"]["admin_level"="6"];
  out tags bb;
  out tags center;
);
"""


def _merge(elements: list[dict]) -> dict[int, dict]:
    """'out bb' ve 'out center' çıktılarını id bazında birleştirir."""
    merged: dict[int, dict] = {}
    for e in elements:
        item = merged.setdefault(e["id"], {"id": e["id"], "tags": e.get("tags", {})})
        if "bounds" in e:
            item["bounds"] = e["bounds"]
        if "center" in e:
            item["center"] = e["center"]
    return merged


def main() -> None:
    print("İller indiriliyor...")
    pdata = run_query(PROVINCE_QUERY, timeout_s=700)
    provinces = _merge(pdata["elements"])
    print(f"  {len(provinces)} il bulundu")

    print("İlçeler indiriliyor (birkaç dakika sürebilir)...")
    ddata = run_query(DISTRICT_QUERY, timeout_s=900)

    # foreach çıktısı: önce ilin kimliği (tags olmadan), sonra o ilin ilçeleri
    current_province = None
    by_province: dict[int, list[dict]] = {}
    buffer: list[dict] = []
    for e in ddata["elements"]:
        if e["type"] == "relation" and e["id"] in provinces and "tags" not in e:
            if current_province is not None:
                by_province[current_province] = list(_merge(buffer).values())
            current_province = e["id"]
            buffer = []
        else:
            buffer.append(e)
    if current_province is not None:
        by_province[current_province] = list(_merge(buffer).values())

    result = []
    leaked = []
    seen_district: dict[int, int] = {}
    for pid, p in provinces.items():
        b = p.get("bounds")
        districts = []
        for d in by_province.get(pid, []):
            c = d.get("center")
            if not c or not d.get("bounds") or not d["tags"].get("name"):
                continue
            inside = b["minlat"] <= c["lat"] <= b["maxlat"] and b["minlon"] <= c["lon"] <= b["maxlon"]
            # Komşu ilin ilçesi: il etiketi farklıysa ya da merkez il kutusunun dışındaysa ele
            if not inside:
                leaked.append((p["tags"].get("name"), d["tags"].get("name")))
                continue
            districts.append(d)
        result.append({"province": p, "districts": districts})
        for d in districts:
            seen_district.setdefault(d["id"], 0)
            seen_district[d["id"]] += 1

    # Birden fazla ile atanan ilçe: merkezi hangi ilin merkezine (kutu normalize) daha yakınsa orada kalsın
    duplicates = {did for did, n in seen_district.items() if n > 1}
    if duplicates:
        for did in duplicates:
            owners = [r for r in result if any(d["id"] == did for d in r["districts"])]
            def dist(r):
                d = next(x for x in r["districts"] if x["id"] == did)
                b = r["province"]["bounds"]
                cx = (b["minlat"] + b["maxlat"]) / 2
                cy = (b["minlon"] + b["maxlon"]) / 2
                return (d["center"]["lat"] - cx) ** 2 + (d["center"]["lon"] - cy) ** 2
            keep = min(owners, key=dist)
            for r in owners:
                if r is not keep:
                    r["districts"] = [x for x in r["districts"] if x["id"] != did]

    OUT.parent.mkdir(exist_ok=True)
    OUT.write_text(json.dumps(result, ensure_ascii=False))
    total = sum(len(r["districts"]) for r in result)
    print(f"Kaydedildi: {OUT}")
    print(f"İl sayısı: {len(result)} | İlçe sayısı: {total}")
    print(f"Kutu dışında kaldığı için elenen ilçe kaydı: {len(leaked)}")
    print(f"Birden fazla ile düşen ve tek ile atanan ilçe: {len(duplicates)}")
    if len(result) != 81:
        print("UYARI: 81 il bekleniyordu!", file=sys.stderr)


if __name__ == "__main__":
    main()
