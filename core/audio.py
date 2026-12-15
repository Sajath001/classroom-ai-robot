"""
Non-blocking Speech-to-Text (STT) and Priority Text-to-Speech (TTS) Subsystem.

Upgrades:
  - Priority TTS queue (`priority=True` jumps ahead for safety/emergency warnings)
  - Acoustic echo guard (`wait_until_quiet()`) before opening microphone for STT
  - Offline `pyttsx3`, Linux `espeak-ng` CLI fallback, optional `edge-tts`, and console fallback
  - `SpeechRecognition` microphone capture with graceful keyboard fallback in SIMULATION_MODE
"""

from __future__ import annotations

import itertools
import logging
import queue
import shutil
import subprocess
import threading
import time
from typing import Optional

import config

logger = logging.getLogger("robot.audio")


class AudioManager:
    """Thread-safe non-blocking priority TTS and echo-safe STT manager."""

    def __init__(self) -> None:
        # PriorityQueue items: (priority_int, seq_int, text, done_event)
        self._tts_queue: queue.PriorityQueue[
            tuple[int, int, str, Optional[threading.Event]]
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

    def _init_tts_in_worker(self) -> None:
        """Initialize pyttsx3 inside the worker thread (required by COM/espeak drivers)."""
        if self._tts_engine_type != "pyttsx3":
            return
        try:
            import pyttsx3

            engine = pyttsx3.init()
            engine.setProperty("rate", config.AUDIO.tts_rate)
            engine.setProperty("volume", config.AUDIO.tts_volume)
            self._pyttsx3_engine = engine
            logger.info("AudioManager: pyttsx3 offline TTS initialized.")
        except Exception as exc:
            if shutil.which("espeak-ng"):
                logger.warning("pyttsx3 init failed (%s); falling back to espeak-ng CLI.", exc)
                self._tts_engine_type = "espeak"
            else:
                logger.warning("pyttsx3 init failed (%s); falling back to console TTS.", exc)
                self._tts_engine_type = "console"
            self._pyttsx3_engine = None

    def _tts_worker(self) -> None:
        self._init_tts_in_worker()
        while not self._stop_event.is_set():
            try:
                _prio, _seq, text, done_evt = self._tts_queue.get(timeout=0.25)
            except queue.Empty:
                continue

            self._speaking_event.set()
            try:
                logger.info("[ROBOT SPEAKS] %s", text)
                if self._tts_engine_type == "pyttsx3" and self._pyttsx3_engine is not None:
                    self._pyttsx3_engine.say(text)
                    self._pyttsx3_engine.runAndWait()
                elif self._tts_engine_type == "espeak":
                    subprocess.run(
                        ["espeak-ng", "-s", str(config.AUDIO.tts_rate), text],
                        check=False,
                    )
                elif self._tts_engine_type == "edge-tts":
                    self._speak_edge_tts(text)
                else:
                    time.sleep(min(0.35, 0.005 * len(text)))
            except Exception as exc:
                logger.error("TTS playback error: %s", exc)
            finally:
                self._speaking_event.clear()
                if done_evt is not None:
                    done_evt.set()
                self._tts_queue.task_done()

    def _speak_edge_tts(self, text: str) -> None:
        """Optional free Microsoft Edge neural TTS (requires `edge-tts` + `ffplay`)."""
        import asyncio
        import tempfile

        import edge_tts

        async def _save(path: str) -> None:
            communicate = edge_tts.Communicate(text, voice=config.AUDIO.edge_tts_voice)
            await communicate.save(path)

        with tempfile.NamedTemporaryFile(suffix=".mp3", delete=True) as tmp:
            asyncio.run(_save(tmp.name))
            subprocess.run(
                ["ffplay", "-nodisp", "-autoexit", "-loglevel", "quiet", tmp.name],
                check=False,
            )

    def speak(
        self,
        text: str,
        blocking: bool = False,
        priority: bool = False,
        clear_queue: bool = False,
    ) -> None:
        """Enqueue speech output. Set priority=True for safety/emergency alerts."""
        cleaned = (text or "").strip()
        if not cleaned:
            return
        if clear_queue:
            self.clear_speech_queue()
        prio_val = 0 if priority else 10
        done_evt = threading.Event() if blocking else None
        self._tts_queue.put((prio_val, next(self._seq), cleaned, done_evt))
        if done_evt is not None:
            done_evt.wait(timeout=30.0)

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
                _, _, _, evt = self._tts_queue.get_nowait()
                if evt is not None:
                    evt.set()
                self._tts_queue.task_done()
            except queue.Empty:
                break

    def listen(
        self,
        prompt_hint: str = "Listening...",
        timeout: Optional[float] = None,
        phrase_time_limit: Optional[float] = None,
        allow_text_fallback: bool = True,
    ) -> Optional[str]:
        """
        Listen for a spoken phrase and return recognized text (or None on timeout).
        Waits for TTS to finish first to avoid self-hearing echo.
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

                if self._stt_engine_type == "sphinx":
                    text = recognizer.recognize_sphinx(audio)
                else:
                    text = recognizer.recognize_google(
                        audio, language=config.AUDIO.stt_language
                    )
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
