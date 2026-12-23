"""API uçtan uca testleri."""
import io
import threading
import time

import pytest
from PIL import Image

from app.core.config import media_path
from app.models import District, Place, RefreshToken, Review, User
from app.services import place_loader
from tests.conftest import KIZILAY, login, register


# ------------------------------------------------------------------ Üyelik

def test_register_login_and_protected_route(client, seeded):
    headers = register(client)
    assert client.get("/me", headers=headers).json()["user"]["email"] == "ayse@example.com"
    assert client.get("/me").status_code == 401
    assert client.get("/me", headers={"Authorization": "Bearer bozuk"}).status_code == 401
    login(client, "AYSE@example.com", "parola123")
    r = client.post("/auth/login", json={"email": "ayse@example.com", "password": "yanlis123"})
    assert r.status_code == 401 and r.json()["detail"] == "E-posta veya parola hatalı."


def test_refresh_token_rotation_and_logout(client, seeded, db):
    r = client.post("/auth/register", json={"name": "Can", "email": "can@example.com", "password": "parola123"}).json()
    first = r["refresh_token"]
    # Telefona verilen anahtarın kendisi değil, yalnızca özeti saklanır
    assert db.query(RefreshToken).filter_by(token_hash=first).count() == 0
    new = client.post("/auth/refresh", json={"refresh_token": first})
    assert new.status_code == 200
    second = new.json()["refresh_token"]
    assert second != first
    assert client.get("/me", headers={"Authorization": f"Bearer {new.json()['access_token']}"}).status_code == 200
    # Eski anahtar tek kullanımlık
    again = client.post("/auth/refresh", json={"refresh_token": first})
    assert again.status_code == 401 and again.json()["detail"].startswith("Oturum süresi doldu")
    assert client.post("/auth/logout", json={"refresh_token": second}).status_code == 204
    assert client.post("/auth/refresh", json={"refresh_token": second}).status_code == 401


def test_expired_refresh_token_rejected(client, seeded, db):
    from datetime import UTC, datetime, timedelta
    token = client.post("/auth/register", json={"name": "Can", "email": "can@example.com", "password": "parola123"}).json()["refresh_token"]
    db.query(RefreshToken).update({RefreshToken.expires_at: datetime.now(UTC) - timedelta(days=1)})
    db.commit()
    assert client.post("/auth/refresh", json={"refresh_token": token}).status_code == 401


def test_password_is_hashed_with_argon2(client, seeded, db):
    register(client)
    user = db.query(User).filter_by(email="ayse@example.com").one()
    assert user.password_hash.startswith("$argon2id$")
    assert "parola123" not in user.password_hash


def test_duplicate_and_validation_messages_are_turkish(client, seeded):
    register(client)
    r = client.post("/auth/register", json={"name": "Ayşe", "email": "ayse@example.com", "password": "parola123"})
    assert r.status_code == 409
    r = client.post("/auth/register", json={"name": "A", "email": "yanlis", "password": "123"})
    assert r.status_code == 422
    assert "e-posta" in r.json()["detail"] or "ad" in r.json()["detail"]


def test_survey_creates_profile(client, seeded):
    headers = register(client)
    body = {"interests": ["sessiz"], "place_types": ["museum"], "atmosphere": "quiet", "budget": "low",
            "home_district_id": seeded["cankaya"].id}
    r = client.post("/me/survey", json=body, headers=headers)
    assert r.status_code == 200 and r.json()["survey_done"] is True
    prefs = {p["slug"]: p["weight"] for p in client.get("/me", headers=headers).json()["preferences"]}
    assert prefs["sessiz"] == 1.0 and prefs["ekonomik"] == 1.0 and prefs["tarihi"] == 0.6
    assert client.post("/me/survey", json={"interests": ["uydurma"]}, headers=headers).status_code == 422


# ------------------------------------------------------------------ Coğrafya

def test_geo_search_handles_turkish_characters(client, seeded):
    for q in ("cankaya", "Çankaya", "ÇANKAYA"):
        items = client.get("/geo/search", params={"q": q}).json()
        assert items[0]["district_name"] == "Çankaya"
    for q in ("istanbul", "İstanbul"):
        items = client.get("/geo/search", params={"q": q}).json()
        assert items[0]["kind"] == "province" and items[0]["province_name"] == "İstanbul"


