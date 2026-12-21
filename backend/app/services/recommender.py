"""Öneri motoru: Gizli Mekan Skoru ve Kişisel Skor.

Bu modül veritabanına dokunmaz; yalnızca saf fonksiyonlardan oluşur ve
tests/test_recommender.py ile doğrudan test edilir.

Gizli Mekan Skoru (seçili bölgenin mekanları arasında):
    ortalama puan = dört puan türünün ortalaması
    kalite        = (ortalama puan - 1) / 4
    popülerlik    = log(1 + yorum) / log(1 + bölgedeki en yüksek yorum sayısı)
    güven         = yorum / (yorum + K)
    gizli_ham     = kalite * (1 - popülerlik) * güven
    gizli_skor    = gizli_ham / bölgedeki en yüksek gizli_ham    (0-1 aralığı)

Kişisel skor = ağırlıklı toplam (ilgi, gizli, yakınlık, bağlam). Eksik bileşen
çıkarılır ve kalan ağırlıklar toplamı 1 olacak şekilde yeniden dağıtılır.
"""
from __future__ import annotations

import math
from dataclasses import dataclass, field

import numpy as np
from sklearn.metrics.pairwise import cosine_similarity

from app.core import recommendation_settings as cfg
from app.services.tags import INDOOR_CATEGORIES, TAGS

TAG_ORDER = [slug for slug, _ in TAGS]

# Açıklama cümlelerinde kullanılan sıfatlar
TAG_ADJECTIVE = {
    "sessiz": "sessiz",
    "manzarali": "manzaralı",
    "tarihi": "tarihi",
    "sanat": "sanatla ilgili",
    "calismaya-uygun": "çalışmaya uygun",
    "ekonomik": "ekonomik",
    "evcil-hayvan-dostu": "evcil hayvan dostu",
    "acik-hava": "açık alanlı",
    "engelsiz": "engelsiz erişimli",
    "kitap": "kitapla ilgili",
}

OUTDOOR_TAGS = {"acik-hava", "manzarali"}


@dataclass
class PlaceStats:
    place_id: int
    category: str
    lat: float
    lng: float
    tags: set[str] = field(default_factory=set)
    review_count: int = 0
    avg_rating: float | None = None  # dört puanın ortalaması (1-5)


@dataclass
class Context:
    hour: int
    weather: dict | None = None  # {"temperature": float, "is_wet": bool, "description": str}


@dataclass
class ScoredPlace:
    place_id: int
    score: float
    components: dict[str, float | None]
    weights_used: dict[str, float]
    explanation: str
    badge: str | None
    distance_m: float | None = None


# ---------------------------------------------------------------- Gizli Mekan Skoru

def hidden_scores(stats: list[PlaceStats], k: int = cfg.CONFIDENCE_K) -> dict[int, float | None]:
    """Her mekan için 0-1 gizli skor. Yorumu olmayan mekan için None döner."""
    max_reviews = max((s.review_count for s in stats), default=0)
    raw: dict[int, float | None] = {}
    for s in stats:
        if s.review_count <= 0 or s.avg_rating is None:
            raw[s.place_id] = None
            continue
        quality = (s.avg_rating - 1) / 4
        popularity = math.log1p(s.review_count) / math.log1p(max_reviews) if max_reviews > 0 else 0.0
        confidence = s.review_count / (s.review_count + k)
        raw[s.place_id] = max(0.0, quality * (1 - popularity) * confidence)
    top = max((v for v in raw.values() if v is not None), default=0.0)
    if top <= 0:
        return {pid: (0.0 if v is not None else None) for pid, v in raw.items()}
    return {pid: (v / top if v is not None else None) for pid, v in raw.items()}


# ---------------------------------------------------------------- Bileşenler

def tag_vector(weights: dict[str, float]) -> np.ndarray:
    return np.array([[float(weights.get(slug, 0.0)) for slug in TAG_ORDER]])


def interest_score(user_weights: dict[str, float], place_tags: set[str]) -> float | None:
    """Kullanıcı ve mekan etiket vektörleri arasındaki kosinüs benzerliği.

    Kullanıcının hiç tercihi yoksa bileşen yoktur (None). Mekanın etiketi yoksa 0'dır.
    """
    if not any(v > 0 for v in user_weights.values()):
        return None
    if not place_tags:
        return 0.0
    u = tag_vector(user_weights)
    p = tag_vector({t: 1.0 for t in place_tags})
    return float(cosine_similarity(u, p)[0, 0])


