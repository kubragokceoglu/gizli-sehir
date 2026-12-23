"""Mekanlara Vikipedi açıklaması ve Wikimedia Commons fotoğrafı bulur (yalnızca gerçek, açık lisanslı veri).

Eşleştirme sırası:
1. OSM kaydındaki "wikidata" / "wikipedia" etiketi (haritacılar elle bağlamış, en güvenilir yol).
2. Yoksa Türkçe Vikipedi'de 500 m içindeki, adı mekanla birebir aynı olan madde.
Eşleşme bulunamazsa hiçbir şey yazılmaz: veri uydurulmaz. Lisans gereği yazar ve lisans adı da saklanır.
"""
import html
import io
import logging
import re
import time
from collections.abc import Callable, Iterable
from dataclasses import dataclass
from urllib.parse import quote

import httpx
from PIL import Image, UnidentifiedImageError
from sqlalchemy.orm import Session

from app.core.config import media_path
from app.core.text import normalize
from app.models import Place, PlaceWiki
from app.services.geo import haversine_m
from app.services.overpass import run_query

log = logging.getLogger(__name__)

# Wikimedia, istemcinin kendini tanıtmasını ister
USER_AGENT = "GizliSehir/0.1 (https://github.com/kubragokceoglu/gizli-sehir; universite bitirme projesi)"
WIKIDATA_API = "https://www.wikidata.org/w/api.php"
TRWIKI_API = "https://tr.wikipedia.org/w/api.php"
COMMONS_API = "https://commons.wikimedia.org/w/api.php"

SUMMARY_LICENSE = "CC BY-SA 4.0"
MAX_SUMMARY_CHARS = 600
NAME_MATCH_RADIUS_M = 500
# Wikidata koordinatı bundan uzaksa eşleşme yanlıştır (ör. kişi ya da marka maddesi)
MAX_COORD_GAP_M = 1500
IMAGE_WIDTH = 960
IMAGE_FORMATS = ("JPEG", "PNG", "WEBP")

GetJson = Callable[[str, dict], dict]
GetBytes = Callable[[str], bytes]


@dataclass
class WikiInfo:
    wikidata_id: str
    title: str | None = None
    summary: str | None = None
    summary_url: str | None = None
    image_url: str | None = None
    image_page_url: str | None = None
    image_author: str | None = None
    image_license: str | None = None


def _get(url: str, params: dict | None = None) -> httpx.Response:
    """Kısa beklemeli istek; sunucu "yavaşla" (429) veya geçici hata (5xx) derse bekleyip yeniden dener."""
    for attempt in range(4):
        resp = httpx.get(url, params=params, headers={"User-Agent": USER_AGENT}, timeout=30, follow_redirects=True)
        if resp.status_code != 429 and resp.status_code < 500:
            break
        retry_after = resp.headers.get("Retry-After", "")
        time.sleep(min(int(retry_after), 60) if retry_after.isdigit() else 3 * 2**attempt)
    resp.raise_for_status()
    time.sleep(0.1)
    return resp


def get_json(url: str, params: dict) -> dict:
    return _get(url, {"format": "json", "formatversion": "2", **params}).json()


def get_bytes(url: str) -> bytes:
    return _get(url).content


def _chunks(items: list, size: int) -> Iterable[list]:
    for i in range(0, len(items), size):
        yield items[i:i + size]


def clean_html(text: str | None, limit: int = 200) -> str | None:
    """Commons'taki yazar alanı HTML gelir; düz metne çevirir."""
    if not text:
        return None
    plain = html.unescape(re.sub(r"<[^>]+>", " ", text))
    return re.sub(r"\s+", " ", plain).strip()[:limit] or None


def shorten(text: str | None, limit: int = MAX_SUMMARY_CHARS) -> str | None:
    """Uzun özeti cümle sonunda keser."""
    text = re.sub(r"\s+", " ", text or "").strip()
    if not text:
        return None
    if len(text) <= limit:
        return text
    cut = text[:limit]
    end = cut.rfind(". ")
    return cut[:end + 1] if end > limit // 3 else cut.rsplit(" ", 1)[0] + "…"


# ------------------------------------------------------------------ Eşleştirme

def osm_link_query(places: list[Place]) -> str:
    parts = []
    for kind in ("node", "way", "relation"):
        ids = ",".join(str(p.osm_id) for p in places if p.osm_type == kind and p.osm_id)
        if ids:
            parts.append(f'{kind}(id:{ids})[~"^(wikidata|wikipedia)$"~"."];')
    return f"[out:json][timeout:120];({''.join(parts)});out tags;" if parts else ""


