"""Telugu text normalization, heading detection, chunking, and PDF extraction."""

from dataclasses import dataclass
import re
from typing import Any


@dataclass(frozen=True)
class ChunkRecord:
    """A single indexed text chunk from a book."""

    chunk_index: int
    heading: str
    page_label: str
    content: str


_TELUGU_RANGE_RE = re.compile(r"[\u0c00-\u0c7f]")
_PAGE_MARKER_RE = re.compile(r"^---\s*Page\s*(\d+)\s*---$", re.IGNORECASE)
_CHAPTER_LINE_RE = re.compile(
    r"^("
    r".{2,55}(?:అధ్యాయము|భాగము|ప్రకరణము|కాండము|యోగము|ముందుమాట|పరిచయము)"
    r"|ప్రశ్న\s*[:\-–].{2,90}"
    r"|\d{1,3}\.\s+.{3,65}"
    r")$"
)


def parse_book_meta(filename: str, text: str) -> tuple[int | None, str]:
    """Extract book number and clean Telugu title from filename and opening line."""
    num_match = re.match(r"^(\d+)", filename)
    book_number = int(num_match.group(1)) if num_match else None

    # Clean filename fallback title
    stem = re.sub(r"\.[^.]+$", "", filename)
    stem = re.sub(r"^\d+[\s_.-]*", "", stem)
    stem = re.sub(r"(\(\d+\)|1\s*\(\d+\)|1$)", "", stem)
    stem = stem.replace("_", " ").strip(" -.")

    # Prefer the opening title line if it looks like a real Telugu title
    first_lines = [ln.strip().rstrip(".") for ln in text.splitlines()[:8] if ln.strip()]
    if first_lines:
        candidate = first_lines[0]
        if (
            2 <= len(candidate) <= 80
            and len(_TELUGU_RANGE_RE.findall(candidate)) >= 2
            and not candidate.startswith("---")
        ):
            return book_number, candidate

    return book_number, stem or filename


def _is_heading(line: str, book_title: str) -> bool:
    """Return True if a standalone short line acts as a chapter/section heading."""
    s = line.strip()
    if not s or len(s) > 85:
        return False
    if s.rstrip(".") == book_title.rstrip("."):
        return True
    if _CHAPTER_LINE_RE.match(s):
        return True
    # Short line without terminal sentence punctuation (except '?' or ':')
    if len(s) <= 45 and not s.endswith((".", "।", ",", ";")):
        return True
    return False


def _split_long_paragraph(para: str, max_chars: int) -> list[str]:
    """Split an overly long paragraph on Telugu/English sentence boundaries."""
    if len(para) <= max_chars:
        return [para]

    sentences = re.split(r"(?<=[.?!।])\s+", para)
    pieces: list[str] = []
    cur = ""
    for sent in sentences:
        if not sent:
            continue
        if len(cur) + len(sent) + 1 <= max_chars:
            cur = f"{cur} {sent}".strip()
        else:
            if cur:
                pieces.append(cur)
            if len(sent) <= max_chars:
                cur = sent
            else:
                # Hard wrap very long run-on text at word boundaries
                words = sent.split()
                w_buf = ""
                for w in words:
                    if len(w_buf) + len(w) + 1 <= max_chars:
                        w_buf = f"{w_buf} {w}".strip()
                    else:
                        if w_buf:
                            pieces.append(w_buf)
                        w_buf = w
                cur = w_buf
    if cur:
        pieces.append(cur)
    return pieces


