"""API istek/yanıt şemaları (Pydantic). Hata mesajları Türkçe."""
from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, EmailStr, Field, field_validator

Category = Literal["cafe", "museum", "gallery", "historic", "culture"]


class ORM(BaseModel):
    model_config = ConfigDict(from_attributes=True)


# ------------------------------------------------------------------ Auth / kullanıcı

class RegisterIn(BaseModel):
    name: str = Field(min_length=2, max_length=80)
    email: EmailStr
    password: str = Field(min_length=8, max_length=128)

    @field_validator("name")
    @classmethod
    def strip_name(cls, v: str) -> str:
        v = v.strip()
        if len(v) < 2:
            raise ValueError("Ad en az 2 karakter olmalı.")
        return v

    @field_validator("password")
    @classmethod
    def strong_enough(cls, v: str) -> str:
        if v.isdigit() or v.isalpha():
            raise ValueError("Parola hem harf hem rakam içermeli.")
        return v


class LoginIn(BaseModel):
    email: EmailStr
    password: str


class TokenOut(BaseModel):
    access_token: str
    refresh_token: str
    token_type: str = "bearer"
    expires_in: int
    user: "UserOut"


class RefreshIn(BaseModel):
    refresh_token: str = Field(min_length=20, max_length=200)


class DistrictRef(ORM):
    id: int
    name: str
    province_id: int
    province_name: str


class UserOut(ORM):
    id: int
    name: str
    email: str
    role: str
    survey_done: bool
    home_district: DistrictRef | None = None
    created_at: datetime


class PreferenceOut(BaseModel):
    slug: str
    name: str
    weight: float


class ProfileOut(BaseModel):
    user: UserOut
    preferences: list[PreferenceOut]
    favorite_count: int
    checkin_count: int
    review_count: int


class SurveyIn(BaseModel):
    interests: list[str] = Field(default_factory=list, max_length=10)
    place_types: list[Category] = Field(default_factory=list)
    atmosphere: Literal["quiet", "lively", "nature"] | None = None
    budget: Literal["low", "medium", "high"] | None = None
    home_district_id: int | None = None


class PreferencesIn(BaseModel):
    weights: dict[str, float]


class HomeDistrictIn(BaseModel):
    home_district_id: int | None


# ------------------------------------------------------------------ Coğrafya

class ProvinceOut(ORM):
    id: int
    name: str
    lat: float
    lng: float
    min_lat: float
    min_lng: float
    max_lat: float
    max_lng: float
    loaded_district_count: int = 0
    district_count: int = 0


class DistrictOut(ORM):
    id: int
    province_id: int
    name: str
    lat: float
    lng: float
    min_lat: float
    min_lng: float
    max_lat: float
    max_lng: float
    load_status: str
    loaded_at: datetime | None = None


class GeoSearchItem(BaseModel):
    kind: Literal["province", "district"]
    province_id: int
    province_name: str
    district_id: int | None = None
    district_name: str | None = None


class LocateOut(BaseModel):
    in_turkey: bool
    province: ProvinceOut | None
    district: DistrictOut | None
    message: str | None = None


# ------------------------------------------------------------------ Mekan

class TagOut(ORM):
    id: int
    slug: str
    name: str


class Ratings(BaseModel):
    count: int
    average: float | None
    ambiance: float | None
    price: float | None
    quietness: float | None
    service: float | None


class PlaceSummary(BaseModel):
    id: int
    name: str
    category: Category
    lat: float
    lng: float
    district_id: int | None
    tags: list[str]
    inferred_tags: list[str] = Field(default_factory=list)  # tags içinden tahmine dayalı olanlar
    rating: float | None
    review_count: int
    price_level: int | None
    distance_m: float | None = None
    badge: str | None = None
    status: str = "approved"
    photo_url: str | None = None


class PlacePage(BaseModel):
    items: list[PlaceSummary]
    total: int
    truncated: bool
    district_status: str | None = None


class PhotoOut(BaseModel):
    id: int
    url: str
    uploaded_by: int | None
    is_mine: bool = False