def ids_from_osm(
    places: list[Place], fetch_osm: Callable[[str], dict], fetch: GetJson
) -> dict[int, str]:
    """OSM etiketlerinden mekan id -> Wikidata id."""
    query = osm_link_query(places)
    if not query:
        return {}
    by_key = {(p.osm_type, p.osm_id): p.id for p in places}
    result: dict[int, str] = {}
    titles: dict[int, str] = {}
    for e in fetch_osm(query).get("elements", []):
        pid = by_key.get((e.get("type"), e.get("id")))
        if pid is None:
            continue
        tags = e.get("tags") or {}
        qid = (tags.get("wikidata") or "").split(";")[0].strip()
        if re.fullmatch(r"Q\d+", qid):
            result[pid] = qid
        elif tags.get("wikipedia", "").startswith("tr:"):
            titles[pid] = tags["wikipedia"][3:].strip()
    by_title = _wikidata_ids_of_titles(sorted(set(titles.values())), fetch)
    result.update({pid: by_title[t] for pid, t in titles.items() if t in by_title})
    return result


def _wikidata_ids_of_titles(titles: list[str], fetch: GetJson) -> dict[str, str]:
    result: dict[str, str] = {}
    for chunk in _chunks(titles, 50):
        query = fetch(TRWIKI_API, {
            "action": "query", "prop": "pageprops", "ppprop": "wikibase_item",
            "redirects": "1", "titles": "|".join(chunk),
        }).get("query", {})
        # Vikipedi başlığı düzeltir/yönlendirirse istenen ada geri bağla
        final = {t: t for t in chunk}
        for step in ("normalized", "redirects"):
            moves = {m["from"]: m["to"] for m in query.get(step, [])}
            final = {asked: moves.get(now, now) for asked, now in final.items()}
        ids = {p["title"]: p["pageprops"]["wikibase_item"] for p in query.get("pages", [])
               if p.get("pageprops", {}).get("wikibase_item")}
        result.update({asked: ids[now] for asked, now in final.items() if now in ids})
    return result


def ids_from_nearby_titles(places: list[Place], fetch: GetJson) -> dict[int, str]:
    """Yakındaki, adı birebir aynı Türkçe Vikipedi maddesinden mekan id -> Wikidata id."""
    titles: dict[int, str] = {}
    for p in places:
        data = fetch(TRWIKI_API, {
            "action": "query", "list": "geosearch", "gscoord": f"{p.lat}|{p.lng}",
            "gsradius": str(NAME_MATCH_RADIUS_M), "gslimit": "50",
        })
        for hit in data.get("query", {}).get("geosearch", []):
            # "Roma Hamamı (Ankara)" -> "Roma Hamamı"; "Kocatepe Camii, Ankara" -> "Kocatepe Camii"
            bare = re.sub(r"\s*\([^)]*\)$", "", hit["title"]).split(",")[0]
            if normalize(bare) == p.name_norm:
                titles[p.id] = hit["title"]
                break
    by_title = _wikidata_ids_of_titles(sorted(set(titles.values())), fetch)
    return {pid: by_title[t] for pid, t in titles.items() if t in by_title}


# ------------------------------------------------------------------ İçerik

def _claim(entity: dict, prop: str):
    for c in entity.get("claims", {}).get(prop, []):
        value = c.get("mainsnak", {}).get("datavalue", {}).get("value")
        if value is not None:
            return value
    return None


def fetch_infos(matches: dict[int, str], places: dict[int, Place], fetch: GetJson) -> dict[int, WikiInfo]:
    """Wikidata id'lerinden özet ve fotoğraf bilgisi. Boş kalanlar sonuçta yer almaz."""
    infos: dict[int, WikiInfo] = {}
    files: dict[int, str] = {}
    entities: dict[str, dict] = {}
    for chunk in _chunks(sorted(set(matches.values())), 50):
        entities.update(fetch(WIKIDATA_API, {
            "action": "wbgetentities", "ids": "|".join(chunk),
            "props": "claims|sitelinks", "sitefilter": "trwiki",
        }).get("entities", {}))
    for pid, qid in matches.items():
        entity = entities.get(qid)
        if not entity or "missing" in entity:
            continue
        coord = _claim(entity, "P625")
        place = places[pid]
        if coord and haversine_m(place.lat, place.lng, coord["latitude"], coord["longitude"]) > MAX_COORD_GAP_M:
            log.info("%s: %s koordinatı uzak, atlandı", place.name, qid)
            continue
        infos[pid] = WikiInfo(qid, title=entity.get("sitelinks", {}).get("trwiki", {}).get("title"))
        image = _claim(entity, "P18")
        if isinstance(image, str):
            files[pid] = image

    summaries = _summaries(sorted({i.title for i in infos.values() if i.title}), fetch)
    images = _images(sorted(set(files.values())), fetch)
    for pid, info in infos.items():
        if info.title in summaries:
            info.summary = summaries[info.title]
            info.summary_url = "https://tr.wikipedia.org/wiki/" + quote(info.title.replace(" ", "_"))
        if files.get(pid) in images:
            info.image_url, info.image_page_url, info.image_author, info.image_license = images[files[pid]]
    return {pid: i for pid, i in infos.items() if i.summary or i.image_url}


