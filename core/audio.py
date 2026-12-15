"""
Non-blocking Bilingual (Tamil + English) Speech-to-Text (STT) and Priority TTS Subsystem.

Upgrades (Phase 1):
  - Bilingual `edge-tts` neural voices (`ta-IN-PallaviNeural` / `ta-IN-ValluvarNeural` for Tamil,
    `en-IN-NeerjaNeural` / `en-IN-PrabhatNeural` for Indian English) with automatic language detection
  - Cross-platform MP3 playback (`ffplay`/`mpg123`/`cvlc` on Pi 5, `MediaPlayer` on Windows)
  - Graceful offline fallback (`espeak-ng -v ta` / `pyttsx3` / console) if internet is unavailable
  - Priority TTS queue (`priority=True` jumps ahead for safety/emergency warnings)
  - Acoustic echo guard (`wait_until_quiet()`) before opening microphone
  - Raw WAV capture (`capture_audio_wav`) for Gemini multimodal Tamil/English/Tanglish STT
"""

from __future__ import annotations

import itertools
import logging
import os
import platform
import queue
import shutil
import subprocess
import tempfile
import threading
import time
from typing import Any, Optional

import config

logger = logging.getLogger("robot.audio")


def detect_text_language(text: str) -> str:
    """Return 'ta' if text contains Tamil Unicode characters (U+0B80..U+0BFF), else 'en'."""
    for ch in text:
        if "\u0b80" <= ch <= "\u0bff":
            return "ta"
    return "en"


