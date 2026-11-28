"""Pure-NumPy Telugu subword + word TF-IDF hashed vector embeddings (zero external ML deps)."""

import hashlib
import math
import re
import sqlite3
from typing import Iterable

import numpy as np

LOCAL_VECTOR_MODEL = "local-telugu-subword-v1"
VECTOR_DIM = 512

_TOKEN_RE = re.compile(r"[\u0c00-\u0c7fa-zA-Z0-9]+")


def _extract_features(text: str) -> list[tuple[str, float]]:
    """Extract Telugu/English word tokens and 3/4-char subwords with weights."""
    tokens = _TOKEN_RE.findall(text.lower())
    feats: list[tuple[str, float]] = []
    for tok in tokens:
        if len(tok) < 2:
            continue
        feats.append((f"w:{tok}", 2.0))
        if len(tok) >= 3:
            padded = f"<{tok}>"
            for n in (3, 4):
                if len(padded) >= n:
                    for i in range(len(padded) - n + 1):
                        feats.append((f"c{n}:{padded[i:i+n]}", 1.0))
    return feats


def _hash_bucket(feature: str) -> tuple[int, float]:
    digest = hashlib.blake2b(feature.encode("utf-8"), digest_size=8).digest()
    val = int.from_bytes(digest, "little")
    idx = val % VECTOR_DIM
    sign = 1.0 if ((val >> 16) & 1) == 0 else -1.0
    return idx, sign


def encode_texts(texts: Iterable[str]) -> np.ndarray:
    """Encode texts into L2-normalized float32 embeddings of shape (N, VECTOR_DIM)."""
    text_list = list(texts)
    if not text_list:
        return np.zeros((0, VECTOR_DIM), dtype=np.float32)

    mat = np.zeros((len(text_list), VECTOR_DIM), dtype=np.float32)
    for row_idx, txt in enumerate(text_list):
        counts: dict[str, float] = {}
        for feat, w in _extract_features(txt):
            counts[feat] = counts.get(feat, 0.0) + w
        for feat, tf in counts.items():
            col, sign = _hash_bucket(feat)
            mat[row_idx, col] += sign * (1.0 + math.log1p(tf))

    norms = np.linalg.norm(mat, axis=1, keepdims=True)
    norms[norms == 0] = 1.0
    return mat / norms


def build_local_embeddings(conn: sqlite3.Connection) -> int:
    """Compute and store pure-NumPy subword vectors for all chunks missing LOCAL_VECTOR_MODEL."""
    rows = conn.execute(
        """
        SELECT c.id, b.title_te, c.heading, c.content
        FROM chunks c
        JOIN books b ON b.id = c.book_id
        LEFT JOIN chunk_embeddings e ON e.chunk_id = c.id AND e.model = ?
        WHERE e.chunk_id IS NULL
        ORDER BY c.id
        """,
        (LOCAL_VECTOR_MODEL,),
    ).fetchall()

    if not rows:
        return 0

    batch_size = 500
    total = 0
    for i in range(0, len(rows), batch_size):
        batch = rows[i : i + batch_size]
        texts = [f"{r['title_te']} {r['heading']} {r['content']}" for r in batch]
        vecs = encode_texts(texts)
        params = [
            (int(r["id"]), LOCAL_VECTOR_MODEL, vecs[idx].astype(np.float32).tobytes())
            for idx, r in enumerate(batch)
        ]
        conn.executemany(
            "INSERT OR REPLACE INTO chunk_embeddings (chunk_id, model, vector) VALUES (?, ?, ?)",
            params,
        )
        total += len(batch)
    conn.commit()
    return total
