"""CLI script to index all Telugu .txt books from D:\\granthalu into SQLite FTS5 + optional Gemini embeddings."""

import argparse
from pathlib import Path
import time

import numpy as np

from .config import get_settings
from .db import get_conn, init_db, upsert_book_with_chunks
from .local_vectors import build_local_embeddings
from .text_processing import parse_book_meta, split_into_chunks


def ingest_directory(source_dir: Path, db_path: Path, limit: int | None = None) -> tuple[int, int]:
    """Read all UTF-8 .txt files from source_dir and store books + chunks in SQLite."""
    init_db(db_path)
    txt_files = sorted(p for p in source_dir.glob("*.txt") if p.is_file())
    if limit:
        txt_files = txt_files[:limit]

    total_books = 0
    total_chunks = 0
    with get_conn(db_path) as conn:
        for fp in txt_files:
            text = fp.read_text(encoding="utf-8-sig", errors="replace").strip()
            if not text:
                continue
            book_num, title_te = parse_book_meta(fp.name, text)
            chunks = split_into_chunks(text, title_te)
            upsert_book_with_chunks(
                conn,
                book_number=book_num,
                title_te=title_te,
                filename=fp.name,
                source_type="txt",
                chunks=chunks,
                total_chars=len(text),
            )
            total_books += 1
            total_chunks += len(chunks)
            if total_books % 20 == 0 or total_books == len(txt_files):
                print(f"Indexed {total_books}/{len(txt_files)} books ({total_chunks} chunks)...")
        conn.commit()
        local_cnt = build_local_embeddings(conn)
        if local_cnt:
            print(f"Built local Telugu semantic vectors for {local_cnt} chunks.")
    return total_books, total_chunks


def build_embeddings(db_path: Path, api_key: str, model: str, batch_size: int = 12, max_chunks: int | None = None) -> int:
    """Incrementally compute and store normalized float32 Gemini embeddings with 429 rate-limit backoff."""
    import re
    from google import genai
    from google.genai import types

    client = genai.Client(api_key=api_key)
    embedded = 0

    with get_conn(db_path) as conn:
        rows = conn.execute(
            """
            SELECT c.id, b.title_te, c.heading, c.content
            FROM chunks c
            JOIN books b ON b.id = c.book_id
            LEFT JOIN chunk_embeddings e ON e.chunk_id = c.id AND e.model = ?
            WHERE e.chunk_id IS NULL
            ORDER BY c.id
            """,
            (model,),
        ).fetchall()

        if max_chunks:
            rows = rows[:max_chunks]

        print(f"Pending chunks for embedding with {model}: {len(rows)}")
        for i in range(0, len(rows), batch_size):
            batch = rows[i : i + batch_size]
            texts = [f"{r['title_te']} | {r['heading']}\n{r['content']}" for r in batch]
            resp = None
            for attempt in range(4):
                try:
                    resp = client.models.embed_content(
                        model=model,
                        contents=texts,
                        config=types.EmbedContentConfig(task_type="RETRIEVAL_DOCUMENT"),
                    )
                    break
                except Exception as exc:
                    msg = str(exc)
                    if ("429" in msg or "RESOURCE_EXHAUSTED" in msg) and attempt < 3:
                        delay_m = re.search(r"retry in (\d+(?:\.\d+)?)s", msg, re.IGNORECASE)
                        wait_s = float(delay_m.group(1)) + 2.0 if delay_m else 35.0
                        print(f"Rate limited (429); sleeping {wait_s:.0f}s before retry...")
                        time.sleep(wait_s)
                        continue
                    raise
            for r, emb in zip(batch, resp.embeddings):
                vec = np.asarray(emb.values, dtype=np.float32)
                norm = np.linalg.norm(vec)
                if norm > 0:
                    vec = vec / norm
                conn.execute(
                    "INSERT OR REPLACE INTO chunk_embeddings (chunk_id, model, vector) VALUES (?, ?, ?)",
                    (int(r["id"]), model, vec.tobytes()),
                )
                embedded += 1
            conn.commit()
            print(f"Embedded {embedded}/{len(rows)} chunks...")
            time.sleep(1.0)

    return embedded


def main() -> None:
    parser = argparse.ArgumentParser(description="Ingest Telugu books into Thraitha AI SQLite database.")
    parser.add_argument("--source", type=Path, default=None, help="Directory with .txt books (default: D:\\granthalu)")
    parser.add_argument("--limit", type=int, default=None, help="Limit number of books for quick testing")
    parser.add_argument("--embed", action="store_true", help="Also build Gemini vector embeddings")
    parser.add_argument("--max-embed-chunks", type=int, default=None, help="Cap chunks to embed in one run")
    args = parser.parse_args()

    settings = get_settings()
    src = args.source or settings.granthalu_dir
    if not src.exists():
        raise SystemExit(f"Source directory not found: {src}")

    t0 = time.time()
    books_cnt, chunks_cnt = ingest_directory(src, settings.db_path, limit=args.limit)
    print(f"Done text indexing: {books_cnt} books, {chunks_cnt} chunks in {time.time() - t0:.1f}s -> {settings.db_path}")

    if args.embed:
        if not settings.has_gemini_key:
            raise SystemExit("GEMINI_API_KEY is missing. Set it in backend/.env or environment before running --embed.")
        emb_cnt = build_embeddings(
            settings.db_path,
            api_key=settings.gemini_api_key,
            model=settings.embedding_model,
            max_chunks=args.max_embed_chunks,
        )
        print(f"Done vector embedding: {emb_cnt} chunks embedded.")


if __name__ == "__main__":
    main()