def _summaries(titles: list[str], fetch: GetJson) -> dict[str, str]:
    result: dict[str, str] = {}
    for chunk in _chunks(titles, 20):  # giriş metni isteğinde sınır 20
        data = fetch(TRWIKI_API, {
            "action": "query", "prop": "extracts", "exintro": "1", "explaintext": "1",
            "exlimit": "20", "titles": "|".join(chunk),
        })
        for page in data.get("query", {}).get("pages", []):
            text = shorten(page.get("extract"))
            if text:
                result[page["title"]] = text
    return result


def _images(names: list[str], fetch: GetJson) -> dict[str, tuple[str, str, str | None, str]]:
    result: dict[str, tuple[str, str, str | None, str]] = {}
    for chunk in _chunks(names, 50):
        data = fetch(COMMONS_API, {
            "action": "query", "prop": "imageinfo", "iiprop": "url|extmetadata",
            "iiurlwidth": str(IMAGE_WIDTH), "titles": "|".join(f"File:{n}" for n in chunk),
        })
        for page in data.get("query", {}).get("pages", []):
            info = (page.get("imageinfo") or [None])[0]
            if not info:
                continue
            meta = info.get("extmetadata", {})
            license_name = clean_html(meta.get("LicenseShortName", {}).get("value"), 60)
            url = info.get("thumburl") or info.get("url")
            if not license_name or not url:
                continue  # lisansı bilinmeyen görsel kullanılmaz
            author = clean_html(meta.get("Artist", {}).get("value"))
            result[page["title"].split(":", 1)[1]] = (url, info["descriptionurl"], author, license_name)
    return result


# ------------------------------------------------------------------ Kayıt

def download_image(place_id: int, url: str, fetch: GetBytes) -> str | None:
    """Görseli sunucunun medya klasörüne indirir; göreli yolu döndürür. Bozuksa None."""
    raw = fetch(url)
    try:
        with Image.open(io.BytesIO(raw)) as img:
            if img.format not in IMAGE_FORMATS:
                return None
            out = io.BytesIO()
            img.convert("RGB").save(out, "JPEG", quality=85)
    except (UnidentifiedImageError, OSError):
        return None
    rel = f"wiki/{place_id}.jpg"
    target = media_path() / rel
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(out.getvalue())
    return rel


def enrich_places(
    db: Session,
    places: list[Place],
    *,
    fetch_osm: Callable[[str], dict] | None = None,
    fetch: GetJson = get_json,
    fetch_bytes: GetBytes = get_bytes,
    progress: Callable[[str], None] = lambda _: None,
) -> dict[str, int]:
    """Mekanları eşleştirir, bilgileri indirir ve kaydeder. Sayıları döndürür."""
    fetch_osm = fetch_osm or (lambda q: run_query(q, timeout_s=150, rounds=2))
    by_id = {p.id: p for p in places}
    matches: dict[int, str] = {}
    for chunk in _chunks([p for p in places if p.osm_id], 1000):
        matches.update(ids_from_osm(chunk, fetch_osm, fetch))
    progress(f"OSM bağlantısıyla eşleşen: {len(matches)}")
    # Kafe adları çok ortak olduğundan ada göre arama yalnızca kültürel mekanlarda yapılır
    rest = [p for p in places if p.id not in matches and p.category != "cafe"]
    by_name = ids_from_nearby_titles(rest, fetch)
    matches.update(by_name)
    progress(f"Aynı adlı yakın Vikipedi maddesiyle eşleşen: {len(by_name)}")

    infos = fetch_infos(matches, by_id, fetch)
    counts = {"summary": 0, "image": 0}
    for pid, info in infos.items():
        image_path = None
        if info.image_url:
            try:
                image_path = download_image(pid, info.image_url, fetch_bytes)
            except httpx.HTTPError as exc:
                log.warning("%s fotoğrafı indirilemedi: %s", by_id[pid].name, exc)
        if not image_path and not info.summary:
            continue
        db.merge(PlaceWiki(
            place_id=pid, wikidata_id=info.wikidata_id,
            summary=info.summary, summary_url=info.summary_url,
            summary_license=SUMMARY_LICENSE if info.summary else None,
            image_path=image_path,
            image_page_url=info.image_page_url if image_path else None,
            image_author=info.image_author if image_path else None,
            image_license=info.image_license if image_path else None,
        ))
        db.commit()  # her mekan ayrı: yarıda kesilirse indirilenler kaybolmaz, veritabanı uzun kilitlenmez
        counts["summary"] += bool(info.summary)
        counts["image"] += bool(image_path)
        progress(f"  {by_id[pid].name}: {'açıklama ' if info.summary else ''}{'fotoğraf' if image_path else ''}".rstrip())
    return counts