def test_locate_inside_and_outside_turkey(client, seeded):
    r = client.get("/geo/locate", params={"lat": KIZILAY[0], "lng": KIZILAY[1]}).json()
    assert r["in_turkey"] and r["district"]["name"] == "Çankaya"
    r = client.get("/geo/locate", params={"lat": 48.85, "lng": 2.35}).json()  # Paris
    assert not r["in_turkey"] and r["province"]["name"] == "Ankara" and r["district"]["name"] == "Çankaya"


def test_district_on_demand_loading_only_once(client, seeded, session_factory, monkeypatch):
    calls = []
    gate = threading.Event()

    def fake_fetch(query):
        calls.append(query)
        gate.wait(2)
        return {"elements": [
            {"type": "node", "id": 900, "lat": 40.99, "lon": 29.03, "tags": {"amenity": "cafe", "name": "Moda Kafe"}},
        ]}

    real = place_loader.load_district
    monkeypatch.setattr(place_loader, "load_district", lambda f, d, fetch=None: real(f, d, fetch=fake_fetch))
    did = seeded["kadikoy"].id
    assert client.post(f"/districts/{did}/load").json()["load_status"] == "loading"
    time.sleep(0.2)
    assert client.post(f"/districts/{did}/load").json()["load_status"] == "loading"
    gate.set()
    for _ in range(50):
        if client.get(f"/districts/{did}").json()["load_status"] == "loaded":
            break
        time.sleep(0.05)
    assert client.get(f"/districts/{did}").json()["load_status"] == "loaded"
    assert len(calls) == 1
    items = client.get("/places", params={"district_id": did}).json()["items"]
    assert [i["name"] for i in items] == ["Moda Kafe"]


def test_failed_load_marks_district_failed(seeded, session_factory):
    from app.services.overpass import OverpassError

    def boom(_):
        raise OverpassError("yanıt yok")

    status = place_loader.load_district(session_factory, seeded["kecioren"].id, fetch=boom)
    assert status == "failed"


def test_district_hub_moves_to_median_of_places(seeded, session_factory):
    """OSM kutu merkezi kırsalda kalabilir; yüklemeden sonra merkez mekanların medyanına taşınır."""
    from app.models import District

    def fetch(_):
        coords = [(39.93, 32.85), (39.931, 32.851), (39.932, 32.852), (39.933, 32.853), (39.934, 32.854),
                  (39.70, 32.40)]  # sonuncusu uçta: medyanı etkilememeli
        return {"elements": [
            {"type": "node", "id": 7000 + i, "lat": la, "lon": ln, "tags": {"amenity": "cafe", "name": f"K{i}"}}
            for i, (la, ln) in enumerate(coords)
        ]}

    did = seeded["kecioren"].id
    assert place_loader.load_district(session_factory, did, fetch=fetch) == "loaded"
    with session_factory() as db:
        from statistics import median

        from app.models import Place
        rows = db.query(Place.lat, Place.lng).filter(Place.district_id == did).all()
        d = db.get(District, did)
        assert len(rows) >= 6
        assert d.lat == pytest.approx(median(r.lat for r in rows))
        assert d.lng == pytest.approx(median(r.lng for r in rows))
        assert d.lat > 39.85  # uçtaki (39.70) mekan merkezi kendine çekmedi


# ------------------------------------------------------------------ Mekanlar

def test_list_places_with_filters(client, seeded):
    cid = seeded["cankaya"].id
    page = client.get("/places", params={"district_id": cid}).json()
    assert page["total"] == 4 and page["district_status"] == "loaded"
    assert all(i["badge"] == "Keşfedilmeyi bekliyor" for i in page["items"])
    only_museum = client.get("/places", params={"district_id": cid, "categories": ["museum"]}).json()
    assert [i["name"] for i in only_museum["items"]] == ["Kent Müzesi"]
    tagged = client.get("/places", params={"district_id": cid, "tags": ["tarihi"]}).json()
    assert {i["name"] for i in tagged["items"]} == {"Kent Müzesi", "Eski Kale"}
    near = client.get("/places", params={"district_id": cid, "lat": KIZILAY[0], "lng": KIZILAY[1],
                                         "max_distance_m": 300, "sort": "distance"}).json()
    assert [i["name"] for i in near["items"]] == ["Sessiz Köşe Kafe"]
    assert client.get("/places", params={"district_id": cid, "q": "kose"}).json()["total"] == 1
    # "Tüm ilçeler": yalnızca yüklenmiş ilçeler
    assert client.get("/places", params={"province_id": seeded["ankara"].id}).json()["total"] == 4
    assert client.get("/places").status_code == 400