class WikiOut(BaseModel):
    """Vikipedi özeti ve Commons fotoğrafı; arayüzde kaynak ve lisansla birlikte gösterilir."""
    summary: str | None
    summary_url: str | None
    summary_license: str | None
    image_url: str | None
    image_page_url: str | None
    image_author: str | None
    image_license: str | None


class ReviewOut(BaseModel):
    id: int
    user_id: int
    user_name: str
    place_id: int
    ambiance: int
    price: int
    quietness: int
    service: int
    average: float
    comment: str | None
    is_demo: bool
    visited: bool
    created_at: datetime
    updated_at: datetime | None


class PlaceDetail(BaseModel):
    id: int
    name: str
    category: Category
    category_name: str
    description: str | None
    lat: float
    lng: float
    address: str | None
    opening_hours: str | None
    price_level: int | None
    website: str | None
    district_id: int | None
    district_name: str | None
    province_name: str | None
    status: str
    source: str
    tags: list[TagOut]
    derived_tags: list[str]
    inferred_tags: list[str] = Field(default_factory=list)
    ratings: Ratings
    hidden_score: float | None
    badge: str | None
    photos: list[PhotoOut]
    wiki: WikiOut | None = None
    reviews: list[ReviewOut]
    is_favorite: bool
    my_review_id: int | None
    visited_by_me: bool


class PlaceCreate(BaseModel):
    name: str = Field(min_length=2, max_length=200)
    category: Category
    lat: float = Field(ge=-90, le=90)
    lng: float = Field(ge=-180, le=180)
    description: str | None = Field(default=None, max_length=1000)
    address: str | None = Field(default=None, max_length=300)
    tag_slugs: list[str] = Field(default_factory=list, max_length=10)


class SimilarPlace(BaseModel):
    id: int
    name: str
    distance_m: float
    status: str


# ------------------------------------------------------------------ Yorum / check-in

class ReviewIn(BaseModel):
    ambiance: int = Field(ge=1, le=5)
    price: int = Field(ge=1, le=5)
    quietness: int = Field(ge=1, le=5)
    service: int = Field(ge=1, le=5)
    comment: str | None = Field(default=None, max_length=1000)


class CheckInIn(BaseModel):
    lat: float
    lng: float


class CheckInOut(BaseModel):
    id: int
    place_id: int
    place_name: str
    category: str
    created_at: datetime
    distance_m: float | None = None


# ------------------------------------------------------------------ Öneri / rota

class Recommendation(BaseModel):
    place: PlaceSummary
    score: float
    components: dict[str, float | None]
    weights_used: dict[str, float]
    explanation: str


class RecommendationPage(BaseModel):
    items: list[Recommendation]
    weather: dict | None
    used_location: bool
    message: str | None = None


class RouteIn(BaseModel):
    district_id: int | None = None
    province_id: int | None = None
    stop_count: int = Field(default=10, ge=3, le=10)
    start_lat: float
    start_lng: float
    tag_slugs: list[str] = Field(default_factory=list)
    categories: list[Category] = Field(default_factory=list)


class RouteStopOut(BaseModel):
    order: int
    place: PlaceSummary
    walk_m: float
    walk_min: float
    visit_min: int
    arrive_at_min: float
    matched_tags: list[str] = Field(default_factory=list)
    missing_tags: list[str] = Field(default_factory=list)
    inferred_tags: list[str] = Field(default_factory=list)  # matched_tags içinden tahmine dayalı olanlar


class RouteOut(BaseModel):
    stops: list[RouteStopOut]
    total_walk_m: float
    total_min: float
    stop_count: int
    note: str


# ------------------------------------------------------------------ Admin

class StatusIn(BaseModel):
    status: Literal["approved", "rejected"]


class DistrictStat(BaseModel):
    district_id: int
    district_name: str
    load_status: str
    places: int
    pending: int
    reviews: int
    users: int


class ProvinceStat(BaseModel):
    province_id: int
    province_name: str
    places: int
    pending: int
    reviews: int
    users: int
    districts: list[DistrictStat]


class AdminOverview(BaseModel):
    users: int
    places: int
    pending_places: int
    reviews: int
    demo_reviews: int
    loaded_districts: int


TokenOut.model_rebuild()
