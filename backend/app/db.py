"""SQLite + FTS5 trigram database layer for Telugu books and vector embeddings."""

from contextlib import closing, contextmanager
from pathlib import Path
import sqlite3
from typing import Iterator

from .text_processing import ChunkRecord


SCHEMA_SQL = """
PRAGMA journal_mode = WAL;
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS books (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    book_number INTEGER,
    title_te TEXT NOT NULL,
    filename TEXT NOT NULL UNIQUE,
    total_chunks INTEGER NOT NULL DEFAULT 0,
    total_chars INTEGER NOT NULL DEFAULT 0,
    source_type TEXT NOT NULL DEFAULT 'txt',
    created_at TEXT NOT NULL DEFAULT (datetime('now'))
);

CREATE TABLE IF NOT EXISTS chunks (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    book_id INTEGER NOT NULL REFERENCES books(id) ON DELETE CASCADE,
    chunk_index INTEGER NOT NULL,
    heading TEXT NOT NULL DEFAULT '',
    page_label TEXT NOT NULL DEFAULT '',
    content TEXT NOT NULL,
    UNIQUE(book_id, chunk_index)
);

CREATE INDEX IF NOT EXISTS idx_chunks_book_idx ON chunks(book_id, chunk_index);

CREATE VIRTUAL TABLE IF NOT EXISTS chunks_fts USING fts5(
    content,
    heading,
    book_title,
    tokenize='trigram'
);

CREATE TABLE IF NOT EXISTS chunk_embeddings (
    chunk_id INTEGER PRIMARY KEY REFERENCES chunks(id) ON DELETE CASCADE,
    model TEXT NOT NULL,
    vector BLOB NOT NULL
);
"""


def init_db(db_path: Path) -> None:
    """Create database directories and schema if missing."""
    db_path.parent.mkdir(parents=True, exist_ok=True)
    with closing(sqlite3.connect(db_path)) as conn:
        conn.executescript(SCHEMA_SQL)
        conn.commit()


@contextmanager
def get_conn(db_path: Path) -> Iterator[sqlite3.Connection]:
    """Yield a sqlite3 connection with Row factory and FK enforcement."""
    conn = sqlite3.connect(db_path)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys = ON;")
    try:
        yield conn
    finally:
        conn.close()


def upsert_book_with_chunks(
    conn: sqlite3.Connection,
    *,
    book_number: int | None,
    title_te: str,
    filename: str,
    source_type: str,
    chunks: list[ChunkRecord],
    total_chars: int,
) -> int:
    """Insert or replace a book and all of its chunks + FTS5 entries atomically."""
    existing = conn.execute("SELECT id FROM books WHERE filename = ?", (filename,)).fetchone()
    if existing:
        book_id = int(existing["id"])
        old_chunk_ids = [
            int(r["id"]) for r in conn.execute("SELECT id FROM chunks WHERE book_id = ?", (book_id,))
        ]
        for cid in old_chunk_ids:
            conn.execute("DELETE FROM chunks_fts WHERE rowid = ?", (cid,))
        conn.execute("DELETE FROM chunks WHERE book_id = ?", (book_id,))
        conn.execute(
            """
            UPDATE books
            SET book_number = ?, title_te = ?, total_chunks = ?, total_chars = ?, source_type = ?
            WHERE id = ?
            """,
            (book_number, title_te, len(chunks), total_chars, source_type, book_id),
        )
    else:
        cur = conn.execute(
            """
            INSERT INTO books (book_number, title_te, filename, total_chunks, total_chars, source_type)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            (book_number, title_te, filename, len(chunks), total_chars, source_type),
        )
        book_id = int(cur.lastrowid)

    for ch in chunks:
        cur = conn.execute(
            """
            INSERT INTO chunks (book_id, chunk_index, heading, page_label, content)
            VALUES (?, ?, ?, ?, ?)
            """,
            (book_id, ch.chunk_index, ch.heading, ch.page_label, ch.content),
        )
        chunk_id = int(cur.lastrowid)
        conn.execute(
            "INSERT INTO chunks_fts (rowid, content, heading, book_title) VALUES (?, ?, ?, ?)",
            (chunk_id, ch.content, ch.heading, title_te),
        )

    return book_id