def test_place_detail_shows_missing_info_as_none(client, seeded):
    pid = seeded["places"]["kafe"].id
    d = client.get(f"/places/{pid}").json()
    assert d["opening_hours"] is None and d["ratings"]["count"] == 0
    assert d["badge"] == "Keşfedilmeyi bekliyor" and d["hidden_score"] is None


def test_suggest_place_pending_similar_and_admin_approval(client, seeded):
    headers = register(client)
    sim = client.get("/places/similar", params={"name": "Sessiz Kose Kafe", "lat": 39.9211, "lng": 32.8546}).json()
    assert sim and sim[0]["name"] == "Sessiz Köşe Kafe"
    body = {"name": "Yeni Bahçe Kafe", "category": "cafe", "lat": 39.905, "lng": 32.86, "tag_slugs": ["acik-hava"]}
    created = client.post("/places", json=body, headers=headers).json()
    assert created["status"] == "pending" and created["district_id"] == seeded["cankaya"].id
    # Onaylanmamış mekan başkasına görünmez, listede yoktur
    assert client.get(f"/places/{created['id']}").status_code == 404
    assert client.get(f"/places/{created['id']}", headers=headers).status_code == 200
    assert client.get("/places", params={"district_id": seeded["cankaya"].id}).json()["total"] == 4
    # Normal kullanıcı admin işlemi yapamaz
    assert client.get("/admin/places", headers=headers).status_code == 403
    admin = login(client, "admin@example.com", "admin1234")
    pending = client.get("/admin/places", headers=admin).json()
    assert [p["name"] for p in pending] == ["Yeni Bahçe Kafe"]
    r = client.put(f"/admin/places/{created['id']}/status", json={"status": "approved"}, headers=admin)
    assert r.json()["status"] == "approved"
    assert client.get(f"/places/{created['id']}").status_code == 200
    stats = client.get("/admin/stats", headers=admin, params={"province_id": seeded["ankara"].id}).json()
    assert stats[0]["places"] == 5


def test_withdraw_own_suggestion(client, seeded):
    ayse = register(client)
    ali = register(client, email="ali@example.com", name="Ali")
    body = {"name": "Yanlış Kafe", "category": "cafe", "lat": 39.905, "lng": 32.86, "tag_slugs": ["acik-hava"]}
    pid = client.post("/places", json=body, headers=ayse).json()["id"]
    photo = client.post(f"/places/{pid}/photos", files={"file": ("a.jpg", _image_bytes(), "image/jpeg")}, headers=ayse).json()
    file = media_path() / photo["url"].removeprefix("/media/")
    assert file.is_file()
    # Başkası silemez, giriş yapmadan silinemez
    assert client.delete(f"/me/suggestions/{pid}", headers=ali).status_code == 404
    assert client.delete(f"/me/suggestions/{pid}").status_code == 401
    assert client.delete(f"/me/suggestions/{pid}", headers=ayse).status_code == 204
    assert client.get("/me/suggestions", headers=ayse).json() == []
    assert not file.exists()
    # OSM mekanı ve onaylanmış öneri silinemez
    assert client.delete(f"/me/suggestions/{seeded['places']['kafe'].id}", headers=ayse).status_code == 404
    pid = client.post("/places", json=body, headers=ayse).json()["id"]
    admin = login(client, "admin@example.com", "admin1234")
    client.put(f"/admin/places/{pid}/status", json={"status": "approved"}, headers=admin)
    assert client.delete(f"/me/suggestions/{pid}", headers=ayse).status_code == 409


def test_suggest_outside_turkey_rejected(client, seeded):
    headers = register(client)
    r = client.post("/places", json={"name": "Paris Kafe", "category": "cafe", "lat": 48.85, "lng": 2.35}, headers=headers)
    assert r.status_code == 400


# ------------------------------------------------------------------ Yorum, favori, check-in

