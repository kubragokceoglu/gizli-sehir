"""Veritabanı modelleri (SQLAlchemy 2.0 tipli eşleme)."""
from datetime import UTC, datetime

from sqlalchemy import (
    Boolean,
    CheckConstraint,
    DateTime,
    Float,
    ForeignKey,
    Index,
    Integer,
    String,
    Text,
    UniqueConstraint,
)
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.core.database import Base


def utcnow() -> datetime:
    return datetime.now(UTC)


class Province(Base):
    __tablename__ = "provinces"

    id: Mapped[int] = mapped_column(primary_key=True)
    osm_id: Mapped[int] = mapped_column(Integer, unique=True)
    name: Mapped[str] = mapped_column(String(100))
    name_norm: Mapped[str] = mapped_column(String(100), index=True)
    lat: Mapped[float] = mapped_column(Float)
    lng: Mapped[float] = mapped_column(Float)
    min_lat: Mapped[float] = mapped_column(Float)
    min_lng: Mapped[float] = mapped_column(Float)
    max_lat: Mapped[float] = mapped_column(Float)
    max_lng: Mapped[float] = mapped_column(Float)

    districts: Mapped[list["District"]] = relationship(back_populates="province")


class District(Base):
    __tablename__ = "districts"

    id: Mapped[int] = mapped_column(primary_key=True)
    osm_id: Mapped[int] = mapped_column(Integer, unique=True)
    province_id: Mapped[int] = mapped_column(ForeignKey("provinces.id"), index=True)
    name: Mapped[str] = mapped_column(String(100))
    name_norm: Mapped[str] = mapped_column(String(100), index=True)
    lat: Mapped[float] = mapped_column(Float)
    lng: Mapped[float] = mapped_column(Float)
    min_lat: Mapped[float] = mapped_column(Float)
    min_lng: Mapped[float] = mapped_column(Float)
    max_lat: Mapped[float] = mapped_column(Float)
    max_lng: Mapped[float] = mapped_column(Float)
    # not_loaded / loading / loaded / failed
    load_status: Mapped[str] = mapped_column(String(20), default="not_loaded")
    loaded_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)

    province: Mapped[Province] = relationship(back_populates="districts")


class Tag(Base):
    __tablename__ = "tags"

    id: Mapped[int] = mapped_column(primary_key=True)
    slug: Mapped[str] = mapped_column(String(50), unique=True)
    name: Mapped[str] = mapped_column(String(60))


class User(Base):
    __tablename__ = "users"

    id: Mapped[int] = mapped_column(primary_key=True)
    name: Mapped[str] = mapped_column(String(80))
    email: Mapped[str] = mapped_column(String(200), unique=True, index=True)
    password_hash: Mapped[str] = mapped_column(String(255))
    role: Mapped[str] = mapped_column(String(10), default="user")  # user / admin
    home_district_id: Mapped[int | None] = mapped_column(ForeignKey("districts.id"), nullable=True)
    survey_done: Mapped[bool] = mapped_column(Boolean, default=False)
    is_demo: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)

    home_district: Mapped[District | None] = relationship()
    preferences: Mapped[list["UserPreference"]] = relationship(
        back_populates="user", cascade="all, delete-orphan", passive_deletes=True
    )
    refresh_tokens: Mapped[list["RefreshToken"]] = relationship(cascade="all, delete-orphan", passive_deletes=True)


class RefreshToken(Base):
    """Uzun ömürlü yenileme anahtarı. Yalnızca SHA-256 özeti saklanır; her kullanımda yenisiyle değiştirilir."""
    __tablename__ = "refresh_tokens"

    id: Mapped[int] = mapped_column(primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    token_hash: Mapped[str] = mapped_column(String(64), unique=True, index=True)
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)


class UserPreference(Base):
    __tablename__ = "user_preferences"

    user_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    tag_id: Mapped[int] = mapped_column(ForeignKey("tags.id"), primary_key=True)
    weight: Mapped[float] = mapped_column(Float)

    __table_args__ = (CheckConstraint("weight >= 0 AND weight <= 1", name="ck_pref_weight"),)

    user: Mapped[User] = relationship(back_populates="preferences")
    tag: Mapped[Tag] = relationship()


