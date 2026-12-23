"""Vikipedi / Commons eşleştirmesi (internet yok; yanıtlar taklit edilir)."""
import io

from PIL import Image

from app.core.config import media_path
from app.models import PlaceWiki
from app.services.wiki import COMMONS_API, WIKIDATA_API, clean_html, enrich_places, shorten


def _jpeg() -> bytes:
    out = io.BytesIO()
    Image.new("RGB", (40, 30), "red").save(out, "JPEG")
    return out.getvalue()


def _coord(lat, lng):
    return [{"mainsnak": {"datavalue": {"value": {"latitude": lat, "longitude": lng}}}}]


def _fake_fetch(url, params):
    if url == WIKIDATA_API:
        entities = {
            "Q1": {"claims": {"P625": _coord(39.925, 32.86), "P18": [{"mainsnak": {"datavalue": {"value": "Müze.jpg"}}}]},
                   "sitelinks": {"trwiki": {"title": "Kent Müzesi (Ankara)"}}},
            "Q2": {"claims": {"P625": _coord(39.94, 32.865)}, "sitelinks": {"trwiki": {"title": "Eski Kale"}}},
            "Q3": {"claims": {"P625": _coord(41.0, 29.0)}, "sitelinks": {"trwiki": {"title": "Başka Yer"}}},
        }
        return {"entities": {q: entities[q] for q in params["ids"].split("|")}}
    if url == COMMONS_API:
        return {"query": {"pages": [{"title": "File:Müze.jpg", "imageinfo": [{
            "thumburl": "https://upload.example/m.jpg", "descriptionurl": "https://commons.example/m",
            "extmetadata": {"LicenseShortName": {"value": "CC BY-SA 4.0"}, "Artist": {"value": "<a href='x'>Ali &amp; Veli</a>"}},
        }]}]}}
    if params.get("list") == "geosearch":
        return {"query": {"geosearch": [{"title": "Yakındaki Park"}, {"title": "Eski Kale"}]}}
    if params.get("prop") == "pageprops":
        return {"query": {"pages": [{"title": t, "pageprops": {"wikibase_item": "Q2"}} for t in params["titles"].split("|")]}}
    return {"query": {"pages": [{"title": t, "extract": f"{t} hakkında."} for t in params["titles"].split("|")]}}


def test_enrich_and_detail(client, db, seeded):
    places = seeded["places"]
    for i, p in enumerate(places.values(), start=100):
        p.osm_type, p.osm_id = "node", i
    db.commit()

    def fake_osm(query):
        assert "node(id:100,101,102,103)" in query
        return {"elements": [
            {"type": "node", "id": places["muze"].osm_id, "tags": {"wikidata": "Q1"}},
            {"type": "node", "id": places["galeri"].osm_id, "tags": {"wikidata": "Q3"}},  # koordinatı İstanbul'da
        ]}

    counts = enrich_places(db, list(places.values()), fetch_osm=fake_osm, fetch=_fake_fetch, fetch_bytes=lambda u: _jpeg())
    assert counts == {"summary": 2, "image": 1}
    # Yanlış konumlu eşleşme ve adı uymayan kafe yazılmaz
    assert db.get(PlaceWiki, places["galeri"].id) is None
    assert db.get(PlaceWiki, places["kafe"].id) is None

    wiki = client.get(f"/places/{places['muze'].id}").json()["wiki"]
    assert wiki["summary"] == "Kent Müzesi (Ankara) hakkında."
    assert wiki["summary_url"].startswith("https://tr.wikipedia.org/wiki/Kent_M%C3%BCzesi")
    assert wiki["image_author"] == "Ali & Veli"
    assert wiki["image_license"] == "CC BY-SA 4.0"
    assert (media_path() / wiki["image_url"].removeprefix("/media/")).is_file()
    assert client.get(f"/places/{places['kale'].id}").json()["wiki"]["image_url"] is None
    assert client.get(f"/places/{places['kafe'].id}").json()["wiki"] is None

    items = client.get("/places", params={"district_id": seeded["cankaya"].id}).json()["items"]
    photos = {i["id"]: i["photo_url"] for i in items}
    assert photos[places["muze"].id] == wiki["image_url"]
    assert photos[places["kafe"].id] is None

    # Tekrar çalıştırınca kayıt çoğalmaz
    enrich_places(db, [places["muze"]], fetch_osm=lambda q: {"elements": [
        {"type": "node", "id": places["muze"].osm_id, "tags": {"wikidata": "Q1"}}]},
        fetch=_fake_fetch, fetch_bytes=lambda u: b"bozuk")
    db.expire_all()
    assert db.get(PlaceWiki, places["muze"].id).image_license is None


def test_text_helpers():
    assert clean_html("<b>A</b>  &amp; B") == "A & B"
    assert clean_html("") is None
    assert shorten("Kısa metin.") == "Kısa metin."
    long = "Birinci cümle burada biter. " * 40
    assert len(shorten(long)) <= 600 and shorten(long).endswith(".")