def test_one_review_per_user_and_ownership(client, seeded):
    pid = seeded["places"]["kafe"].id
    ayse = register(client)
    ali = register(client, email="ali@example.com", name="Ali")
    review = {"ambiance": 5, "price": 4, "quietness": 5, "service": 4, "comment": "Çok sakin."}
    r = client.post(f"/places/{pid}/reviews", json=review, headers=ayse)
    assert r.status_code == 201
    rid = r.json()["id"]
    assert client.post(f"/places/{pid}/reviews", json=review, headers=ayse).status_code == 409
    assert client.put(f"/reviews/{rid}", json=review, headers=ali).status_code == 403
    assert client.delete(f"/reviews/{rid}", headers=ali).status_code == 403
    updated = client.put(f"/reviews/{rid}", json={**review, "price": 2}, headers=ayse).json()
    assert updated["price"] == 2 and updated["updated_at"] is not None
    assert client.post(f"/places/{pid}/reviews", json={**review, "ambiance": 7}, headers=ali).status_code == 422
    admin = login(client, "admin@example.com", "admin1234")
    assert client.delete(f"/admin/reviews/{rid}", headers=admin).status_code == 204


def test_checkin_distance_rule_and_visited_badge(client, seeded):
    kafe = seeded["places"]["kafe"]
    headers = register(client)
    far = client.post(f"/places/{kafe.id}/checkins", json={"lat": 39.93, "lng": 32.86}, headers=headers)
    assert far.status_code == 400 and "150 m" in far.json()["detail"]
    ok = client.post(f"/places/{kafe.id}/checkins", json={"lat": kafe.lat + 0.0005, "lng": kafe.lng}, headers=headers)
    assert ok.status_code == 201 and ok.json()["distance_m"] < 150
    again = client.post(f"/places/{kafe.id}/checkins", json={"lat": kafe.lat, "lng": kafe.lng}, headers=headers)
    assert again.status_code == 409
    client.post(f"/places/{kafe.id}/reviews", json={"ambiance": 4, "price": 4, "quietness": 4, "service": 4}, headers=headers)
    detail = client.get(f"/places/{kafe.id}", headers=headers).json()
    assert detail["visited_by_me"] and detail["reviews"][0]["visited"] is True
    passport = client.get("/me/passport", headers=headers).json()
    assert passport["stats"]["total"] == 1
    assert next(b for b in passport["badges"] if b["code"] == "first-step")["earned"]


def test_favorite_reinforces_profile(client, seeded):
    headers = register(client)
    pid = seeded["places"]["muze"].id
    assert client.post(f"/places/{pid}/favorite", headers=headers).status_code == 204
    favs = client.get("/me/favorites", headers=headers).json()
    assert [f["name"] for f in favs] == ["Kent Müzesi"]
    prefs = {p["slug"]: p["weight"] for p in client.get("/me", headers=headers).json()["preferences"]}
    assert prefs["tarihi"] > 0
    assert client.delete(f"/places/{pid}/favorite", headers=headers).status_code == 204
    assert client.get("/me/favorites", headers=headers).json() == []


# ------------------------------------------------------------------ Fotoğraf

def _image_bytes(fmt="JPEG", size=(40, 40)):
    buf = io.BytesIO()
    Image.new("RGB", size, (200, 100, 50)).save(buf, fmt)
    return buf.getvalue()


def test_photo_type_and_size_limits(client, seeded, monkeypatch):
    from app.core.config import settings

    headers = register(client)
    pid = seeded["places"]["galeri"].id
    ok = client.post(f"/places/{pid}/photos", files={"file": ("a.jpg", _image_bytes(), "image/jpeg")}, headers=headers)
    assert ok.status_code == 201 and ok.json()["url"].startswith("/media/places/")
    assert client.get(ok.json()["url"]).status_code in (200, 404)  # statik dosya, test dizininde
    bad = client.post(f"/places/{pid}/photos", files={"file": ("a.txt", b"merhaba", "text/plain")}, headers=headers)
    assert bad.status_code == 415
    gif = client.post(f"/places/{pid}/photos", files={"file": ("a.gif", _image_bytes("GIF"), "image/gif")}, headers=headers)
    assert gif.status_code == 415
    monkeypatch.setattr(settings, "max_photo_bytes", 100)
    big = client.post(f"/places/{pid}/photos", files={"file": ("b.jpg", _image_bytes(), "image/jpeg")}, headers=headers)
    assert big.status_code == 413
    other = register(client, email="x@example.com", name="Xx")
    assert client.delete(f"/photos/{ok.json()['id']}", headers=other).status_code == 403
    assert client.delete(f"/photos/{ok.json()['id']}", headers=headers).status_code == 204


