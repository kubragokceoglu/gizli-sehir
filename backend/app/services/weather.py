"""Open-Meteo'dan anlık hava durumu. Çalışmazsa None döner; uygulama onsuz devam eder."""
import logging
import threading
import time

import httpx

from app.core.config import settings

log = logging.getLogger(__name__)

_cache: dict[tuple[float, float], tuple[float, dict | None]] = {}
_guard = threading.Lock()
OK_TTL_S = 30 * 60
FAIL_TTL_S = 5 * 60

# WMO hava kodları: yağış içerenler
RAIN_CODES = set(range(51, 68)) | set(range(80, 83)) | {95, 96, 99}
SNOW_CODES = set(range(71, 78)) | {85, 86}


def describe(code: int) -> str:
    if code == 0:
        return "Açık"
    if code in (1, 2, 3):
        return "Parçalı bulutlu"
    if code in (45, 48):
        return "Sisli"
    if code in RAIN_CODES:
        return "Yağmurlu"
    if code in SNOW_CODES:
        return "Karlı"
    return "Bulutlu"


def get_weather(lat: float, lng: float) -> dict | None:
    key = (round(lat, 1), round(lng, 1))
    now = time.time()
    with _guard:
        cached = _cache.get(key)
        if cached and cached[0] > now:
            return cached[1]
    result: dict | None
    try:
        resp = httpx.get(
            settings.open_meteo_url,
            params={"latitude": key[0], "longitude": key[1], "current": "temperature_2m,weather_code"},
            timeout=3.0,
        )
        resp.raise_for_status()
        cur = resp.json()["current"]
        code = int(cur["weather_code"])
        result = {
            "temperature": float(cur["temperature_2m"]),
            "code": code,
            "is_wet": code in RAIN_CODES or code in SNOW_CODES,
            "description": describe(code),
        }
        ttl = OK_TTL_S
    except (httpx.HTTPError, KeyError, ValueError, TypeError) as exc:
        log.info("Hava durumu alınamadı: %s", exc)
        result, ttl = None, FAIL_TTL_S
    with _guard:
        _cache[key] = (now + ttl, result)
    return result
