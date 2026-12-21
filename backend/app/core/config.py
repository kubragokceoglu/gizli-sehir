"""Uygulama ayarları. Değerler .env dosyasından okunur; gizli anahtar koda yazılmaz."""
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

BACKEND_DIR = Path(__file__).resolve().parents[2]


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=BACKEND_DIR / ".env", extra="ignore")

    secret_key: str = "test-only-secret-change-me"
    access_token_minutes: int = 60
    refresh_token_days: int = 30
    database_url: str = f"sqlite:///{BACKEND_DIR / 'gizlisehir.db'}"
    media_dir: str = str(BACKEND_DIR / "media")
    overpass_url: str = "https://overpass-api.de/api/interpreter"
    open_meteo_url: str = "https://api.open-meteo.com/v1/forecast"

    # Fotoğraf sınırları
    max_photo_bytes: int = 5 * 1024 * 1024
    allowed_photo_formats: tuple[str, ...] = ("JPEG", "PNG", "WEBP")

    # Varsayılan bölge
    default_province: str = "Ankara"
    default_district: str = "Çankaya"

    # Check-in için en fazla uzaklık (metre)
    checkin_max_distance_m: float = 150.0

    # Bir istekte dönen en fazla mekan sayısı
    max_places_per_request: int = 500


settings = Settings()


def media_path() -> Path:
    path = Path(settings.media_dir)
    if not path.is_absolute():
        path = BACKEND_DIR / path
    path.mkdir(parents=True, exist_ok=True)
    return path
