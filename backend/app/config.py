"""Configuration loader for Thraitha AI Backend."""

from dataclasses import dataclass
import os
from pathlib import Path


def _load_dotenv(env_path: Path) -> None:
    """Load simple KEY=VALUE lines from .env without overriding existing env vars."""
    if not env_path.exists():
        return
    for raw_line in env_path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, val = line.split("=", 1)
        key = key.strip()
        val = val.strip().strip('"').strip("'")
        if key and key not in os.environ and val and val != "your_gemini_api_key_here":
            os.environ[key] = val


BASE_DIR = Path(__file__).resolve().parent.parent
_load_dotenv(BASE_DIR / ".env")


@dataclass(frozen=True)
class Settings:
    """Runtime settings for indexing, search, and Gemini generation."""

    gemini_api_key: str
    granthalu_dir: Path
    db_path: Path
    gemini_model: str
    embedding_model: str

    @property
    def has_gemini_key(self) -> bool:
        return bool(self.gemini_api_key and self.gemini_api_key != "your_gemini_api_key_here")


def get_settings() -> Settings:
    """Return current application settings from environment."""
    _load_dotenv(BASE_DIR / ".env")
    raw_db = Path(os.environ.get("DB_PATH", "data/granthalu.db"))
    db_path = raw_db if raw_db.is_absolute() else (BASE_DIR / raw_db)
    return Settings(
        gemini_api_key=os.environ.get("GEMINI_API_KEY", "").strip(),
        granthalu_dir=Path(os.environ.get("GRANTHALU_DIR", r"D:\granthalu")),
        db_path=db_path,
        gemini_model=os.environ.get("GEMINI_MODEL", "gemini-3.8-flash").strip(),
        embedding_model=os.environ.get("EMBEDDING_MODEL", "gemini-embedding-001").strip(),
    )
