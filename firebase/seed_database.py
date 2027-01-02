"""
Seeds / updates Firebase Realtime Database (`/robot/*`) with the complete
real-time Robot Status, Full Controls, Config, Enrollment Status, and Command
structure — while PRESERVING existing `/users`, `/robot/logs`, `/robot/attendance`,
`/robot/live_camera`, `/robot/head_state`, and `/robot/location`.

Usage (from repo root):
  python firebase/seed_database.py            # Generates payload & updates live Firebase RTDB
  python firebase/seed_database.py --dry-run  # Prints JSON payload without uploading
"""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
import tempfile
import time
from datetime import date, datetime, timezone
from pathlib import Path
from typing import Any, Dict

PROJECT_ID = "classroom-ai-robot-saj01"


def now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def build_robot_status_payload(
    location: str = "1st Year",
    state: str = "IDLE",
    updated_at: str | None = None,
) -> Dict[str, Any]:
    ts = updated_at or now_iso()
    return {
        "state": state,
        "current_location": location,
        "uptime_sec": 0.0,
        "simulation_mode": True,
        "gemini_mock": False,
        "language_mode": "auto",
        "tamil_voice": "ta-IN-PallaviNeural",
        "english_voice": "en-IN-NeerjaNeural",
        "enable_research": True,
        "obstacle_avoidance": True,
        "ultrasonic_cm": None,
        "updated_at": ts,
        "motors": {
            "drive_direction": "STOPPED",
            "active_drive_speed": 0.0,
            "left_pwm": 0.0,
            "right_pwm": 0.0,
            "pan_angle_deg": 0.0,
            "chin_angle_deg": 0.0,
            "chin_state": "CENTER",
            "is_sweeping": False,
            "estop_active": False,
            "drive_speed": 0.65,
            "devices": {
                "left_drive": {"speed": 0.0, "direction": "STOPPED"},
                "right_drive": {"speed": 0.0, "direction": "STOPPED"},
                "head_lift": {"speed": 0.0, "direction": "STOPPED"},
                "pan_servo": {"angle_deg": 0.0},
                "chin_servo": {"angle_deg": 0.0},
            },
        },
        "controls": {
            "active_mode": state,
            "current_location": location,
            "drive_direction": "STOPPED",
            "drive_speed_pct": 65,
            "turn_speed_pct": 55,
            "patrol_speed_pct": 45,
            "active_drive_speed": 0.0,
            "left_motor_pwm": 0.0,
            "right_motor_pwm": 0.0,
            "pan_angle_deg": 0.0,
            "chin_angle_deg": 0.0,
            "chin_state": "CENTER",
            "is_sweeping": False,
            "estop_active": False,
            "obstacle_avoidance": True,
            "path_blocked": False,
            "obstacle_reason": "clear",
            "left_clearance": 1.0,
            "center_clearance": 1.0,
            "right_clearance": 1.0,
            "camera_active": True,
            "autofocus_enabled": True,
            "language_mode": "auto",
            "tamil_voice": "ta-IN-PallaviNeural",
            "english_voice": "en-IN-NeerjaNeural",
            "enable_research": True,
            "last_action": "ready",
            "last_action_at": ts,
            "last_announcement": "",
        },
        "system": {
            "cpu_temp_c": 0.0,
            "overheating": False,
            "cpu_pct": 0.0,
            "ram_pct": 0.0,
            "disk_pct": 0.0,
            "wifi_rssi_dbm": 0,
            "wifi_signal_pct": 0,
        },
        "battery": {
            "available": False,
            "voltage": 0.0,
            "battery_pct": 0.0,
            "low_battery": False,
        },
    }


def build_robot_patch_payload(location: str = "1st Year") -> Dict[str, Any]:
    """Build non-destructive patch under `/robot` with all full-control & status nodes."""
    ts = now_iso()
    # Stale epoch timestamp (-10 min) so robot replay protection won't auto-fire seeded commands on boot
    stale_ms = int(time.time() * 1000) - 10 * 60 * 1000
    today = date.today().isoformat()

    return {
        "status": build_robot_status_payload(location=location, state="IDLE", updated_at=ts),
        "config": {
            "default_drive_speed": 0.65,
            "turn_speed": 0.55,
            "patrol_speed": 0.45,
            "head_lift_speed": 0.75,
            "head_lift_up_sec": 2.5,
            "head_lift_down_sec": 2.3,
            "servo_step_deg": 30,
            "chin_up_angle": 30.0,
            "chin_down_angle": -30.0,
            "lab_bench_drive_sec": 3.0,
            "manual_drive_timeout_sec": 3.0,
            "language_mode": "auto",
            "tamil_voice": "ta-IN-PallaviNeural",
            "english_voice": "en-IN-NeerjaNeural",
            "enable_research": True,
            "obstacle_avoidance_enabled": True,
            "obstacle_backup_sec": 0.8,
        },
        "command": {
            "mode": "IDLE",
            "location": location,
            "timestamp": stale_ms,
        },
        "command_ack": {
            "mode": "IDLE",
            "status": "ready",
            "timestamp": ts,
        },
        "manual_control": {
            "action": "stop",
            "speed": 0.65,
            "angle": 0.0,
            "text": "",
            "enabled": True,
            "location": location,
            "drive_direction": "STOPPED",
            "drive_speed": 0.65,
            "pan_angle_deg": 0.0,
            "chin_angle_deg": 0.0,
            "chin_state": "CENTER",
            "head_lift": "DOWN",
            "obstacle_avoidance": True,
            "live_camera_enabled": True,
            "estop_active": False,
            "sweep_active": False,
            "last_camera_action": "none",
            "last_announcement": "",
            "last_updated_by": "system",
            "timestamp": stale_ms,
        },
        "enrollment_status": {
            "student_id": "",
            "name": "",
            "class_year": location,
            "step": 0,
            "total_steps": 3,
            "pose": "idle",
            "status": "IDLE",
            "instruction": "Select a student and click Enroll to open the robot camera (1. Blink Straight, 2. Turn Left, 3. Turn Right).",
            "captured_poses": [],
            "attempt": 1,
            "request_timestamp": 0,
            "updated_at": ts,
        },
        "attendance_summary": {
            "window_start": today,
            "window_end": today,
            "low_attendance_threshold_pct": 75.0,
            "total_students_tracked": 0,
            "low_attendance_count": 0,
            "updated_at": ts,
        },
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Seed full real-time controls & status into Firebase RTDB")
    parser.add_argument("--dry-run", action="store_true", help="Print JSON payload without uploading")
    parser.add_argument("--project", default=PROJECT_ID, help="Firebase project ID")
    args = parser.parse_args()

    payload = build_robot_patch_payload()
    if args.dry_run:
        print(json.dumps({"robot": payload}, indent=2))
        return 0

    with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as tmp:
        json.dump(payload, tmp, indent=2)
        tmp_path = Path(tmp.name)

    try:
        cmd = [
            "npx.cmd" if sys.platform == "win32" else "npx",
            "-y",
            "firebase-tools@latest",
            "database:update",
            "/robot",
            str(tmp_path),
            "--project",
            args.project,
            "--force",
            "--non-interactive",
        ]
        res = subprocess.run(cmd, check=False)
        return res.returncode
    finally:
        tmp_path.unlink(missing_ok=True)


if __name__ == "__main__":
    sys.exit(main())
