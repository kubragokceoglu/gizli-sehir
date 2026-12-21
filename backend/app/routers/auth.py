"""Kayıt, giriş, oturum yenileme ve çıkış.

Erişim anahtarı (JWT) kısa ömürlüdür (60 dk). Telefon süresi dolunca yenileme anahtarıyla
yeni bir çift alır; yenileme anahtarı her kullanımda değiştirilir (rotation), çıkışta silinir.
"""
from datetime import UTC, datetime

from fastapi import APIRouter, HTTPException, status
from sqlalchemy import delete, select
from sqlalchemy.orm import Session

from app.core.deps import DbSession
from app.core.security import (
    create_access_token,
    hash_password,
    hash_refresh_token,
    new_refresh_token,
    verify_password,
)
from app.models import RefreshToken, User
from app.schemas import LoginIn, RefreshIn, RegisterIn, TokenOut
from app.services.serializers import user_out

router = APIRouter(prefix="/auth", tags=["Üyelik"])

SESSION_EXPIRED = "Oturum süresi doldu, lütfen tekrar giriş yapın."


def _token_for(db: Session, user: User) -> TokenOut:
    access, expires = create_access_token(user.id, user.role)
    refresh, refresh_hash, refresh_expires = new_refresh_token()
    # Süresi dolmuş eski anahtarları temizle (tablo şişmesin)
    db.execute(delete(RefreshToken).where(
        RefreshToken.user_id == user.id, RefreshToken.expires_at < datetime.now(UTC)
    ))
    db.add(RefreshToken(user_id=user.id, token_hash=refresh_hash, expires_at=refresh_expires))
    db.commit()
    return TokenOut(access_token=access, refresh_token=refresh, expires_in=expires, user=user_out(user))


@router.post("/register", summary="Yeni hesap oluşturur, JWT döner", response_model=TokenOut, status_code=201)
def register(body: RegisterIn, db: DbSession) -> TokenOut:
    email = body.email.lower()
    if db.scalar(select(User).where(User.email == email)):
        raise HTTPException(status.HTTP_409_CONFLICT, "Bu e-posta adresiyle zaten bir hesap var.")
    user = User(name=body.name, email=email, password_hash=hash_password(body.password), role="user")
    db.add(user)
    db.commit()
    db.refresh(user)
    return _token_for(db, user)


@router.post("/login", summary="E-posta ve parola ile giriş, JWT döner", response_model=TokenOut)
def login(body: LoginIn, db: DbSession) -> TokenOut:
    user = db.scalar(select(User).where(User.email == body.email.lower()))
    # Aynı hata mesajı: hangi e-postanın kayıtlı olduğu dışarı sızmasın
    if user is None or not verify_password(body.password, user.password_hash):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "E-posta veya parola hatalı.")
    return _token_for(db, user)


@router.post("/refresh", summary="Yenileme anahtarıyla yeni erişim + yenileme anahtarı döner", response_model=TokenOut)
def refresh(body: RefreshIn, db: DbSession) -> TokenOut:
    row = db.scalar(select(RefreshToken).where(RefreshToken.token_hash == hash_refresh_token(body.refresh_token)))
    if row is None:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, SESSION_EXPIRED)
    expires_at = row.expires_at if row.expires_at.tzinfo else row.expires_at.replace(tzinfo=UTC)
    user = db.get(User, row.user_id)
    db.delete(row)  # tek kullanımlık: çalınan eski anahtar bir daha işe yaramaz
    db.commit()
    if expires_at < datetime.now(UTC) or user is None:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, SESSION_EXPIRED)
    return _token_for(db, user)


@router.post("/logout", summary="Yenileme anahtarını geçersiz kılar", status_code=204)
def logout(body: RefreshIn, db: DbSession) -> None:
    db.execute(delete(RefreshToken).where(RefreshToken.token_hash == hash_refresh_token(body.refresh_token)))
    db.commit()
