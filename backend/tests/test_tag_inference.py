"""Tahmine dayalı etiketleme: ad kuralları, seyir noktası yakınlığı, yükleyici ve API entegrasyonu."""
from app.services import place_loader
from app.services.tag_inference import near_viewpoint, tags_from_name


def test_name_rules_find_reading_view_and_garden_places():
    assert tags_from_name("Hypatia Kütüphane Kafe") == {"kitap", "calismaya-uygun"}
    assert tags_from_name("Ardıç Kitabevi Cafe") == {"kitap"}
    assert tags_from_name("Teras Cafe") == {"manzarali", "acik-hava"}
    assert tags_from_name("Hatrı View Cafe") == {"manzarali"}
    assert tags_from_name("Moda Aile Çay Bahçesi") == {"acik-hava"}
    assert tags_from_name("Turuncu ART Cafe") == {"sanat"}


def test_name_rules_avoid_known_false_positives():
    assert tags_from_name("Kocatepe Coffee Bahçelievler") == set()  # semt adı, bahçe değil
    assert tags_from_name("Martı Kafe") == set()  # "art" önek değil
    assert tags_from_name("Hürriyet Kulesi") == set()  # kale burcu: manzara kanıtı değil
    assert tags_from_name("Bi Kahve Atölyesi") == set()
    assert tags_from_name("Karapürçek Bebek Kütüphanesi") == {"kitap"}  # çalışma alanı değil
    assert tags_from_name("") == set()


def test_viewpoint_radius():
    vp = [(39.9400, 32.8650)]
    assert near_viewpoint(39.9409, 32.8650, vp)  # ~100 m
    assert not near_viewpoint(39.9420, 32.8650, vp)  # ~220 m
    assert not near_viewpoint(39.94, 32.86, [])


def test_loader_adds_inferred_tags_marked_as_inferred(client, seeded, session_factory):
    did = seeded["kecioren"].id
    elements = [
        {"type": "node", "id": 801, "lat": 40.0000, "lon": 32.8600, "tags": {"tourism": "viewpoint"}},
        {"type": "node", "id": 802, "lat": 40.0005, "lon": 32.8600, "tags": {"amenity": "cafe", "name": "Tepe Kafe"}},
        {"type": "node", "id": 803, "lat": 40.0300, "lon": 32.8600, "tags": {"amenity": "cafe", "name": "Liman Kitap Kafe"}},
        {"type": "node", "id": 804, "lat": 40.0300, "lon": 32.8700,
         "tags": {"amenity": "cafe", "name": "Seyir Kafe", "tourism": "viewpoint"}},
    ]
    assert place_loader.load_district(session_factory, did, fetch=lambda q: {"elements": elements}) == "loaded"
    items = {i["name"]: i for i in client.get("/places", params={"district_id": did}).json()["items"]}
    assert set(items) == {"Tepe Kafe", "Liman Kitap Kafe", "Seyir Kafe"}  # seyir noktası mekan olarak eklenmez
    assert items["Tepe Kafe"]["tags"] == ["manzarali"] and items["Tepe Kafe"]["inferred_tags"] == ["manzarali"]
    assert items["Liman Kitap Kafe"]["inferred_tags"] == ["kitap"]
    # OSM'de zaten seyir noktası olarak işaretli: doğrulanmış etiket, "tahmini" değil
    assert "manzarali" in items["Seyir Kafe"]["tags"] and items["Seyir Kafe"]["inferred_tags"] == []
    detail = client.get(f"/places/{items['Tepe Kafe']['id']}").json()
    assert detail["inferred_tags"] == ["manzarali"]


def test_route_marks_inferred_matches(client, seeded, session_factory):
    did = seeded["kecioren"].id
    elements = [{"type": "node", "id": 805, "lat": 40.0, "lon": 32.86, "tags": {"amenity": "cafe", "name": "Kitapçı Kafe"}}]
    place_loader.load_district(session_factory, did, fetch=lambda q: {"elements": elements})
    r = client.post("/routes/plan", json={
        "district_id": did, "start_lat": 40.0, "start_lng": 32.86, "stop_count": 3, "tag_slugs": ["kitap"],
    }).json()
    stop = r["stops"][0]
    assert stop["place"]["name"] == "Kitapçı Kafe"
    assert stop["matched_tags"] == ["kitap"] and stop["inferred_tags"] == ["kitap"]
