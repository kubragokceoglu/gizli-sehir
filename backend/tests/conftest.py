"""Test altyapısı: bellek içi SQLite, internet yok (hava durumu ve Overpass taklit edilir)."""
import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, event
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

from app.core.config import settings
from app.core.database import Base, get_db
from app.core.security import hash_password
from app.core.text import normalize
from app.main import app
from app.models import District, Place, PlaceTag, Province, User
from app.routers import geo as geo_router
from app.services import weather
from app.services.tags import ensure_tags

KIZILAY = (39.9208, 32.8541)


@pytest.fixture()
def session_factory(tmp_path, monkeypatch):
    engine = create_engine("sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool)

    @event.listens_for(engine, "connect")
    def _fk(dbapi_conn, _):
        dbapi_conn.execute("PRAGMA foreign_keys=ON")

    import app.models  # noqa: F401

    Base.metadata.create_all(engine)
    factory = sessionmaker(bind=engine, autoflush=False, expire_on_commit=False)
    monkeypatch.setattr(settings, "media_dir", str(tmp_path / "media"))
    monkeypatch.setattr(weather, "get_weather", lambda lat, lng: None)
    monkeypatch.setattr(geo_router, "session_factory", factory)
    return factory


@pytest.fixture()
def db(session_factory):
    with session_factory() as s:
        yield s


def _area(name, osm_id, lat, lng, d, **kw):
    return dict(
        name=name, name_norm=normalize(name), osm_id=osm_id, lat=lat, lng=lng,
        min_lat=lat - d, max_lat=lat + d, min_lng=lng - d, max_lng=lng + d, **kw,
    )


@pytest.fixture()
def seeded(db):
    """Ankara/Çankaya + İstanbul/Kadıköy ve birkaç mekan."""
    tags = ensure_tags(db)
    ankara = Province(**_area("Ankara", 1, 39.93, 32.85, 1.0))
    istanbul = Province(**_area("İstanbul", 2, 41.01, 28.97, 0.8))
    db.add_all([ankara, istanbul])
    db.flush()
    cankaya = District(**_area("Çankaya", 11, 39.90, 32.86, 0.08), province_id=ankara.id, load_status="loaded")
    kecioren = District(**_area("Keçiören", 12, 40.00, 32.86, 0.04), province_id=ankara.id, load_status="not_loaded")
    kadikoy = District(**_area("Kadıköy", 21, 40.99, 29.03, 0.03), province_id=istanbul.id, load_status="not_loaded")
    db.add_all([cankaya, kecioren, kadikoy])
    db.flush()

    def place(name, cat, lat, lng, tag_slugs=()):
        p = Place(name=name, name_norm=normalize(name), category=cat, lat=lat, lng=lng,
                  district_id=cankaya.id, status="approved", source="osm")
        for s in tag_slugs:
            p.tags.append(PlaceTag(tag_id=tags[s].id))
        db.add(p)
        return p

    places = {
        "kafe": place("Sessiz Köşe Kafe", "cafe", 39.9210, 32.8545, ["calismaya-uygun"]),
        "muze": place("Kent Müzesi", "museum", 39.9250, 32.8600, ["tarihi"]),
        "galeri": place("Işık Galeri", "gallery", 39.9100, 32.8600, ["sanat"]),
        "kale": place("Eski Kale", "historic", 39.9400, 32.8650, ["tarihi", "acik-hava"]),
    }
    admin = User(name="Yönetici", email="admin@example.com", password_hash=hash_password("admin1234"), role="admin")
    db.add(admin)
    db.commit()
    return {"ankara": ankara, "istanbul": istanbul, "cankaya": cankaya, "kecioren": kecioren,
            "kadikoy": kadikoy, "places": places, "admin": admin}


@pytest.fixture()
def client(session_factory):
    def override():
        with session_factory() as s:
            yield s

    app.dependency_overrides[get_db] = override
    yield TestClient(app)
    app.dependency_overrides.clear()


def register(client, email="ayse@example.com", name="Ayşe", password="parola123"):
    r = client.post("/auth/register", json={"name": name, "email": email, "password": password})
    assert r.status_code == 201, r.text
    return {"Authorization": f"Bearer {r.json()['access_token']}"}


def login(client, email, password):
    r = client.post("/auth/login", json={"email": email, "password": password})
    assert r.status_code == 200, r.text
    return {"Authorization": f"Bearer {r.json()['access_token']}"}
