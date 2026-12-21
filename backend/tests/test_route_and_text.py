"""Akıllı rota, Türkçe normalizasyon ve OSM ayrıştırma testleri."""
from app.core.text import normalize
from app.services.geo import haversine_m
from app.services.place_loader import parse_elements
from app.services.route_planner import RouteCandidate, pick_stops, plan_route, walk_minutes


def cand(pid, lat, lng, tags=(), cat="cafe"):
    return RouteCandidate(pid, f"M{pid}", cat, lat, lng, frozenset(tags))


def test_turkish_normalization():
    assert normalize("İstanbul") == normalize("istanbul") == normalize("ISTANBUL") == "istanbul"
    assert normalize("Çankaya") == normalize("cankaya") == "cankaya"
    assert normalize("  Şereflikoçhisar ") == "sereflikochisar"
    assert normalize(None) == ""


def test_haversine_known_distance():
    # Kızılay - Ulus yaklaşık 2,6 km
    d = haversine_m(39.9208, 32.8541, 39.9420, 32.8543)
    assert 2300 < d < 2500


def test_pick_stops_prefers_matches_but_stays_near():
    start = (39.92, 32.85)
    near_plain = cand(1, 39.9205, 32.85)                                # ~55 m, 0 uyum
    far_both = cand(2, 39.935, 32.85, tags={"kitap", "manzarali"})      # ~1,7 km, 2 uyum -> etkin -330 m
    mid_one = cand(3, 39.925, 32.85, tags={"kitap"})                    # ~560 m, 1 uyum -> etkin -440 m
    near_one = cand(4, 39.922, 32.85, tags={"kitap"})                   # ~220 m, 1 uyum -> etkin -780 m
    too_far_one = cand(5, 39.9425, 32.85, tags={"kitap"})               # ~2,5 km, 1 uyum -> etkin 1,5 km
    chosen = pick_stops([near_plain, far_both, mid_one, near_one, too_far_one], *start,
                        {"kitap", "manzarali"}, max_stops=4)
    assert [c.place_id for c in chosen] == [4, 3, 2, 1]  # 2,5 km'deki uyan, kapıdaki sıradan kafeyi geçemez


def test_pick_stops_limits_count_and_radius():
    start = (39.92, 32.85)
    cands = [cand(i, 39.92 + i * 0.002, 32.85) for i in range(20)]  # ~222 m arayla
    chosen = pick_stops(cands, *start, set(), max_stops=10, radius_m=3000)
    assert [c.place_id for c in chosen] == list(range(10))
    assert pick_stops([cand(1, 40.5, 33.5)], *start, set()) == []  # yarıçap dışında


def test_route_uses_nearest_neighbour_order():
    start = (39.92, 32.85)
    far = cand(1, 39.935, 32.85)
    near = cand(2, 39.921, 32.85)
    mid = cand(3, 39.928, 32.85)
    stops = plan_route([far, near, mid], *start)
    assert [s.candidate.place_id for s in stops] == [2, 3, 1]
    assert [s.order for s in stops] == [1, 2, 3]
    assert plan_route([], *start) == []
    assert walk_minutes(4500) == 60


def test_parse_elements_drops_unnamed_and_duplicates():
    elements = [
        {"type": "node", "id": 1, "lat": 39.9, "lon": 32.8, "tags": {"amenity": "cafe", "name": "Kafe A", "internet_access": "wlan"}},
        {"type": "node", "id": 1, "lat": 39.9, "lon": 32.8, "tags": {"amenity": "cafe", "name": "Kafe A"}},
        {"type": "way", "id": 5, "center": {"lat": 39.9001, "lon": 32.8001}, "tags": {"amenity": "cafe", "name": "Kafe A"}},
        {"type": "node", "id": 2, "lat": 39.9, "lon": 32.8, "tags": {"amenity": "cafe"}},
        {"type": "node", "id": 3, "lat": 39.95, "lon": 32.85, "tags": {"tourism": "museum", "name": "Müze", "museum": "history"}},
        {"type": "node", "id": 4, "lat": 39.95, "lon": 32.85, "tags": {"shop": "bakery", "name": "Fırın"}},
    ]
    items = parse_elements(elements)
    assert [i["name"] for i in items] == ["Kafe A", "Müze"]
    assert items[0]["tag_slugs"] == ["calismaya-uygun"]
    assert items[1]["category"] == "museum" and "tarihi" in items[1]["tag_slugs"]