def interest_scores(user_weights: dict[str, float], place_tag_sets: list[set[str]]) -> list[float | None]:
    """interest_score'un toplu hâli: tüm mekanlar için tek bir matris işlemi.

    Mekan başına ayrı çağrı yerine (N mekan × 1 çağrı) tek çağrı yapılır; sonuç aynıdır.
    """
    if not any(v > 0 for v in user_weights.values()):
        return [None] * len(place_tag_sets)
    if not place_tag_sets:
        return []
    u = tag_vector(user_weights)
    matrix = np.array([[1.0 if slug in tags else 0.0 for slug in TAG_ORDER] for tags in place_tag_sets])
    sims = cosine_similarity(u, matrix)[0]  # etiketsiz mekan (sıfır vektör) için 0 döner
    return [float(v) for v in sims]


def proximity_score(distance_m: float | None, zero_at: float = cfg.PROXIMITY_ZERO_AT_M) -> float | None:
    if distance_m is None:
        return None
    return max(0.0, 1.0 - distance_m / zero_at)


def _hour_fit(category: str, hour: int) -> float:
    if category == "cafe":
        return 1.0 if 8 <= hour < 23 else 0.4
    if category in ("museum", "gallery"):
        if 10 <= hour < 17:
            return 1.0
        return 0.6 if 9 <= hour < 19 else 0.2
    if category == "culture":
        return 0.9 if 10 <= hour < 22 else 0.3
    # tarihi yapılar: gün ışığında
    return 1.0 if 8 <= hour < 18 else 0.4


def _is_outdoor(category: str, tags: set[str]) -> bool:
    return category not in INDOOR_CATEGORIES or bool(tags & OUTDOOR_TAGS)


def context_score(category: str, tags: set[str], ctx: Context) -> tuple[float, str | None]:
    """Saat ve (varsa) hava durumuna uyum. Hava yoksa yalnızca saat kullanılır."""
    hour_fit = _hour_fit(category, ctx.hour)
    reason = None
    if ctx.hour >= 18 and category == "cafe" and hour_fit == 1.0:
        reason = "akşam saatine uygun olduğu"
    if ctx.weather is None:
        return hour_fit, reason
    temp = ctx.weather.get("temperature", 18.0)
    wet = bool(ctx.weather.get("is_wet"))
    outdoor = _is_outdoor(category, tags)
    if wet or temp < 5:
        weather_fit = 0.2 if outdoor else 1.0
        if not outdoor:
            reason = "yağışlı/soğuk havada kapalı bir mekan olduğu" if wet else "soğuk havada kapalı bir mekan olduğu"
    elif 15 <= temp <= 28:
        weather_fit = 1.0 if outdoor else 0.7
        if outdoor:
            reason = "hava güzelken dışarıda vakit geçirebileceğin"
    else:
        weather_fit = 0.7
    return (hour_fit + weather_fit) / 2, reason


def combine(components: dict[str, float | None], weights: dict[str, float] | None = None) -> tuple[float, dict[str, float]]:
    """Eksik (None) bileşenleri çıkarır, kalan ağırlıkları toplamı 1 olacak şekilde ölçekler."""
    weights = weights or cfg.WEIGHTS
    present = {k: w for k, w in weights.items() if components.get(k) is not None}
    total = sum(present.values())
    if total <= 0:
        return 0.0, {}
    used = {k: w / total for k, w in present.items()}
    score = sum(used[k] * float(components[k]) for k in used)
    return score, used


def blend_mood(user_weights: dict[str, float], mood: str | None) -> dict[str, float]:
    """Ruh hali modu: seçilen modun etiketlerini kullanıcı vektörüne karıştırır."""
    if not mood or mood not in cfg.MOOD_TAGS:
        return user_weights
    mood_vec = {t: 1.0 for t in cfg.MOOD_TAGS[mood]}
    b = cfg.MOOD_BLEND
    keys = set(user_weights) | set(mood_vec)
    if not any(v > 0 for v in user_weights.values()):
        return mood_vec
    return {k: (1 - b) * user_weights.get(k, 0.0) + b * mood_vec.get(k, 0.0) for k in keys}


# ---------------------------------------------------------------- Açıklama