class Place(Base):
    __tablename__ = "places"

    id: Mapped[int] = mapped_column(primary_key=True)
    osm_type: Mapped[str | None] = mapped_column(String(10), nullable=True)
    osm_id: Mapped[int | None] = mapped_column(Integer, nullable=True)
    district_id: Mapped[int | None] = mapped_column(ForeignKey("districts.id"), nullable=True)
    name: Mapped[str] = mapped_column(String(200))
    name_norm: Mapped[str] = mapped_column(String(200), index=True)
    # cafe / museum / gallery / historic / culture
    category: Mapped[str] = mapped_column(String(20), index=True)
    description: Mapped[str | None] = mapped_column(Text, nullable=True)
    lat: Mapped[float] = mapped_column(Float)
    lng: Mapped[float] = mapped_column(Float)
    address: Mapped[str | None] = mapped_column(String(300), nullable=True)
    opening_hours: Mapped[str | None] = mapped_column(String(300), nullable=True)
    price_level: Mapped[int | None] = mapped_column(Integer, nullable=True)  # 1-3, bilinmiyorsa boş
    website: Mapped[str | None] = mapped_column(String(300), nullable=True)
    # pending / approved / rejected
    status: Mapped[str] = mapped_column(String(10), default="approved", index=True)
    source: Mapped[str] = mapped_column(String(10), default="osm")  # osm / user
    created_by: Mapped[int | None] = mapped_column(
        ForeignKey("users.id", ondelete="SET NULL"), nullable=True
    )
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)

    __table_args__ = (
        UniqueConstraint("osm_type", "osm_id", name="uq_place_osm"),
        Index("ix_places_lat_lng", "lat", "lng"),
        Index("ix_places_district", "district_id"),
    )

    district: Mapped[District | None] = relationship()
    tags: Mapped[list["PlaceTag"]] = relationship(
        back_populates="place", cascade="all, delete-orphan", passive_deletes=True
    )
    photos: Mapped[list["PlacePhoto"]] = relationship(
        back_populates="place", cascade="all, delete-orphan", passive_deletes=True
    )
    wiki: Mapped["PlaceWiki | None"] = relationship(cascade="all, delete-orphan", passive_deletes=True)


class PlaceTag(Base):
    __tablename__ = "place_tags"

    place_id: Mapped[int] = mapped_column(ForeignKey("places.id", ondelete="CASCADE"), primary_key=True)
    tag_id: Mapped[int] = mapped_column(ForeignKey("tags.id"), primary_key=True)
    source: Mapped[str] = mapped_column(String(10), default="osm")  # osm / csv / user / review

    place: Mapped[Place] = relationship(back_populates="tags")
    tag: Mapped[Tag] = relationship()


class PlacePhoto(Base):
    __tablename__ = "place_photos"

    id: Mapped[int] = mapped_column(primary_key=True)
    place_id: Mapped[int] = mapped_column(ForeignKey("places.id", ondelete="CASCADE"), index=True)
    file_path: Mapped[str] = mapped_column(String(300))
    uploaded_by: Mapped[int | None] = mapped_column(
        ForeignKey("users.id", ondelete="CASCADE"), nullable=True
    )
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)

    place: Mapped[Place] = relationship(back_populates="photos")


class PlaceWiki(Base):
    """Vikipedi özeti ve Wikimedia Commons fotoğrafı. Lisans gereği kaynak, yazar ve lisans da tutulur."""

    __tablename__ = "place_wiki"

    place_id: Mapped[int] = mapped_column(ForeignKey("places.id", ondelete="CASCADE"), primary_key=True)
    wikidata_id: Mapped[str] = mapped_column(String(20))
    summary: Mapped[str | None] = mapped_column(Text, nullable=True)
    summary_url: Mapped[str | None] = mapped_column(String(600), nullable=True)
    summary_license: Mapped[str | None] = mapped_column(String(60), nullable=True)
    image_path: Mapped[str | None] = mapped_column(String(300), nullable=True)
    image_page_url: Mapped[str | None] = mapped_column(String(900), nullable=True)
    image_author: Mapped[str | None] = mapped_column(String(200), nullable=True)
    image_license: Mapped[str | None] = mapped_column(String(60), nullable=True)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow, onupdate=utcnow)


class Review(Base):
    __tablename__ = "reviews"

    id: Mapped[int] = mapped_column(primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    place_id: Mapped[int] = mapped_column(ForeignKey("places.id", ondelete="CASCADE"), index=True)
    ambiance: Mapped[int] = mapped_column(Integer)
    price: Mapped[int] = mapped_column(Integer)
    quietness: Mapped[int] = mapped_column(Integer)
    service: Mapped[int] = mapped_column(Integer)
    comment: Mapped[str | None] = mapped_column(Text, nullable=True)
    is_demo: Mapped[bool] = mapped_column(Boolean, default=False, index=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)
    updated_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)

    __table_args__ = (
        UniqueConstraint("user_id", "place_id", name="uq_review_user_place"),
        CheckConstraint(
            "ambiance BETWEEN 1 AND 5 AND price BETWEEN 1 AND 5 "
            "AND quietness BETWEEN 1 AND 5 AND service BETWEEN 1 AND 5",
            name="ck_review_scores",
        ),
    )

    user: Mapped[User] = relationship()
    place: Mapped[Place] = relationship()

    @property
    def average(self) -> float:
        return (self.ambiance + self.price + self.quietness + self.service) / 4


class Favorite(Base):
    __tablename__ = "favorites"

    user_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), primary_key=True)
    place_id: Mapped[int] = mapped_column(ForeignKey("places.id", ondelete="CASCADE"), primary_key=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)

    place: Mapped[Place] = relationship()


class CheckIn(Base):
    """Ziyaret kaydı. Kullanıcının konumu SAKLANMAZ; yalnızca mekan ve zaman tutulur."""

    __tablename__ = "checkins"

    id: Mapped[int] = mapped_column(primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    place_id: Mapped[int] = mapped_column(ForeignKey("places.id", ondelete="CASCADE"), index=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utcnow)

    place: Mapped[Place] = relationship()
