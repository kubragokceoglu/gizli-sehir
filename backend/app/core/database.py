"""SQLAlchemy bağlantısı. SQLite kullanıyoruz; URL değiştirilerek PostgreSQL'e geçilebilir."""
from collections.abc import Iterator

from sqlalchemy import create_engine, event
from sqlalchemy.orm import DeclarativeBase, Session, sessionmaker

from app.core.config import BACKEND_DIR, settings


def _normalize_sqlite_url(url: str) -> str:
    prefix = "sqlite:///./"
    if url.startswith(prefix):
        return f"sqlite:///{BACKEND_DIR / url[len(prefix):]}"
    return url


class Base(DeclarativeBase):
    pass


def make_engine(url: str):
    url = _normalize_sqlite_url(url)
    connect_args = {"check_same_thread": False, "timeout": 30} if url.startswith("sqlite") else {}
    eng = create_engine(url, connect_args=connect_args)
    if url.startswith("sqlite"):
        @event.listens_for(eng, "connect")
        def _sqlite_pragmas(dbapi_conn, _record):
            cur = dbapi_conn.cursor()
            cur.execute("PRAGMA foreign_keys=ON")
            cur.execute("PRAGMA journal_mode=WAL")
            cur.close()
    return eng


engine = make_engine(settings.database_url)
SessionLocal = sessionmaker(bind=engine, autoflush=False, expire_on_commit=False)


def get_db() -> Iterator[Session]:
    db = SessionLocal()
    try:
        yield db
    finally:
        db.close()


def init_db() -> None:
    import app.models  # noqa: F401  modelleri kaydet

    Base.metadata.create_all(engine)
