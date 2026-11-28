"""Export compact 99-book SQLite database gzipped into android/app/src/main/assets/granthalu.db.gz."""

import gzip
from pathlib import Path
import shutil
import sqlite3
import tempfile

from .config import get_settings


def export_android_db(src_db: Path, out_gz: Path) -> tuple[int, int, int]:
    """Create a slim SQLite DB (books + chunks only) and write gzipped asset for Android."""
    if not src_db.exists():
        raise FileNotFoundError(f"Source database not found: {src_db}")

    out_gz.parent.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory() as tmpdir:
        tmp_db = Path(tmpdir) / "granthalu_lite.db"
        sconn = sqlite3.connect(src_db)
        dconn = sqlite3.connect(tmp_db)
        try:
            dconn.executescript(
                """
                CREATE TABLE books (
                    id INTEGER PRIMARY KEY,
                    book_number INTEGER,
                    title_te TEXT NOT NULL,
                    filename TEXT NOT NULL UNIQUE,
                    total_chunks INTEGER NOT NULL,
                    total_chars INTEGER NOT NULL,
                    source_type TEXT NOT NULL
                );
                CREATE TABLE chunks (
                    id INTEGER PRIMARY KEY,
                    book_id INTEGER NOT NULL,
                    chunk_index INTEGER NOT NULL,
                    heading TEXT NOT NULL,
                    page_label TEXT NOT NULL,
                    content TEXT NOT NULL
                );
                CREATE INDEX idx_chunks_book_idx ON chunks(book_id, chunk_index);
                """
            )
            books_rows = sconn.execute(
                "SELECT id, book_number, title_te, filename, total_chunks, total_chars, source_type FROM books ORDER BY id"
            ).fetchall()
            chunks_rows = sconn.execute(
                "SELECT id, book_id, chunk_index, heading, page_label, content FROM chunks ORDER BY id"
            ).fetchall()
            dconn.executemany("INSERT INTO books VALUES (?, ?, ?, ?, ?, ?, ?)", books_rows)
            dconn.executemany("INSERT INTO chunks VALUES (?, ?, ?, ?, ?, ?)", chunks_rows)
            dconn.commit()
            dconn.execute("VACUUM")
        finally:
            dconn.close()
            sconn.close()

        with open(tmp_db, "rb") as f_in, gzip.open(out_gz, "wb", compresslevel=9) as f_out:
            shutil.copyfileobj(f_in, f_out)

        return len(books_rows), len(chunks_rows), out_gz.stat().st_size


if __name__ == "__main__":
    settings = get_settings()
    project_root = Path(__file__).resolve().parent.parent.parent
    target_gz = project_root / "android" / "app" / "src" / "main" / "assets" / "granthalu.db.gz"
    b_cnt, c_cnt, gz_bytes = export_android_db(settings.db_path, target_gz)
    print(f"Exported {b_cnt} books, {c_cnt} chunks -> {target_gz} ({gz_bytes / (1024 * 1024):.2f} MB)")