def format_distance(distance_m: float) -> str:
    if distance_m < 1000:
        return f"{int(round(distance_m / 50.0) * 50) or 50} m"
    return f"{distance_m / 1000:.1f} km".replace(".", ",")


def explain(
    components: dict[str, float | None],
    used: dict[str, float],
    *,
    user_weights: dict[str, float],
    place_tags: set[str],
    stats: PlaceStats,
    distance_m: float | None,
    context_reason: str | None,
) -> str:
    """Gerçek skor bileşenlerinden Türkçe açıklama üretir (katkısı en yüksek iki neden)."""
    reasons: list[tuple[float, str]] = []

    if "interest" in used and components["interest"]:
        matched = sorted(
            (t for t in place_tags if user_weights.get(t, 0) > 0),
            key=lambda t: -user_weights[t],
        )[:2]
        if matched:
            adjectives = " ve ".join(TAG_ADJECTIVE.get(t, t) for t in matched)
            reasons.append((used["interest"] * components["interest"], f"{adjectives} yerleri sevdiğin"))

    if "hidden" in used and components["hidden"] and components["hidden"] >= 0.3 and stats.avg_rating:
        text = (
            f"az bilinen ama yüksek puanlı ({stats.avg_rating:.1f}/5, {stats.review_count} yorum) olduğu"
        ).replace(".", ",", 1)
        reasons.append((used["hidden"] * components["hidden"], text))

    if "proximity" in used and distance_m is not None and components["proximity"]:
        reasons.append((used["proximity"] * components["proximity"], f"{format_distance(distance_m)} uzakta olduğu"))

    if "context" in used and context_reason and components["context"]:
        reasons.append((used["context"] * components["context"], context_reason))

    reasons.sort(key=lambda r: -r[0])
    top = [text for _, text in reasons[:2]]
    if not top:
        if stats.review_count == 0:
            return "Henüz yorumu yok; ilk keşfeden sen olabilirsin."
        return "Bölgedeki diğer mekanlara göre genel uyumu iyi olduğu için."
    sentence = " ve ".join(top) + " için."
    return sentence[0].upper() + sentence[1:]


# ---------------------------------------------------------------- Kişisel skor

def score_places(
    stats: list[PlaceStats],
    *,
    user_weights: dict[str, float],
    ctx: Context,
    distances: dict[int, float] | None = None,
    mood: str | None = None,
    weights: dict[str, float] | None = None,
) -> list[ScoredPlace]:
    """Bölgedeki mekanları kişisel skora göre sıralar.

    distances: kullanıcı seçili bölgedeyse mekan -> metre; değilse None (yakınlık katılmaz).
    """
    hidden = hidden_scores(stats)
    effective = blend_mood(user_weights, mood)
    interests = interest_scores(effective, [s.tags for s in stats])
    results: list[ScoredPlace] = []
    for s, interest in zip(stats, interests, strict=True):
        dist = distances.get(s.place_id) if distances is not None else None
        ctx_value, ctx_reason = context_score(s.category, s.tags, ctx)
        components = {
            "interest": interest,
            "hidden": hidden[s.place_id],
            "proximity": proximity_score(dist),
            "context": ctx_value,
        }
        score, used = combine(components, weights)
        results.append(ScoredPlace(
            place_id=s.place_id,
            score=score,
            components=components,
            weights_used=used,
            explanation=explain(
                components, used, user_weights=effective, place_tags=s.tags,
                stats=s, distance_m=dist, context_reason=ctx_reason,
            ),
            badge=badge_for(s, hidden[s.place_id]),
            distance_m=dist,
        ))
    results.sort(key=lambda r: -r.score)
    return results


def badge_for(stats: PlaceStats, hidden: float | None) -> str | None:
    if stats.review_count == 0:
        return "Keşfedilmeyi bekliyor"
    if hidden is not None and hidden >= 0.5:
        return "Gizli mekan"
    return None


def rank_hidden(stats: list[PlaceStats]) -> list[tuple[int, float]]:
    """Gizli Mekanlar ekranı: yorumu olan mekanlar, gizli skora göre azalan sırada."""
    hidden = hidden_scores(stats)
    ranked = [(pid, v) for pid, v in hidden.items() if v is not None and v > 0]
    ranked.sort(key=lambda x: -x[1])
    return ranked
