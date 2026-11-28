"""Integration tests for Telugu book ingestion, FTS5 trigram search, Q&A fallback, and upload."""

import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from fastapi.testclient import TestClient

from app.ingest import ingest_directory
from app.main import app


class BackendTestCase(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls._tmpdir = tempfile.TemporaryDirectory()
        tmp = Path(cls._tmpdir.name)
        cls.src_dir = tmp / "books"
        cls.src_dir.mkdir()

        (cls.src_dir / "01_ప్రబోధ.txt").write_text(
            "ప్రబోధ.\n\nమొదటి అధ్యాయము\n\n"
            "జీవాత్మ అనగా దేవుని చేత సృష్టింపబడిన శక్తి. ఆత్మ మరియు పరమాత్మ మధ్య భేదము తెలిసినవాడే జ్ఞాని.\n\n"
            "కర్మ ఫలము అనుభవించునది జీవాత్మయే.",
            encoding="utf-8",
        )
        (cls.src_dir / "02_త్రైత_సిద్ధాంతము.txt").write_text(
            "త్రైత సిద్ధాంతము.\n\nరెండవ భాగము\n\n"
            "త్రైత సిద్ధాంతము ప్రకారము ఆత్మ, జీవాత్మ, పరమాత్మ అను మూడు పదార్థములు వేరువేరుగా ఉండును.",
            encoding="utf-8",
        )

        cls.db_path = tmp / "test.db"
        os.environ["GRANTHALU_DIR"] = str(cls.src_dir)
        os.environ["DB_PATH"] = str(cls.db_path)
        os.environ["GEMINI_API_KEY"] = ""
        ingest_directory(cls.src_dir, cls.db_path)
        cls.client = TestClient(app)

    @classmethod
    def tearDownClass(cls) -> None:
        cls.client.close()
        cls._tmpdir.cleanup()

    def test_health_and_books_listing(self) -> None:
        r = self.client.get("/api/health")
        self.assertEqual(r.status_code, 200)
        data = r.json()
        self.assertEqual(data["books_count"], 2)
        self.assertGreaterEqual(data["chunks_count"], 2)
        self.assertGreaterEqual(data["embeddings_count"], 2)

        books = self.client.get("/api/books").json()["books"]
        self.assertEqual(len(books), 2)
        self.assertEqual(books[0]["title_te"], "ప్రబోధ")

    def test_cross_book_telugu_reference_search(self) -> None:
        r = self.client.post("/api/ask", json={"question": "జీవాత్మ పరమాత్మ తేడా ఏమిటి?"})
        self.assertEqual(r.status_code, 200)
        body = r.json()
        self.assertEqual(body["intent"], "qa")
        titles = {ref["book_title"] for ref in body["references"]}
        self.assertIn("ప్రబోధ", titles)
        self.assertIn("త్రైత సిద్ధాంతము", titles)

    def test_read_book_voice_intent(self) -> None:
        r = self.client.post("/api/ask", json={"question": "ప్రబోధ పుస్తకం బిగ్గరగా చదివి వినిపించు"})
        self.assertEqual(r.status_code, 200)
        body = r.json()
        self.assertEqual(body["intent"], "read_book")
        self.assertEqual(body["read_book_title"], "ప్రబోధ")

    def test_upload_new_txt_book(self) -> None:
        content = "సుబోధ.\n\nజ్ఞాన మార్గము ద్వారా శాంతి లభించును.".encode("utf-8")
        r = self.client.post(
            "/api/books/upload",
            files={"file": ("03_సుబోధ.txt", content, "text/plain")},
        )
        self.assertEqual(r.status_code, 200)
        self.assertEqual(r.json()["title_te"], "సుబోధ")

    def test_web_app_served(self) -> None:
        r_html = self.client.get("/")
        self.assertEqual(r_html.status_code, 200)
        self.assertIn("త్రైత గ్రంథాలయ AI", r_html.text)

        r_js = self.client.get("/web/app.js")
        self.assertEqual(r_js.status_code, 200)
        r_css = self.client.get("/web/styles.css")
        self.assertEqual(r_css.status_code, 200)

    def test_tts_and_stt_endpoints(self) -> None:
        with patch("app.main.synthesize_telugu_speech", return_value=(b"RIFFdemoWAVE", "audio/wav")):
            r = self.client.post("/api/tts", json={"text": "నమస్కారం", "voice_name": "Kore"})
            self.assertEqual(r.status_code, 200)
            self.assertEqual(r.headers["content-type"], "audio/wav")
            self.assertEqual(r.content, b"RIFFdemoWAVE")

        r_stt = self.client.post(
            "/api/stt",
            files={"audio": ("q.webm", b"", "audio/webm")},
        )
        self.assertEqual(r_stt.status_code, 400)


if __name__ == "__main__":
    unittest.main()
