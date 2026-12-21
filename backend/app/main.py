"""Gizli Şehir API. Çalıştırma: .venv/bin/uvicorn app.main:app --reload --host 0.0.0.0 --port 8000"""
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from fastapi.staticfiles import StaticFiles
from sqlalchemy import update

from app.core.config import media_path
from app.core.database import SessionLocal, init_db
from app.models import District
from app.routers import admin, auth, geo, me, places, recommendations, reviews
from app.services.tags import ensure_tags

logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s: %(message)s")

FIELD_NAMES = {
    "email": "e-posta", "password": "parola", "name": "ad", "lat": "enlem", "lng": "boylam",
    "comment": "yorum", "ambiance": "ortam puanı", "price": "fiyat puanı", "quietness": "sessizlik puanı",
    "service": "hizmet puanı", "duration_hours": "süre", "category": "kategori", "q": "arama",
}


@asynccontextmanager
async def lifespan(_: FastAPI):
    init_db()
    with SessionLocal() as db:
        ensure_tags(db)
        # Sunucu kapanırken yarıda kalan yüklemeler tekrar denenebilsin
        db.execute(update(District).where(District.load_status == "loading").values(load_status="not_loaded"))
        db.commit()
    yield


app = FastAPI(title="Gizli Şehir API", version="1.0.0", lifespan=lifespan)


@app.exception_handler(RequestValidationError)
async def turkish_validation(_: Request, exc: RequestValidationError) -> JSONResponse:
    """Doğrulama hatalarını tek satırlık Türkçe mesaja çevirir."""
    messages = []
    for err in exc.errors():
        field = str(err["loc"][-1]) if err.get("loc") else ""
        label = FIELD_NAMES.get(field, field)
        kind = err.get("type", "")
        ctx = err.get("ctx") or {}
        if kind == "missing":
            messages.append(f"{label} zorunludur")
        elif kind == "string_too_short":
            messages.append(f"{label} en az {ctx.get('min_length')} karakter olmalı")
        elif kind == "string_too_long":
            messages.append(f"{label} en fazla {ctx.get('max_length')} karakter olabilir")
        elif kind in ("greater_than_equal", "greater_than", "less_than_equal", "less_than"):
            messages.append(f"{label} izin verilen aralıkta değil")
        elif kind == "value_error" and field == "email":
            messages.append("Geçerli bir e-posta adresi girin")
        elif kind == "value_error":
            messages.append(str(err.get("msg", "")).removeprefix("Value error, "))
        else:
            messages.append(f"{label} geçersiz")
    return JSONResponse(status_code=422, content={"detail": "; ".join(messages) or "Geçersiz istek."})


for r in (auth.router, me.router, geo.router, places.router, reviews.router, recommendations.router, admin.router):
    app.include_router(r)

app.mount("/media", StaticFiles(directory=media_path()), name="media")


@app.get("/health", summary="Sunucu çalışıyor mu?", tags=["Sistem"])
def health() -> dict:
    return {"status": "ok", "message": "Gizli Şehir API çalışıyor"}
