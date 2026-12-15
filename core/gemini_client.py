"""
Official Google Gemini API Wrapper (`google-genai` SDK) for `gemini-2.5-flash`.

Upgrades:
  - Request pacing (min interval) + exponential-backoff retry for Free-Tier RPM limits
  - Automatic image downscaling (`GEMINI_MAX_IMAGE_DIM`) to cut Pi 5 Wi-Fi latency
  - Multi-turn `ConversationMemory` helper for context-aware Tutor Q&A & Circuit Debugging
  - Graceful offline mock responses when GEMINI_API_KEY is unconfigured
"""

from __future__ import annotations

import json
import logging
import random
import threading
import time
from collections import deque
from typing import Any, Deque, Optional, Union

import cv2
import numpy as np
from PIL import Image

import config

logger = logging.getLogger("robot.gemini")

ImageInput = Union[Image.Image, np.ndarray]


class ConversationMemory:
    """Lightweight rolling conversation history for multi-turn prompts."""

    def __init__(self, max_turns: int = 8) -> None:
        self._turns: Deque[tuple[str, str]] = deque(maxlen=max_turns)

    def add(self, role: str, text: str) -> None:
        self._turns.append((role, text.strip()))

    def format_context(self) -> str:
        if not self._turns:
            return ""
        lines = [f"{role}: {text}" for role, text in self._turns]
        return "PREVIOUS CONVERSATION:\n" + "\n".join(lines) + "\n\n"

    def clear(self) -> None:
        self._turns.clear()