def split_into_chunks(
    text: str,
    book_title: str,
    target_chars: int = 1100,
    overlap_chars: int = 160,
) -> list[ChunkRecord]:
    """Split clean Telugu Unicode text into overlapping chunks preserving section/page metadata."""
    normalized = text.replace("\r\n", "\n").replace("\r", "\n")
    raw_blocks = [b.strip() for b in re.split(r"\n{2,}", normalized) if b.strip()]

    # Flatten single-newline-separated lines into logical paragraphs while keeping headings/pages
    paragraphs: list[tuple[str, str, str]] = []  # (heading, page_label, paragraph)
    current_heading = book_title
    current_page = ""

    for block in raw_blocks:
        lines = [ln.strip() for ln in block.splitlines() if ln.strip()]
        buf: list[str] = []
        for ln in lines:
            pm = _PAGE_MARKER_RE.match(ln)
            if pm:
                if buf:
                    paragraphs.append((current_heading, current_page, "\n".join(buf)))
                    buf.clear()
                current_page = f"పేజీ {pm.group(1)}"
                continue
            if _is_heading(ln, book_title) and len(lines) <= 4:
                if buf:
                    paragraphs.append((current_heading, current_page, "\n".join(buf)))
                    buf.clear()
                current_heading = ln.rstrip(":")
                buf.append(ln)
            else:
                buf.append(ln)
        if buf:
            for piece in _split_long_paragraph("\n".join(buf), target_chars):
                paragraphs.append((current_heading, current_page, piece))

    chunks: list[ChunkRecord] = []
    cur_parts: list[str] = []
    cur_len = 0
    chunk_heading = book_title
    chunk_page = ""

    def flush_chunk() -> None:
        nonlocal cur_parts, cur_len
        if not cur_parts:
            return
        body = "\n\n".join(cur_parts).strip()
        if body:
            chunks.append(
                ChunkRecord(
                    chunk_index=len(chunks),
                    heading=chunk_heading,
                    page_label=chunk_page,
                    content=body,
                )
            )
        # Keep short tail overlap for cross-boundary RAG accuracy
        tail = body[-overlap_chars:].strip() if len(body) > overlap_chars else ""
        if tail and "\n" in tail:
            tail = tail.split("\n", 1)[-1].strip()
        cur_parts = [tail] if tail and len(tail) >= 40 else []
        cur_len = len(cur_parts[0]) if cur_parts else 0

    for heading, page_label, para in paragraphs:
        if not cur_parts or cur_len <= overlap_chars:
            chunk_heading = heading
            chunk_page = page_label
        elif page_label and not chunk_page:
            chunk_page = page_label

        if cur_len + len(para) + 2 > target_chars and cur_len > overlap_chars:
            flush_chunk()
            chunk_heading = heading
            chunk_page = page_label

        cur_parts.append(para)
        cur_len += len(para) + 2

    if cur_parts and not (len(cur_parts) == 1 and chunks and chunks[-1].content.endswith(cur_parts[0])):
        flush_chunk()

    return chunks


def extract_pdf_to_text(pdf_bytes: bytes, gemini_client: Any = None, model: str = "gemini-3.8-flash") -> str:
    """Extract clean Telugu Unicode text from a PDF, using Gemini Vision OCR on scanned/legacy pages."""
    import pymupdf
    from google.genai import types

    doc = pymupdf.open(stream=pdf_bytes, filetype="pdf")
    pages_out: list[str] = []

    for idx in range(len(doc)):
        page = doc[idx]
        raw_text = page.get_text("text").strip()
        telugu_count = len(_TELUGU_RANGE_RE.findall(raw_text))
        non_ws = max(1, sum(1 for c in raw_text if not c.isspace()))

        # Use native text only if it is genuinely Unicode Telugu (or clean English/numerals)
        if telugu_count >= 20 and (telugu_count / non_ws) >= 0.25:
            pages_out.append(f"--- Page {idx + 1} ---\n{raw_text}")
            continue

        # Scanned or legacy non-Unicode DTP font page -> render image and OCR with Gemini Vision
        if gemini_client is None:
            raise ValueError(
                f"Page {idx + 1} has scanned or legacy non-Unicode Telugu font; "
                "set GEMINI_API_KEY in backend/.env to extract it accurately via Gemini Vision OCR."
            )

        pix = page.get_pixmap(dpi=180)
        png_bytes = pix.tobytes("png")
        resp = gemini_client.models.generate_content(
            model=model,
            contents=[
                types.Part.from_bytes(data=png_bytes, mime_type="image/png"),
                (
                    "Extract ALL Telugu and English text from this book page exactly as written "
                    "into clean UTF-8 Unicode Telugu. Preserve paragraph breaks and headings. "
                    "Do not summarize or translate. Return only the extracted text."
                ),
            ],
        )
        ocr_text = (resp.text or "").strip()
        pages_out.append(f"--- Page {idx + 1} ---\n{ocr_text}")

    return "\n\n".join(pages_out)