class AudioManager:
    """Thread-safe non-blocking bilingual priority TTS and echo-safe STT manager."""

    def __init__(self) -> None:
        # PriorityQueue items: (priority_int, seq_int, text, language_override, done_event)
        self._tts_queue: queue.PriorityQueue[
            tuple[int, int, str, Optional[str], Optional[threading.Event]]
        ] = queue.PriorityQueue()
        self._seq = itertools.count()
        self._stop_event = threading.Event()
        self._speaking_event = threading.Event()

        self._tts_engine_type = config.AUDIO.tts_engine.lower()
        self._stt_engine_type = config.AUDIO.stt_engine.lower()
        self._pyttsx3_engine = None
        self._mic_available = False

        self._init_stt()
        self._tts_thread = threading.Thread(
            target=self._tts_worker, name="TTSWorker", daemon=True
        )
        self._tts_thread.start()

    def _init_stt(self) -> None:
        if self._stt_engine_type == "console":
            self._mic_available = False
            return
        try:
            import speech_recognition as sr  # noqa: F401
            import pyaudio  # noqa: F401

            self._mic_available = True
            logger.info("AudioManager: Microphone STT ready (%s).", self._stt_engine_type)
        except Exception as exc:
            self._mic_available = False
            logger.warning(
                "AudioManager: Live mic unavailable (%s). Using text fallback in simulation.",
                exc,
            )

    def _init_pyttsx3_if_needed(self) -> Any:
        """Lazily initialize pyttsx3 inside the TTS worker thread."""
        if self._pyttsx3_engine is not None:
            return self._pyttsx3_engine
        try:
            import pyttsx3

            engine = pyttsx3.init()
            engine.setProperty("rate", config.AUDIO.tts_rate)
            engine.setProperty("volume", config.AUDIO.tts_volume)
            self._pyttsx3_engine = engine
            logger.info("AudioManager: pyttsx3 offline TTS initialized.")
        except Exception as exc:
            logger.debug("pyttsx3 unavailable: %s", exc)
            self._pyttsx3_engine = None
        return self._pyttsx3_engine

    def _select_edge_voice(self, text: str, language: Optional[str] = None) -> str:
        lang = (language or "").lower()
        if lang not in ("ta", "en"):
            lang = detect_text_language(text)
        if lang == "ta":
            return config.AUDIO.tamil_voice
        return config.AUDIO.english_voice or config.AUDIO.edge_tts_voice

    def _tts_worker(self) -> None:
        if self._tts_engine_type == "pyttsx3":
            if self._init_pyttsx3_if_needed() is None:
                self._tts_engine_type = "espeak" if shutil.which("espeak-ng") else "console"

        while not self._stop_event.is_set():
            try:
                _prio, _seq, text, lang_override, done_evt = self._tts_queue.get(timeout=0.25)
            except queue.Empty:
                continue

            self._speaking_event.set()
            try:
                resolved_lang = (
                    lang_override
                    if lang_override in ("ta", "en")
                    else detect_text_language(text)
                )
                logger.info("[ROBOT SPEAKS | %s] %s", resolved_lang.upper(), text)

                if self._tts_engine_type == "edge-tts":
                    ok = self._speak_edge_tts(text, resolved_lang)
                    if not ok:
                        self._speak_offline_fallback(text, resolved_lang)
                elif self._tts_engine_type == "pyttsx3":
                    self._speak_offline_fallback(text, resolved_lang)
                elif self._tts_engine_type == "espeak":
                    self._speak_espeak(text, resolved_lang)
                else:
                    time.sleep(min(0.25, 0.004 * len(text)))
            except Exception as exc:
                logger.error("TTS playback error: %s", exc)
            finally:
                self._speaking_event.clear()
                if done_evt is not None:
                    done_evt.set()
                self._tts_queue.task_done()

    def _speak_offline_fallback(self, text: str, lang: str) -> None:
        if lang == "en":
            engine = self._init_pyttsx3_if_needed()
            if engine is not None:
                try:
                    engine.say(text)
                    engine.runAndWait()
                    return
                except Exception:
                    pass
        if shutil.which("espeak-ng"):
            self._speak_espeak(text, lang)
        else:
            time.sleep(min(0.25, 0.004 * len(text)))

    @staticmethod
    def _speak_espeak(text: str, lang: str) -> None:
        if not shutil.which("espeak-ng"):
            return
        voice_flag = "ta" if lang == "ta" else "en"
        subprocess.run(
            ["espeak-ng", "-v", voice_flag, "-s", str(config.AUDIO.tts_rate), text],
            check=False,
        )

    def _speak_edge_tts(self, text: str, lang: str) -> bool:
        """Synthesize natural Tamil or Indian English speech via edge-tts and play it."""
        import asyncio

        try:
            import edge_tts
        except ImportError:
            logger.debug("edge-tts package not installed; using offline fallback.")
            return False

        voice = self._select_edge_voice(text, language=lang)
        tmp_path: Optional[str] = None
        try:
            fd, tmp_path = tempfile.mkstemp(suffix=".mp3")
            os.close(fd)

            async def _save(path: str) -> None:
                communicate = edge_tts.Communicate(text, voice=voice)
                await communicate.save(path)

            asyncio.run(_save(tmp_path))
            return self._play_mp3_file(tmp_path)
        except Exception as exc:
            logger.warning("edge-tts synthesis failed (%s); falling back offline.", exc)
            return False
        finally:
            if tmp_path and os.path.exists(tmp_path):
                try:
                    os.remove(tmp_path)
                except OSError:
                    pass

    @staticmethod
    def _play_mp3_file(mp3_path: str) -> bool:
        """Cross-platform MP3 audio playback without extra Python audio dependencies."""
        if shutil.which("ffplay"):
            res = subprocess.run(
                ["ffplay", "-nodisp", "-autoexit", "-loglevel", "quiet", mp3_path],
                check=False,
            )
            return res.returncode == 0
        if shutil.which("mpg123"):
            res = subprocess.run(["mpg123", "-q", mp3_path], check=False)
            return res.returncode == 0
        if shutil.which("cvlc"):
            res = subprocess.run(["cvlc", "--play-and-exit", "-q", mp3_path], check=False)
            return res.returncode == 0

        if platform.system() == "Windows":
            safe_path = mp3_path.replace("'", "''")
            ps_script = (
                "Add-Type -AssemblyName PresentationCore; "
                "$mp = New-Object System.Windows.Media.MediaPlayer; "
                f"$mp.Open((New-Object System.Uri('{safe_path}'))); "
                "$mp.Play(); "
                "Start-Sleep -Milliseconds 300; "
                "$wait=0; while (-not $mp.NaturalDuration.HasTimeSpan -and $wait -lt 30) { Start-Sleep -Milliseconds 100; $wait++ }; "
                "if ($mp.NaturalDuration.HasTimeSpan) { "
                "  $ms = [math]::Ceiling($mp.NaturalDuration.TimeSpan.TotalMilliseconds); "
                "  Start-Sleep -Milliseconds $ms "
                "}; "
                "$mp.Close()"
            )
            res = subprocess.run(
                ["powershell", "-NoProfile", "-Command", ps_script],
                check=False,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
            return res.returncode == 0

        logger.warning("No MP3 player found (install ffmpeg/mpg123 on Linux).")
        return False

    def speak(
        self,
        text: str,
        blocking: bool = False,
        priority: bool = False,
        clear_queue: bool = False,
        language: Optional[str] = None,
    ) -> None:
        """Enqueue speech output. Automatically picks Tamil/English voice unless `language` is set."""
        cleaned = (text or "").strip()
        if not cleaned:
            return
        if clear_queue:
            self.clear_speech_queue()
        prio_val = 0 if priority else 10
        done_evt = threading.Event() if blocking else None
        self._tts_queue.put((prio_val, next(self._seq), cleaned, language, done_evt))
        if done_evt is not None:
            done_evt.wait(timeout=45.0)

    def wait_until_quiet(self, timeout: float = 10.0) -> None:
        """Wait until current TTS finishes so the mic doesn't pick up robot speech."""
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if not self._speaking_event.is_set() and self._tts_queue.empty():
                return
            time.sleep(0.05)

    def clear_speech_queue(self) -> None:
        while not self._tts_queue.empty():
            try:
                _, _, _, _, evt = self._tts_queue.get_nowait()
                if evt is not None:
                    evt.set()
                self._tts_queue.task_done()
            except queue.Empty:
                break

    def capture_audio_wav(
        self,
        prompt_hint: str = "Listening...",
        timeout: Optional[float] = None,
        phrase_time_limit: Optional[float] = None,
    ) -> Optional[bytes]:
        """Capture spoken microphone audio and return raw WAV bytes (or None)."""
        if not self._mic_available:
            return None
        self.wait_until_quiet(timeout=5.0)
        timeout = config.AUDIO.stt_timeout_sec if timeout is None else timeout
        phrase_time_limit = (
            config.AUDIO.stt_phrase_limit_sec
            if phrase_time_limit is None
            else phrase_time_limit
        )
        try:
            import speech_recognition as sr

            recognizer = sr.Recognizer()
            with sr.Microphone() as source:
                logger.info("[STT-WAV] %s (timeout=%.1fs)", prompt_hint, timeout)
                recognizer.adjust_for_ambient_noise(source, duration=0.35)
                audio = recognizer.listen(
                    source, timeout=timeout, phrase_time_limit=phrase_time_limit
                )
            return audio.get_wav_data()
        except Exception as exc:
            logger.debug("Mic WAV capture ended without speech: %s", exc)
            return None

    def listen(
        self,
        prompt_hint: str = "Listening...",
        timeout: Optional[float] = None,
        phrase_time_limit: Optional[float] = None,
        allow_text_fallback: bool = True,
        gemini_client: Any = None,
        language_hint: Optional[str] = None,
    ) -> Optional[str]:
        """
        Listen for Tamil, English, or Tanglish speech and return recognized text.
        When `gemini_client` is provided (and not in mock mode), uses Gemini multimodal
        audio transcription for seamless Tamil + English + Tanglish recognition.
        """
        self.wait_until_quiet(timeout=5.0)
        timeout = config.AUDIO.stt_timeout_sec if timeout is None else timeout
        phrase_time_limit = (
            config.AUDIO.stt_phrase_limit_sec
            if phrase_time_limit is None
            else phrase_time_limit
        )

        if self._mic_available:
            try:
                import speech_recognition as sr

                recognizer = sr.Recognizer()
                with sr.Microphone() as source:
                    logger.info("[STT] %s (timeout=%.1fs)", prompt_hint, timeout)
                    recognizer.adjust_for_ambient_noise(source, duration=0.4)
                    audio = recognizer.listen(
                        source, timeout=timeout, phrase_time_limit=phrase_time_limit
                    )

                # Prefer Gemini multimodal audio transcription for Tamil/English/Tanglish
                if (
                    gemini_client is not None
                    and not getattr(gemini_client, "mock_mode", True)
                ):
                    try:
                        res = gemini_client.transcribe_audio(audio.get_wav_data())
                        if res.get("text"):
                            logger.info(
                                "[STT-GEMINI | %s] %s", res.get("language", "?"), res["text"]
                            )
                            return str(res["text"]).strip()
                    except Exception as g_exc:
                        logger.debug("Gemini audio STT failed (%s); falling back.", g_exc)

                if self._stt_engine_type == "sphinx":
                    text = recognizer.recognize_sphinx(audio)
                else:
                    stt_lang = language_hint or (
                        "ta-IN"
                        if config.AUDIO.language_mode.lower() == "tamil"
                        else config.AUDIO.stt_language
                    )
                    text = recognizer.recognize_google(audio, language=stt_lang)
                logger.info("[STT HEARD] %s", text)
                return text.strip()
            except Exception as exc:
                logger.debug("STT capture ended without speech: %s", exc)
                if not (
                    config.SIMULATION_MODE
                    and config.SIM_TEXT_INPUT_FALLBACK
                    and allow_text_fallback
                ):
                    return None

        if config.SIMULATION_MODE and config.SIM_TEXT_INPUT_FALLBACK and allow_text_fallback:
            try:
                user_text = input(
                    f"[SIM-VOICE INPUT] {prompt_hint} (Enter to skip): "
                ).strip()
                return user_text or None
            except EOFError:
                return None

        return None

    def close(self) -> None:
        self._stop_event.set()
        self.clear_speech_queue()
        if self._tts_thread.is_alive():
            self._tts_thread.join(timeout=2.0)
        logger.info("AudioManager closed.")
