"""Yönetici hesabı oluşturur ya da var olan kullanıcıyı yönetici yapar.

Çalıştırma: .venv/bin/python -m scripts.create_admin --email yonetici@example.com --name Yönetici
Parola terminalde sorulur (koda veya komut geçmişine yazılmaz).
"""
import argparse
import getpass

from pydantic import EmailStr, TypeAdapter, ValidationError
from sqlalchemy import select

from app.core.database import SessionLocal, init_db
from app.core.security import hash_password
from app.models import User


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--email", required=True)
    parser.add_argument("--name", default="Yönetici")
    parser.add_argument("--password", help="Verilmezse sorulur")
    args = parser.parse_args()
    init_db()
    try:  # API'nin giriş ekranıyla aynı kural: geçersiz adresle oluşturulan hesap giriş yapamaz
        email = TypeAdapter(EmailStr).validate_python(args.email).lower()
    except ValidationError:
        raise SystemExit("Geçerli bir e-posta adresi girin (ör. yonetici@example.com; .local gibi özel uzantılar kabul edilmez).")
    with SessionLocal() as db:
        user = db.scalar(select(User).where(User.email == email))
        if user is None:
            password = args.password or getpass.getpass("Parola (en az 8 karakter): ")
            if len(password) < 8:
                raise SystemExit("Parola en az 8 karakter olmalı.")
            user = User(name=args.name, email=email, password_hash=hash_password(password), role="admin", survey_done=True)
            db.add(user)
            print(f"Yönetici oluşturuldu: {email}")
        else:
            user.role = "admin"
            print(f"Kullanıcı yönetici yapıldı: {email}")
        db.commit()


if __name__ == "__main__":
    main()
