"""
Mode 4: Camera-based Visual Circuit Analysis & Step-by-Step Debugging Loop.

Upgrades:
  - Uses `capture_sharpest_frame()` (Laplacian blur check) after Pi Cam Module 3 autofocus
  - Multi-turn `ConversationMemory` across inspection rounds so Gemini remembers prior fixes
  - Priority TTS for critical electrical safety warnings
  - Uploads structured diagnosis + Base64 thumbnail to Firebase `/robot/circuit_debug`
"""

from __future__ import annotations

from datetime import datetime
from typing import Any, Dict, List

import config
from core.gemini_client import ConversationMemory
from modes import BaseMode, RobotContext

SYSTEM_PROMPT = (
    "You are an expert electrical engineering lab instructor inspecting a student's "
    "breadboard or electronics circuit via a robot camera. Prioritize electrical safety "
    "(short circuits, reversed electrolytic capacitors/LEDs, 5V on 3.3V pins, missing "
    "current-limiting resistors). Be concise, practical, and speakable."
)


class CircuitDebugMode(BaseMode):
    NAME = "CIRCUIT_DEBUG"

    def __init__(self, ctx: RobotContext) -> None:
        super().__init__(ctx)
        self._memory = ConversationMemory(max_turns=8)

    def run(self) -> None:
        self.reset()
        self._memory.clear()
        self.logger.info("Starting Mode 4: Visual Circuit Debugger.")
        self.ctx.cloud.upload_log("INFO", self.NAME, "Circuit debugging session started.")

        self.ctx.motors.center_head(stop_event=self.stop_event)
        self.ctx.audio.speak(
            "Circuit debugger ready. Please hold your breadboard steadily in front of my camera "
            "and tell me what problem you are seeing.",
            blocking=True,
        )

        symptom = self.ctx.audio.listen(
            prompt_hint="Describe circuit issue in Tamil or English (e.g. 'My LED is not lighting up')",
            timeout=8.0,
            gemini_client=self.ctx.gemini,
        )
        if self.stop_event.is_set():
            return
        symptom = symptom or "General circuit inspection requested."

        max_rounds = 5
        for round_num in range(1, max_rounds + 1):
            if self.stop_event.is_set():
                return

            self.ctx.audio.speak(
                f"Capturing circuit image for analysis, round {round_num}. Hold steady.",
                blocking=True,
            )
            self.ctx.camera.trigger_autofocus()
            frame = self.ctx.camera.capture_sharpest_frame(samples=3, delay_sec=0.08)

            ts = datetime.now().strftime("%Y%m%d_%H%M%S")
            snap_path = self.ctx.camera.save_snapshot(
                config.LOGS_DIR / f"circuit_round{round_num}_{ts}.jpg", frame
            )
            thumb_b64 = self.ctx.camera.encode_base64_thumbnail(frame)

            prompt = (
                f"Student's reported issue: {symptom}\n"
                f"Inspection round: {round_num}.\n"
                "Inspect the circuit image and return strictly JSON:\n"
                "{\n"
                '  "components_detected": [str],\n'
                '  "safety_warnings": [str],\n'
                '  "issues_found": [str],\n'
                '  "steps": [str],\n'
                '  "resolved": bool\n'
                "}\n"
                "Keep each step to 1-2 short spoken sentences."
            )

            try:
                diagnosis: Dict[str, Any] = self.ctx.gemini.generate_json(
                    prompt=prompt,
                    system_instruction=SYSTEM_PROMPT,
                    image=frame,
                    memory=self._memory,
                )
            except Exception as exc:
                self.logger.error("Gemini Vision circuit analysis failed: %s", exc)
                self.ctx.audio.speak(
                    "I encountered an error analyzing the circuit image. Please try again.",
                    blocking=True,
                )
                return

            self.logger.info("Circuit diagnosis (round %d): %s", round_num, diagnosis)
            self.ctx.cloud.upload_circuit_debug(
                {
                    "round": round_num,
                    "symptom": symptom,
                    "snapshot_file": snap_path.name,
                    "thumbnail_b64": thumb_b64,
                    "diagnosis": diagnosis,
                }
            )

            # 1. Speak safety warnings immediately with high priority
            warnings: List[str] = diagnosis.get("safety_warnings", [])
            for warn in warnings:
                if self.stop_event.is_set():
                    return
                self.ctx.audio.speak(
                    f"Safety warning: {warn}", blocking=True, priority=True
                )

            if diagnosis.get("resolved"):
                self.ctx.audio.speak(
                    "Your circuit looks properly wired now! Great work.", blocking=True
                )
                return

            # 2. Announce detected issues
            issues: List[str] = diagnosis.get("issues_found", [])
            if issues:
                self.ctx.audio.speak(
                    "Here is what I noticed: " + " ".join(issues[:2]), blocking=True
                )

            # 3. Walk through debugging steps one-by-one
            steps: List[str] = diagnosis.get("steps", [])
            for idx, step in enumerate(steps, start=1):
                if self.stop_event.is_set():
                    return
                self.ctx.audio.speak(f"Step {idx}: {step}", blocking=True)
                ack = self.ctx.audio.listen(
                    prompt_hint=f"After Step {idx}: say 'next', 'check again', or 'done'",
                    timeout=7.0,
                )
                if ack:
                    low = ack.lower()
                    if any(w in low for w in ("done", "fixed", "exit", "stop", "works")):
                        self.ctx.audio.speak(
                            "Awesome! Glad your circuit is working. Exiting debugger.",
                            blocking=True,
                        )
                        return
                    if "check" in low or "again" in low:
                        break

            # Ask whether to re-inspect
            if round_num < max_rounds and not self.stop_event.is_set():
                follow_up = self.ctx.audio.listen(
                    prompt_hint="Say 'check again' to re-scan the circuit, or 'exit' to finish",
                    timeout=7.0,
                )
                if not follow_up or any(
                    w in follow_up.lower() for w in ("exit", "stop", "done", "no", "fixed")
                ):
                    self.ctx.audio.speak(
                        "Closing circuit debugger. Good luck with your lab!", blocking=True
                    )
                    return
                symptom = f"Follow-up after adjustments: {follow_up}"
