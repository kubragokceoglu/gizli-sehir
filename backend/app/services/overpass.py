"""Overpass API istemcisi: zaman aşımı, birden fazla sunucu ve sınırlı tekrar deneme."""
import logging
import time

import httpx

from app.core.config import settings

log = logging.getLogger(__name__)

USER_AGENT = "GizliSehir/0.1 (universite bitirme projesi)"

FALLBACK_ENDPOINTS = [
    "https://overpass-api.de/api/interpreter",
    "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
    "https://overpass.private.coffee/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
]


class OverpassError(Exception):
    pass


def endpoints() -> list[str]:
    result = [settings.overpass_url]
    result += [e for e in FALLBACK_ENDPOINTS if e != settings.overpass_url]
    return result


def run_query(query: str, timeout_s: float = 180, rounds: int = 3) -> dict:
    """Sorguyu çalıştırır. Her turda tüm sunucuları dener; başarısızsa bekleyip tekrar eder."""
    last_error = "bilinmeyen hata"
    wait = 5.0
    for attempt in range(rounds):
        for url in endpoints():
            try:
                resp = httpx.post(
                    url,
                    data={"data": query},
                    headers={"User-Agent": USER_AGENT, "Accept": "application/json"},
                    timeout=timeout_s,
                )
                if resp.status_code != 200:
                    last_error = f"{url} -> HTTP {resp.status_code}"
                    log.warning("Overpass: %s", last_error)
                    continue
                try:
                    data = resp.json()
                except ValueError:
                    last_error = f"{url} -> JSON olmayan yanıt"
                    log.warning("Overpass: %s", last_error)
                    continue
                remark = data.get("remark") or ""
                if "runtime error" in remark or "timed out" in remark:
                    last_error = f"{url} -> {remark[:120]}"
                    log.warning("Overpass: %s", last_error)
                    continue
                return data
            except httpx.HTTPError as exc:
                last_error = f"{url} -> {type(exc).__name__}"
                log.warning("Overpass: %s", last_error)
        if attempt < rounds - 1:
            time.sleep(wait)
            wait *= 2
    raise OverpassError(f"Overpass yanıt vermedi: {last_error}")
