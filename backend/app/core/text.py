"""Türkçe metin normalizasyonu: "İstanbul", "istanbul", "ISTANBUL" ve "cankaya"/"Çankaya" eşleşsin."""
import re

_TR_MAP = str.maketrans({
    "İ": "i", "I": "i", "ı": "i",
    "Ç": "c", "ç": "c",
    "Ğ": "g", "ğ": "g",
    "Ö": "o", "ö": "o",
    "Ş": "s", "ş": "s",
    "Ü": "u", "ü": "u",
    "Â": "a", "â": "a", "Î": "i", "î": "i", "Û": "u", "û": "u",
})


def normalize(text: str | None) -> str:
    """Aksanları kaldırır, küçük harfe çevirir, fazla boşlukları siler."""
    if not text:
        return ""
    text = text.translate(_TR_MAP).lower()
    text = re.sub(r"[^a-z0-9]+", " ", text)
    return text.strip()
