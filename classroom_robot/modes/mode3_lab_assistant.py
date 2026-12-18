"""
Mode 3: Voice Component Request, Lab Assistant Navigation & Delivery Flow.

Upgrades:
  - Per-shelf route timing (`drive_sec`) from `data/lab_inventory.json`
  - Fuzzy keyword inventory fallback if Gemini is unreachable
  - Uploads structured delivery records to Firebase `/robot/deliveries`
"""

from __future__ import annotations

import json
from typing import Any, Dict, List

import config
from modes import BaseMode, RobotContext

INVENTORY_PATH = config.DATA_DIR / "lab_inventory.json"


class LabAssistantMode(BaseMode):
    NAME = "LAB_ASSISTANT"

    def __init__(self, ctx: RobotContext) -> None:
        super().__init__(ctx)
        self.inventory = self._load_or_init_inventory()

    def _load_or_init_inventory(self) -> Dict[str, Dict[str, Any]]:
        if not INVENTORY_PATH.exists():
            INVENTORY_PATH.write_text(
                json.dumps(config.DEFAULT_LAB_INVENTORY, indent=2), encoding="utf-8"
            )
            return dict(config.DEFAULT_LAB_INVENTORY)
        try:
            return json.loads(INVENTORY_PATH.read_text(encoding="utf-8"))
        except Exception:
            return dict(config.DEFAULT_LAB_INVENTORY)

    def _save_inventory(self) -> None:
        INVENTORY_PATH.write_text(json.dumps(self.inventory, indent=2), encoding="utf-8")

    def _fallback_parse_request(self, text: str) -> Dict[str, Any]:
        """Simple offline keyword matcher if Gemini parsing fails."""
        low = text.lower()
        found = [
            {"name": key, "quantity": 1}
            for key in self.inventory
            if key in low or any(tok in low for tok in key.split() if len(tok) > 3)
        ]
        return {
            "intent": "component_request" if found else "other",
            "items": found[:4],
            "safety_note": "Double-check polarity and voltage ratings before powering your circuit.",
            "reply": "",
        }

    def run(self) -> None:
        self.reset()
        self.logger.info("Starting Mode 3: Autonomous Lab Assistant.")
        self.ctx.cloud.upload_log("INFO", self.NAME, "Lab assistant mode started.")
        self.ctx.audio.speak(
            "Lab assistant ready. Which electronic components do you need?", blocking=True
        )

        request_text = self.ctx.audio.listen(
            prompt_hint="Say component request (e.g. 'Bring me two 220 ohm resistors and a red LED')",
            timeout=8.0,
        )
        if not request_text or self.stop_event.is_set():
            self.ctx.audio.speak("No component request heard. Returning to idle.", blocking=True)
            return

        # Parse request with Gemini (with offline fallback)
        prompt = (
            "You are a robotics lab assistant robot. Parse the student's spoken component request "
            "against the available lab inventory below. Return strictly JSON:\n"
            '{"intent": "component_request|other", "items": [{"name": str, "quantity": int}], '
            '"safety_note": str, "reply": str}\n\n'
            f"INVENTORY: {json.dumps(list(self.inventory.keys()))}\n"
            f"STUDENT REQUEST: {request_text}"
        )
        try:
            parsed = self.ctx.gemini.generate_json(
                prompt=prompt,
                system_instruction="Match requested items to the closest inventory names accurately.",
            )
        except Exception as exc:
            self.logger.warning("Gemini lab parser failed (%s); using offline matcher.", exc)
            parsed = self._fallback_parse_request(request_text)

        items: List[Dict[str, Any]] = parsed.get("items", [])
        safety_note: str = parsed.get("safety_note", "")
        reply: str = parsed.get("reply", "")

        if not items:
            self.ctx.audio.speak(
                reply or "I did not detect any specific lab components in your request.",
                blocking=True,
            )
            return

        # Check stock, shelves, and max route distance
        shelves_needed: List[str] = []
        unavailable: List[str] = []
        delivered_items: List[Dict[str, Any]] = []
        route_drive_sec = config.MOTION.lab_bench_drive_sec

        for item in items:
            key = str(item.get("name", "")).lower().strip()
            qty = max(1, int(item.get("quantity", 1)))
            inv_entry = self.inventory.get(key)
            if inv_entry and int(inv_entry.get("qty", 0)) >= qty:
                shelves_needed.append(f"{qty}x {key} ({inv_entry['shelf']})")
                delivered_items.append({"name": key, "quantity": qty, "shelf": inv_entry["shelf"]})
                route_drive_sec = max(
                    route_drive_sec, float(inv_entry.get("drive_sec", route_drive_sec))
                )
            else:
                unavailable.append(key)

        if unavailable:
            self.ctx.audio.speak(
                f"Note: the following items are not in stock: {', '.join(unavailable)}.",
                blocking=True,
            )
        if not shelves_needed:
            self.ctx.audio.speak(
                "None of the requested components are available right now.", blocking=True
            )
            return

        summary = ", ".join(shelves_needed)
        self.ctx.audio.speak(reply or f"Fetching {summary} from the storage bench.", blocking=True)
        self.ctx.cloud.upload_log("INFO", self.NAME, f"Dispatching delivery: {summary}")

        # Autonomous Navigation: Desk -> Storage Bench
        if not self._navigate_to_storage(route_drive_sec):
            return

        # Pickup confirmation at storage bench
        self.ctx.audio.speak(
            f"Arrived at storage bench. Please place {summary} on my tray and say 'loaded'.",
            blocking=True,
        )
        confirm = self.ctx.audio.listen(
            prompt_hint="Say 'loaded' (or press Enter in sim) once items are on tray",
            timeout=10.0,
        )
        if self.stop_event.is_set():
            return
        self.logger.info("Pickup confirmation received: %r", confirm or "auto-confirmed")

        # Update inventory counts
        for d in delivered_items:
            key = d["name"]
            self.inventory[key]["qty"] = max(0, int(self.inventory[key]["qty"]) - d["quantity"])
        self._save_inventory()

        # Autonomous Navigation: Storage Bench -> Student Desk
        if not self._navigate_to_student(route_drive_sec):
            return

        delivery_msg = f"Delivery arrived! Here are your components: {summary}."
        if safety_note:
            delivery_msg += f" Safety reminder: {safety_note}"
        self.ctx.audio.speak(delivery_msg, blocking=True)
        self.ctx.cloud.upload_delivery(
            {
                "request_text": request_text,
                "items": delivered_items,
                "safety_note": safety_note,
                "status": "DELIVERED",
            }
        )
        self.ctx.cloud.upload_log("INFO", self.NAME, f"Delivered: {summary}")

    def _navigate_to_storage(self, drive_sec: float) -> bool:
        self.logger.info("Navigating to lab storage bench with obstacle avoidance (%.1fs)...", drive_sec)
        if not self.ctx.navigator.navigate_to_target(
            drive_sec, stop_event=self.stop_event
        ):
            return False
        if not self.ctx.motors.drive_for_duration(
            "right", config.MOTION.lab_turn_90_sec, stop_event=self.stop_event
        ):
            return False
        return True

    def _navigate_to_student(self, drive_sec: float) -> bool:
        self.logger.info("Navigating back to student workstation with obstacle avoidance (%.1fs)...", drive_sec)
        if not self.ctx.motors.drive_for_duration(
            "left", config.MOTION.lab_turn_90_sec * 2.0, stop_event=self.stop_event
        ):
            return False
        if not self.ctx.navigator.navigate_to_target(
            drive_sec, stop_event=self.stop_event
        ):
            return False
        return True
