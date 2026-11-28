"""Telugu Neural Text-to-Speech (Gemini TTS + gTTS fallback) and Speech-to-Text helper."""

from collections import OrderedDict
import io
import re
import threading
import wave
from typing import Any

from .config import Settings

_TTS_MODELS = (
    "gemini-3.8-flash-tts",
    "gemini-3.8-flash-lite-tts",
    "gemini-3.1-flash-tts-preview",
    "gemini-2.5-flash-preview-tts",
)

_STT_MODELS = (
    "gemini-3.6-flash",
    "gemini-3.5-flash",
    "gemini-3.8-flash",
    "gemini-flash-latest",
)

_ALLOWED_VOICES = {"Kore", "Aoede", "Puck", "Charon", "Zephyr"}

_CACHE_LOCK = threading.Lock()
_AUDIO_CACHE: OrderedDict[tuple[str, str], tuple[bytes, str]] = OrderedDict()
_MAX_CACHE_ITEMS = 64


def _clean_for_tts(text: str) -> str:
    cleaned = re.sub(r"[*#_`]+", " ", text)
    cleaned = re.sub(r"\[REF\s*\d+\]", "", cleaned)
    cleaned = re.sub(r"\s+", " ", cleaned).strip()
    return cleaned[:1500]


def _ensure_wav_bytes(data: bytes, mime_type: str) -> tuple[bytes, str]:
    if data[:4] == b"RIFF" and b"WAVE" in data[:16]:
        return data, "audio/wav"
    if "l16" in mime_type.lower() or "pcm" in mime_type.lower():
        rate_match = re.search(r"rate=(\d+)", mime_type)
        sample_rate = int(rate_match.group(1)) if rate_match else 24000
        buf = io.BytesIO()
        with wave.open(buf, "wb") as wf:
            wf.setnchannels(1)
            wf.setsampwidth(2)
            wf.setframerate(sample_rate)
            wf.writeframes(data)
        return buf.getvalue(), "audio/wav"
    return data, mime_type or "audio/wav"


def synthesize_telugu_speech(
    text: str,
    settings: Settings,
    voice_name: str = "Kore",
) -> tuple[bytes, str]:
    """Generate natural Telugu speech audio bytes and MIME type."""
    clean = _clean_for_tts(text)
    if not clean:
        raise ValueError("చదవడానికి ఖాళీ టెక్స్ట్ ఇవ్వబడింది.")

    safe_voice = voice_name if voice_name in _ALLOWED_VOICES else "Kore"
    cache_key = (safe_voice, clean)
    with _CACHE_LOCK:
        cached = _AUDIO_CACHE.get(cache_key)
        if cached is not None:
            _AUDIO_CACHE.move_to_end(cache_key)
            return cached

    result: tuple[bytes, str] | None = None

    if settings.has_gemini_key:
        from google import genai
        from google.genai import types

        client = genai.Client(api_key=settings.gemini_api_key)
        for model_name in _TTS_MODELS:
            try:
                resp = client.models.generate_content(
                    model=model_name,
                    contents=clean,
                    config=types.GenerateContentConfig(
                        response_modalities=["AUDIO"],
                        speech_config=types.SpeechConfig(
                            voice_config=types.VoiceConfig(
                                prebuilt_voice_config=types.PrebuiltVoiceConfig(voice_name=safe_voice)
                            )
                        ),
                    ),
                )
                candidates = getattr(resp, "candidates", None) or []
                if candidates:
                    parts = getattr(candidates[0].content, "parts", None) or []
                    for part in parts:
                        inline = getattr(part, "inline_data", None)
                        if inline and inline.data:
                            result = _ensure_wav_bytes(inline.data, inline.mime_type or "audio/wav")
                            break
                if result is not None:
                    break
            except Exception:
                continue

    if result is None:
        from gtts import gTTS

        buf = io.BytesIO()
        gTTS(text=clean, lang="te").write_to_fp(buf)
        result = (buf.getvalue(), "audio/mpeg")

    with _CACHE_LOCK:
        _AUDIO_CACHE[cache_key] = result
        while len(_AUDIO_CACHE) > _MAX_CACHE_ITEMS:
            _AUDIO_CACHE.popitem(last=False)

    return result


def transcribe_telugu_audio(audio_bytes: bytes, mime_type: str, settings: Settings) -> str:
    """Transcribe Telugu spoken audio into clean Telugu Unicode text using Gemini."""
    if not audio_bytes:
        raise ValueError("ఖాళీ ఆడియో రికార్డు అయింది.")
    if not settings.has_gemini_key:
        raise ValueError("సర్వర్‌లో GEMINI_API_KEY సెట్ చేసినప్పుడు మాత్రమే ఆడియో ట్రాన్‌స్క్రిప్షన్ పనిచేస్తుంది.")

    from google import genai
    from google.genai import types

    client = genai.Client(api_key=settings.gemini_api_key)
    prompt = (
        "Listen to this spoken Telugu spiritual/devotional question and transcribe it accurately "
        "in clean UTF-8 Telugu script. Return only the transcribed Telugu text without commentary."
    )
    last_exc: Exception | None = None
    for model_name in _STT_MODELS:
        try:
            resp = client.models.generate_content(
                model=model_name,
                contents=[
                    types.Part.from_bytes(data=audio_bytes, mime_type=mime_type or "audio/webm"),
                    prompt,
                ],
            )
            return (resp.text or "").strip()
        except Exception as exc:
            last_exc = exc
            msg = str(exc)
            if any(code in msg for code in ("503", "UNAVAILABLE", "404", "NOT_FOUND", "429")):
                continue
            raise
    if last_exc is not None:
        raise last_exc
    return ""