class GeminiClient:
    """Wrapper around `google.genai.Client` with rate-limiting, resizing, and offline fallback."""

    def __init__(
        self,
        api_key: Optional[str] = None,
        model: Optional[str] = None,
    ) -> None:
        self.api_key = (api_key if api_key is not None else config.GEMINI_API_KEY).strip()
        self.model = model or config.GEMINI_MODEL
        self._client: Any = None
        self._types: Any = None
        self._rate_lock = threading.Lock()
        self._last_request_ts: float = 0.0
        self.mock_mode: bool = False

        if not self.api_key or self.api_key == "your_gemini_api_key_here":
            self.mock_mode = True
            logger.warning(
                "GeminiClient: GEMINI_API_KEY not configured. Running in MOCK AI mode "
                "(set GEMINI_API_KEY in .env for live gemini-2.5-flash calls)."
            )
            return

        try:
            from google import genai
            from google.genai import types

            self._client = genai.Client(api_key=self.api_key)
            self._types = types
            logger.info("GeminiClient initialized with model '%s'.", self.model)
        except Exception as exc:
            self.mock_mode = True
            logger.error(
                "Failed to initialize google-genai SDK (%s); falling back to MOCK AI mode.",
                exc,
            )

    @staticmethod
    def _to_pil(image: ImageInput) -> Image.Image:
        if isinstance(image, Image.Image):
            pil = image.convert("RGB")
        elif isinstance(image, np.ndarray):
            rgb = cv2.cvtColor(image, cv2.COLOR_BGR2RGB)
            pil = Image.fromarray(rgb)
        else:
            raise TypeError(f"Unsupported image type: {type(image)}")

        # Downscale oversized frames to reduce upload bandwidth & latency on Pi 5
        max_dim = config.GEMINI_MAX_IMAGE_DIM
        if max(pil.size) > max_dim:
            pil.thumbnail((max_dim, max_dim), Image.Resampling.LANCZOS)
        return pil

    def _pace_request(self) -> None:
        """Enforce minimum spacing between API calls to stay within Free-Tier RPM."""
        with self._rate_lock:
            elapsed = time.monotonic() - self._last_request_ts
            wait = config.GEMINI_MIN_REQUEST_INTERVAL_SEC - elapsed
            if wait > 0:
                time.sleep(wait)
            self._last_request_ts = time.monotonic()

    def _call_with_retry(self, fn: Any) -> str:
        """Execute a Gemini SDK call with exponential backoff on rate-limit errors."""
        last_exc: Optional[Exception] = None
        for attempt in range(1, config.GEMINI_MAX_RETRIES + 1):
            self._pace_request()
            try:
                response = fn()
                return (response.text or "").strip()
            except Exception as exc:
                last_exc = exc
                err_str = str(exc).upper()
                is_rate_limit = any(
                    tok in err_str
                    for tok in ("429", "RESOURCE_EXHAUSTED", "QUOTA", "RATE", "UNAVAILABLE", "503")
                )
                if not is_rate_limit or attempt == config.GEMINI_MAX_RETRIES:
                    logger.error("Gemini API error (attempt %d): %s", attempt, exc)
                    break

                delay = config.GEMINI_BASE_BACKOFF_SEC * (2 ** (attempt - 1)) + random.uniform(
                    0.2, 0.8
                )
                logger.warning(
                    "Gemini rate limit / transient error (attempt %d/%d). Retrying in %.1fs...",
                    attempt,
                    config.GEMINI_MAX_RETRIES,
                    delay,
                )
                time.sleep(delay)

        raise RuntimeError(f"Gemini API call failed: {last_exc}") from last_exc

    def generate_text(
        self,
        prompt: str,
        system_instruction: Optional[str] = None,
        json_mode: bool = False,
        temperature: float = 0.4,
        memory: Optional[ConversationMemory] = None,
    ) -> str:
        """Generate text (or JSON string) from a text prompt."""
        full_prompt = (memory.format_context() + prompt) if memory else prompt
        if self.mock_mode:
            reply = self._mock_response(full_prompt, json_mode=json_mode, has_image=False)
        else:
            cfg_kwargs: dict[str, Any] = {"temperature": temperature}
            if system_instruction:
                cfg_kwargs["system_instruction"] = system_instruction
            if json_mode:
                cfg_kwargs["response_mime_type"] = "application/json"

            gen_config = self._types.GenerateContentConfig(**cfg_kwargs)
            reply = self._call_with_retry(
                lambda: self._client.models.generate_content(
                    model=self.model,
                    contents=full_prompt,
                    config=gen_config,
                )
            )

        if memory is not None and not json_mode:
            memory.add("User", prompt)
            memory.add("Robot", reply)
        return reply

    def analyze_image(
        self,
        image: ImageInput,
        prompt: str,
        system_instruction: Optional[str] = None,
        json_mode: bool = False,
        temperature: float = 0.3,
        memory: Optional[ConversationMemory] = None,
    ) -> str:
        """Analyze an image (OpenCV BGR array or PIL Image) with a text prompt."""
        full_prompt = (memory.format_context() + prompt) if memory else prompt
        if self.mock_mode:
            reply = self._mock_response(full_prompt, json_mode=json_mode, has_image=True)
        else:
            pil_img = self._to_pil(image)
            cfg_kwargs: dict[str, Any] = {"temperature": temperature}
            if system_instruction:
                cfg_kwargs["system_instruction"] = system_instruction
            if json_mode:
                cfg_kwargs["response_mime_type"] = "application/json"

            gen_config = self._types.GenerateContentConfig(**cfg_kwargs)
            reply = self._call_with_retry(
                lambda: self._client.models.generate_content(
                    model=self.model,
                    contents=[pil_img, full_prompt],
                    config=gen_config,
                )
            )

        if memory is not None:
            memory.add("Observation", prompt[:180])
            memory.add("Analysis", reply[:240])
        return reply

    def generate_json(
        self,
        prompt: str,
        system_instruction: Optional[str] = None,
        image: Optional[ImageInput] = None,
        memory: Optional[ConversationMemory] = None,
    ) -> dict[str, Any]:
        """Convenience wrapper that extracts and parses JSON cleanly."""
        if image is not None:
            raw = self.analyze_image(
                image=image,
                prompt=prompt,
                system_instruction=system_instruction,
                json_mode=True,
                memory=memory,
            )
        else:
            raw = self.generate_text(
                prompt=prompt,
                system_instruction=system_instruction,
                json_mode=True,
                memory=memory,
            )

        cleaned = raw.strip()
        if cleaned.startswith("```"):
            cleaned = cleaned.split("\n", 1)[-1]
            if cleaned.endswith("```"):
                cleaned = cleaned[:-3]
        cleaned = cleaned.strip()

        # Fallback: extract first JSON object if model wrapped text around it
        if not cleaned.startswith("{"):
            start = cleaned.find("{")
            end = cleaned.rfind("}")
            if start != -1 and end > start:
                cleaned = cleaned[start : end + 1]
        return json.loads(cleaned)

    # -------------------------------------------------------------------------
    # Intelligent Offline Mock Responses (for zero-key PC simulation testing)
    # -------------------------------------------------------------------------
    @staticmethod
    def _mock_response(prompt: str, json_mode: bool, has_image: bool) -> str:
        p = prompt.lower()
        if json_mode:
            if "syllabus" in p or "schedule" in p:
                return json.dumps(
                    {
                        "course_title": "Introduction to Embedded Systems & Robotics (Mock)",
                        "days": [
                            {
                                "day": 1,
                                "topic": "Microcontrollers vs Single-Board Computers",
                                "key_points": [
                                    "Raspberry Pi 5 runs a full Linux OS on ARM Cortex-A76.",
                                    "Microcontrollers excel at deterministic real-time I/O.",
                                    "Always match 3.3V logic levels to protect Pi 5 GPIO pins.",
                                ],
                                "quiz_question": "Why should you never connect a 5V signal directly to a Raspberry Pi 5 GPIO pin?",
                            },
                            {
                                "day": 2,
                                "topic": "DC Motors, H-Bridges & PWM",
                                "key_points": [
                                    "H-bridges allow bidirectional DC motor control.",
                                    "PWM varies average voltage by changing duty cycle.",
                                ],
                                "quiz_question": "What does a 50% PWM duty cycle do to a DC motor?",
                            },
                        ],
                    }
                )
            if "component" in p or "lab" in p or "inventory" in p:
                return json.dumps(
                    {
                        "intent": "component_request",
                        "items": [
                            {"name": "220 ohm resistor", "quantity": 2},
                            {"name": "red led", "quantity": 1},
                        ],
                        "safety_note": "Always place the 220 ohm resistor in series with the LED.",
                        "reply": "Got it! I will fetch two 220 ohm resistors and one red LED from Shelf A1 and A2.",
                    }
                )
            if has_image and ("circuit" in p or "breadboard" in p or "debug" in p):
                return json.dumps(
                    {
                        "components_detected": ["breadboard", "LED", "resistor", "jumper wires"],
                        "safety_warnings": ["Ensure power supply is disconnected before moving wires."],
                        "issues_found": [
                            "LED cathode (short leg) may not be connected to the common GND rail."
                        ],
                        "steps": [
                            "Verify the long leg (anode) of the LED connects through the 220 ohm resistor to 3.3V.",
                            "Confirm the short leg (cathode) is plugged into the same breadboard row as the ground jumper.",
                            "Re-apply power and tell me 'check again' so I can re-inspect the circuit.",
                        ],
                        "resolved": False,
                    }
                )
            if has_image and ("exam" in p or "proctor" in p or "malpractice" in p):
                return json.dumps(
                    {
                        "suspicious": True,
                        "confidence": 0.72,
                        "reason": "Simulated verification: subject head angle turned sharply toward adjacent desk.",
                    }
                )
            return json.dumps({"status": "ok", "mock": True})

        if has_image:
            return (
                "[MOCK GEMINI VISION] Image analyzed. Check your breadboard ground rail "
                "and resistor continuity, then show me the circuit again."
            )
        return (
            "[MOCK GEMINI] Great question! On a Raspberry Pi 5, GPIO pins operate at 3.3 volts, "
            "and PWM controls motor speed by rapidly switching power on and off."
        )