# ------------------------------------------------------------------ Öneriler ve rota

def _add_reviews(db, place: Place, ratings: list[int], start_user=100):
    for i, r in enumerate(ratings):
        u = User(name=f"Demo {start_user + i}", email=f"d{start_user + i}@demo.local", password_hash="x", is_demo=True)
        db.add(u)
        db.flush()
        db.add(Review(user_id=u.id, place_id=place.id, ambiance=r, price=r, quietness=r, service=r, is_demo=True))
    db.commit()


def test_recommendations_personal_hidden_and_explanation(client, seeded, db):
    p = seeded["places"]
    _add_reviews(db, db.get(Place, p["kafe"].id), [5, 5, 4], 100)
    _add_reviews(db, db.get(Place, p["muze"].id), [4] * 30, 200)
    headers = register(client)
    client.post("/me/survey", json={"interests": ["calismaya-uygun"]}, headers=headers)
    cid = seeded["cankaya"].id
    r = client.get("/recommendations/for-you", headers=headers,
                   params={"district_id": cid, "lat": KIZILAY[0], "lng": KIZILAY[1], "hour": 12}).json()
    top = r["items"][0]
    assert top["place"]["name"] == "Sessiz Köşe Kafe"
    assert r["used_location"] is True
    assert "uzakta" in top["explanation"] or "sevdiğin" in top["explanation"]
    assert abs(sum(top["weights_used"].values()) - 1) < 1e-3
    hidden = client.get("/recommendations/hidden", params={"district_id": cid}).json()["items"]
    assert hidden[0]["place"]["name"] == "Sessiz Köşe Kafe"
    assert all(h["place"]["review_count"] > 0 for h in hidden)
    # Kullanıcı bölge dışındaysa yakınlık katılmaz
    out = client.get("/recommendations/for-you", headers=headers,
                     params={"district_id": cid, "lat": 41.0, "lng": 29.0}).json()
    assert out["used_location"] is False
    assert all(i["components"]["proximity"] is None for i in out["items"])
    assert client.get("/recommendations/surprise", params={"district_id": cid}).status_code == 200


def test_route_plan(client, seeded):
    r = client.post("/routes/plan", json={
        "district_id": seeded["cankaya"].id, "start_lat": KIZILAY[0], "start_lng": KIZILAY[1],
    }).json()
    assert r["stop_count"] == 10
    assert len(r["stops"]) == 4  # test verisindeki 4 mekanın hepsi 3 km içinde
    assert "kuş uçuşu" in r["note"] and "yalnızca 4 mekan" in r["note"]
    assert [s["order"] for s in r["stops"]] == [1, 2, 3, 4]
    assert r["stops"][0]["place"]["name"] == "Sessiz Köşe Kafe"  # başlangıca en yakın


def test_route_plan_matches_tags_honestly(client, seeded):
    r = client.post("/routes/plan", json={
        "district_id": seeded["cankaya"].id, "start_lat": KIZILAY[0], "start_lng": KIZILAY[1],
        "stop_count": 3, "categories": ["cafe"], "tag_slugs": ["calismaya-uygun", "manzarali"],
    }).json()
    assert [s["place"]["name"] for s in r["stops"]] == ["Sessiz Köşe Kafe"]
    stop = r["stops"][0]
    assert stop["matched_tags"] == ["calismaya-uygun"] and stop["missing_tags"] == ["manzarali"]
    assert "'Manzaralı' bilgisi" in r["note"]
    assert client.post("/routes/plan", json={
        "district_id": seeded["cankaya"].id, "start_lat": KIZILAY[0], "start_lng": KIZILAY[1], "stop_count": 11,
    }).status_code == 422


# ------------------------------------------------------------------ KVKK

def test_export_and_delete_account(client, seeded, db):
    headers = register(client)
    pid = seeded["places"]["kafe"].id
    client.post(f"/places/{pid}/reviews", json={"ambiance": 4, "price": 4, "quietness": 4, "service": 4}, headers=headers)
    data = client.get("/me/export", headers=headers).json()
    assert data["user"]["email"] == "ayse@example.com" and len(data["reviews"]) == 1
    assert client.delete("/me", headers=headers).status_code == 204
    assert client.get("/me", headers=headers).status_code == 401
    assert db.query(Review).count() == 0
    assert db.query(RefreshToken).count() == 0  # oturum anahtarları da silinir
    assert db.query(District).count() == 3
