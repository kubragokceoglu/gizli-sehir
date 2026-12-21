"""Parola hash'leme (Argon2id) ve JWT üretimi/doğrulaması.

Parola şifrelenmez, hash'lenir: tek yönlüdür, geri çözülemez. Girişte gelen parola
aynı yöntemle hash'lenip saklanan hash ile karşılaştırılır.
"""
import hashlib
import secrets
from datetime import UTC, datetime, timedelta

import jwt
from pwdlib import PasswordHash
from pwdlib.hashers.argon2 import Argon2Hasher

from app.core.config import settings

_hasher = PasswordHash((Argon2Hasher(),))
ALGORITHM = "HS256"


def hash_password(password: str) -> str:
    return _hasher.hash(password)


def verify_password(password: str, password_hash: str) -> bool:
    try:
        return _hasher.verify(password, password_hash)
    except Exception:
        return False


def create_access_token(user_id: int, role: str) -> tuple[str, int]:
    expires_in = settings.access_token_minutes * 60
    now = datetime.now(UTC)
    payload = {
        "sub": str(user_id),
        "role": role,
        "iat": now,
        "exp": now + timedelta(seconds=expires_in),
    }
    return jwt.encode(payload, settings.secret_key, algorithm=ALGORITHM), expires_in


def decode_access_token(token: str) -> int | None:
    try:
        payload = jwt.decode(token, settings.secret_key, algorithms=[ALGORITHM])
        return int(payload["sub"])
    except (jwt.PyJWTError, KeyError, ValueError):
        return None


def new_refresh_token() -> tuple[str, str, datetime]:
    """(telefona verilecek anahtar, veritabanına yazılacak özeti, bitiş zamanı)."""
    token = secrets.token_urlsafe(48)
    return token, hash_refresh_token(token), datetime.now(UTC) + timedelta(days=settings.refresh_token_days)


def hash_refresh_token(token: str) -> str:
    # Rastgele 384 bitlik anahtar: yavaş hash (Argon2) gerekmez, SHA-256 yeterli ve aramaya uygun
    return hashlib.sha256(token.encode()).hexdigest()
