"""Öneri motoru skor testleri (saf fonksiyonlar)."""
import math

import pytest

from app.services.recommender import (
    Context,
    PlaceStats,
    blend_mood,
    combine,
    context_score,
    explain,
    format_distance,
    hidden_scores,
    interest_score,
    interest_scores,
    proximity_score,
    rank_hidden,
    score_places,
)


def ps(pid, n, avg, tags=(), cat="cafe"):
    return PlaceStats(place_id=pid, category=cat, lat=39.9, lng=32.85, tags=set(tags), review_count=n, avg_rating=avg)


def test_hidden_score_formula_matches_definition():
    stats = [ps(1, 6, 4.4), ps(2, 120, 4.0)]
    raw1 = ((4.4 - 1) / 4) * (1 - math.log1p(6) / math.log1p(120)) * (6 / 11)
    raw2 = ((4.0 - 1) / 4) * (1 - 1.0) * (120 / 125)  # en popüler: popülerlik 1 -> 0
    result = hidden_scores(stats)
    assert raw2 == 0
    assert result[1] == pytest.approx(raw1 / raw1)  # normalize: en yüksek 1
    assert result[2] == 0


def test_hidden_score_is_normalized_between_zero_and_one():
    stats = [ps(i, n, a) for i, (n, a) in enumerate([(1, 5), (3, 4.5), (10, 3.0), (40, 4.8), (2, 1.0)])]
    values = [v for v in hidden_scores(stats).values() if v is not None]
    assert max(values) == pytest.approx(1.0)
    assert all(0 <= v <= 1 for v in values)


def test_place_without_reviews_is_not_hidden():
    result = hidden_scores([ps(1, 0, None), ps(2, 3, 4.5)])
    assert result[1] is None
    # Yorumsuz mekan (1) sıralamaya girmez; en popüler mekan (3) tanım gereği 0 alır
    assert [pid for pid, _ in rank_hidden([ps(1, 0, None), ps(2, 3, 4.5), ps(3, 30, 4.0)])] == [2]


def test_no_division_by_zero_when_region_empty_or_single():
    assert hidden_scores([]) == {}
    # Tek mekan: kendisi en popüler olduğu için skoru 0, ama hata yok
    assert hidden_scores([ps(1, 4, 5.0)]) == {1: 0.0}
    # Hiç yorum yok
    assert hidden_scores([ps(1, 0, None), ps(2, 0, None)]) == {1: None, 2: None}


def test_confidence_prevents_single_review_from_dominating():
    stats = [ps(1, 1, 5.0), ps(2, 8, 4.7), ps(3, 60, 4.0)]
    h = hidden_scores(stats)
    assert h[2] > h[1]


def test_interest_cosine_similarity():
    assert interest_score({}, {"sessiz"}) is None
    assert interest_score({"sessiz": 1.0}, set()) == 0.0
    assert interest_score({"sessiz": 1.0}, {"sessiz"}) == pytest.approx(1.0)
    assert interest_score({"sessiz": 1.0, "tarihi": 1.0}, {"sessiz"}) == pytest.approx(1 / math.sqrt(2))
    assert interest_score({"sessiz": 1.0}, {"tarihi"}) == pytest.approx(0.0)


def test_batch_interest_matches_single():
    user = {"sessiz": 1.0, "tarihi": 0.5, "kitap": 0.2}
    sets = [set(), {"sessiz"}, {"tarihi", "sanat"}, {"kitap", "sessiz", "tarihi"}]
    assert interest_scores(user, sets) == pytest.approx([interest_score(user, t) for t in sets])
    assert interest_scores({}, sets) == [None] * 4


def test_proximity():
    assert proximity_score(None) is None
    assert proximity_score(0) == 1.0
    assert proximity_score(2500) == pytest.approx(0.5)
    assert proximity_score(10_000) == 0.0


def test_combine_redistributes_missing_weights():
    score, used = combine({"interest": 1.0, "hidden": None, "proximity": None, "context": 0.0})
    assert sum(used.values()) == pytest.approx(1.0)
    assert used["interest"] == pytest.approx(0.45 / 0.60)
    assert used["context"] == pytest.approx(0.15 / 0.60)
    assert score == pytest.approx(0.75)
    assert combine({"interest": None, "hidden": None, "proximity": None, "context": None}) == (0.0, {})


def test_context_uses_weather_only_when_available():
    sunny = Context(hour=12, weather={"temperature": 22, "is_wet": False})
    rainy = Context(hour=12, weather={"temperature": 12, "is_wet": True})
    assert context_score("historic", {"acik-hava"}, rainy)[0] < context_score("museum", set(), rainy)[0]
    assert context_score("historic", {"acik-hava"}, sunny)[0] > context_score("historic", {"acik-hava"}, rainy)[0]
    value, _ = context_score("museum", set(), Context(hour=12))
    assert value == 1.0
    assert context_score("museum", set(), Context(hour=22))[0] < value


def test_mood_blending():
    assert blend_mood({"tarihi": 1.0}, None) == {"tarihi": 1.0}
    mixed = blend_mood({"tarihi": 1.0}, "focus")
    assert mixed["sessiz"] == pytest.approx(0.5) and mixed["tarihi"] == pytest.approx(0.5)
    assert blend_mood({}, "inspire") == {"sanat": 1.0, "tarihi": 1.0}


def test_explanation_uses_real_components():
    stats = ps(1, 3, 4.6, tags={"sessiz"})
    comps = {"interest": 1.0, "hidden": None, "proximity": 0.92, "context": 0.5}
    _, used = combine(comps)
    text = explain(comps, used, user_weights={"sessiz": 1.0}, place_tags={"sessiz"}, stats=stats,
                   distance_m=400, context_reason=None)
    assert text == "Sessiz yerleri sevdiğin ve 400 m uzakta olduğu için."


def test_format_distance():
    assert format_distance(380) == "400 m"
    assert format_distance(1234) == "1,2 km"


def test_score_places_ranks_matching_place_first_and_skips_proximity_when_outside():
    stats = [ps(1, 2, 4.5, {"sessiz"}), ps(2, 2, 4.5, {"tarihi"}, cat="museum")]
    ranked = score_places(stats, user_weights={"sessiz": 1.0}, ctx=Context(hour=12), distances=None)
    assert ranked[0].place_id == 1
    assert ranked[0].components["proximity"] is None
    assert "proximity" not in ranked[0].weights_used
    assert sum(ranked[0].weights_used.values()) == pytest.approx(1.0)


def test_unreviewed_place_badge():
    ranked = score_places([ps(1, 0, None)], user_weights={}, ctx=Context(hour=12))
    assert ranked[0].badge == "Keşfedilmeyi bekliyor"
    assert ranked[0].components["hidden"] is None
