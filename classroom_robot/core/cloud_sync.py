"""
Firebase Realtime Database Cloud Sync & Mobile App Bridge.

Upgrades:
  - Non-blocking background upload queue so slow Wi-Fi never blocks motors/vision
  - Automatic offline retry buffer for critical attendance & malpractice alerts
  - Command acknowledgement (`/robot/command_ack`) for mobile app UI feedback
  - Supports lightweight REST (`requests`), optional `firebase-admin`, and local JSONL mock
"""

from __future__ import annotations

import calendar
import json
import logging
import queue
import threading
import time
from datetime import date, datetime, timezone
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional

import requests

import config
from core.firebase_auth import FirebaseRestAuth

logger = logging.getLogger("robot.cloud")


def subtract_months(ref_date: date, months: int = 1) -> date:
    """Return the date exactly `months` calendar months before `ref_date`."""
    total_months = ref_date.year * 12 + (ref_date.month - 1) - max(1, months)
    year = total_months // 12
    month = (total_months % 12) + 1
    last_day = calendar.monthrange(year, month)[1]
    return date(year, month, min(ref_date.day, last_day))


def parse_attendance_date_key(key: str) -> Optional[date]:
    """Parse a Firebase attendance date key (`YYYY-MM-DD`, `DD/MM/YYYY`, or `DD-MM-YYYY`)."""
    raw = str(key).strip()
    for fmt in ("%Y-%m-%d", "%d/%m/%Y", "%d-%m-%Y"):
        try:
            return datetime.strptime(raw, fmt).date()
        except ValueError:
            continue
    return None


class CloudSyncManager:
    """Async background cloud listener & telemetry uploader for mobile app integration."""

    def __init__(self) -> None:
        self.firebase_url: str = config.FIREBASE_URL.rstrip("/")
        self.auth_token: str = config.FIREBASE_AUTH_TOKEN
        self.enabled: bool = bool(self.firebase_url)
        self._auth: Optional[FirebaseRestAuth] = None
        if config.ROBOT_AUTH_EMAIL and config.ROBOT_AUTH_PASSWORD:
            self._auth = FirebaseRestAuth(
                config.FIREBASE_API_KEY, config.ROBOT_AUTH_EMAIL, config.ROBOT_AUTH_PASSWORD
            )
        self._admin_db: Any = None
        self._mock_log_path: Path = config.LOGS_DIR / "cloud_mock.jsonl"

        self._stop_event = threading.Event()
        self._poll_thread: Optional[threading.Thread] = None
        self._upload_queue: queue.Queue[tuple[str, str, Any, bool]] = queue.Queue(maxsize=256)
        self._retry_buffer: List[tuple[str, str, Any]] = []
        self._upload_thread: Optional[threading.Thread] = None
        self._retention_thread: Optional[threading.Thread] = None
        self._last_retention_date: Optional[date] = None

        # Callbacks registered by main.py
        self.on_command: Optional[Callable[[Dict[str, Any]], None]] = None
        self.on_manual_control: Optional[Callable[[Dict[str, Any]], None]] = None
        self.on_config_update: Optional[Callable[[Dict[str, Any]], None]] = None
        self.on_syllabus_update: Optional[Callable[[Dict[str, Any]], None]] = None
        self.on_location_update: Optional[Callable[[str], None]] = None
        self.on_enroll_request: Optional[Callable[[Dict[str, Any]], None]] = None

        self._last_command_ts: Any = None
        self._last_manual_ts: Any = None
        self._last_config_hash: str = ""
        self._last_syllabus_hash: str = ""
        self._last_location_val: str = ""
        self._last_enroll_ts: Any = None

        self._init_backend()

    def _init_backend(self) -> None:
        if not self.enabled:
            logger.info(
                "CloudSyncManager: FIREBASE_URL not set; running in LOCAL MOCK mode (%s).",
                self._mock_log_path,
            )
            return

        if config.FIREBASE_CREDENTIALS_PATH and Path(config.FIREBASE_CREDENTIALS_PATH).is_file():
            try:
                import firebase_admin
                from firebase_admin import credentials, db

                if not firebase_admin._apps:
                    cred = credentials.Certificate(config.FIREBASE_CREDENTIALS_PATH)
                    firebase_admin.initialize_app(cred, {"databaseURL": self.firebase_url})
                self._admin_db = db
                logger.info("CloudSyncManager: Connected via firebase-admin SDK.")
                return
            except Exception as exc:
                logger.warning(
                    "firebase-admin init failed (%s); falling back to Firebase REST API.", exc
                )

        logger.info("CloudSyncManager: Connected via Firebase REST API (%s).", self.firebase_url)

    # -------------------------------------------------------------------------
    # Low-Level REST / Admin Read-Write Helpers
    # -------------------------------------------------------------------------
    def _rest_url(self, path: str) -> str:
        clean = path.strip("/")
        url = f"{self.firebase_url}/{clean}.json"
        token = self._auth.get_token() if self._auth is not None else self.auth_token
        if token:
            url += f"?auth={token}"
        return url

    def get_node(self, path: str) -> Any:
        if not self.enabled:
            return None
        try:
            if self._admin_db is not None:
                return self._admin_db.reference(path).get()
            resp = requests.get(self._rest_url(path), timeout=5.0)
            if resp.status_code in (401, 403) and self._auth is not None:
                self._auth.invalidate()
                resp = requests.get(self._rest_url(path), timeout=5.0)
            resp.raise_for_status()
            return resp.json()
        except Exception as exc:
            logger.debug("Cloud GET %s failed: %s", path, exc)
            return None

    def delete_node(self, path: str) -> bool:
        if not self.enabled:
            self._write_mock("DELETE", path, None)
            return True
        try:
            if self._admin_db is not None:
                self._admin_db.reference(path).delete()
                return True
            resp = requests.delete(self._rest_url(path), timeout=5.0)
            if resp.status_code in (401, 403) and self._auth is not None:
                self._auth.invalidate()
                resp = requests.delete(self._rest_url(path), timeout=5.0)
            resp.raise_for_status()
            return True
        except Exception as exc:
            logger.debug("Cloud DELETE %s failed: %s", path, exc)
            return False

    def _send_now(self, op: str, path: str, payload: Any) -> bool:
        if not self.enabled:
            self._write_mock(op, path, payload)
            return True
        try:
            if self._admin_db is not None:
                ref = self._admin_db.reference(path)
                if op == "SET":
                    ref.set(payload)
                else:
                    ref.push(payload)
                return True
            req_fn = requests.put if op == "SET" else requests.post
            resp = req_fn(self._rest_url(path), json=payload, timeout=5.0)
            if resp.status_code in (401, 403) and self._auth is not None:
                self._auth.invalidate()
                resp = req_fn(self._rest_url(path), json=payload, timeout=5.0)
            resp.raise_for_status()
            return True
        except Exception as exc:
            logger.debug("Cloud %s %s failed: %s", op, path, exc)
            return False

    def _enqueue_upload(self, op: str, path: str, payload: Any, critical: bool = False) -> None:
        if self._upload_thread is None or not self._upload_thread.is_alive():
            self._send_now(op, path, payload)
            return
        try:
            self._upload_queue.put_nowait((op, path, payload, critical))
        except queue.Full:
            if critical:
                self._retry_buffer.append((op, path, payload))
            logger.warning("Cloud upload queue full; dropped non-critical item for %s", path)

    def _write_mock(self, op: str, path: str, payload: Any) -> None:
        record = {
            "ts": datetime.now(timezone.utc).isoformat(),
            "op": op,
            "path": path,
            "payload": payload,
        }
        try:
            with self._mock_log_path.open("a", encoding="utf-8") as f:
                f.write(json.dumps(record, default=str) + "\n")
        except Exception:
            pass

    # -------------------------------------------------------------------------
    # High-Level Non-Blocking Telemetry Uploaders
    # -------------------------------------------------------------------------
    def upload_status(self, status_data: Dict[str, Any]) -> None:
        payload = {
            **status_data,
            "updated_at": datetime.now(timezone.utc).isoformat(),
            "simulation_mode": config.SIMULATION_MODE,
        }
        self._enqueue_upload("SET", "robot/status", payload, critical=False)

    def upload_location(self, location: str) -> None:
        clean = str(location).strip() or config.ROBOT_DEFAULT_LOCATION
        self._last_location_val = clean
        payload = {
            "current_location": clean,
            "available_classes": list(config.CLASSROOM_LOCATIONS),
            "updated_at": datetime.now(timezone.utc).isoformat(),
        }
        self._enqueue_upload("SET", "robot/location", payload, critical=False)

    def upload_head_state(self, state: str) -> None:
        """Persist head position in `/robot/head_state` (separate from `/robot/status`)."""
        clean = str(state).strip().upper()
        if clean not in ("UP", "DOWN"):
            return
        payload = {
            "state": clean,
            "is_up": clean == "UP",
            "updated_at": datetime.now(timezone.utc).isoformat(),
        }
        self._enqueue_upload("SET", "robot/head_state", payload, critical=False)

    def get_persisted_head_state(self) -> Optional[str]:
        """Read `/robot/head_state` from Firebase so an already-UP head stays UP."""
        data = self.get_node("robot/head_state")
        if isinstance(data, dict):
            state = str(data.get("state", "")).strip().upper()
            if state in ("UP", "DOWN"):
                return state
            if data.get("is_up") is True:
                return "UP"
        elif isinstance(data, str) and data.strip().upper() in ("UP", "DOWN"):
            return data.strip().upper()
        return None

    def get_enroll_decision(self) -> Optional[Dict[str, Any]]:
        """Staff decision (accept / reattempt / cancel) for the live Face ID review."""
        data = self.get_node("robot/enroll_decision")
        return data if isinstance(data, dict) else None

    def get_persisted_location(self) -> Optional[str]:
        """Read `/robot/location` from Firebase if already set."""
        data = self.get_node("robot/location")
        if isinstance(data, dict):
            loc = str(data.get("current_location", "")).strip()
            return loc or None
        if isinstance(data, str) and data.strip():
            return data.strip()
        return None

    def upload_command_ack(self, mode: str, status: str = "accepted") -> None:
        self._enqueue_upload(
            "SET",
            "robot/command_ack",
            {
                "mode": mode,
                "status": status,
                "timestamp": datetime.now(timezone.utc).isoformat(),
            },
            critical=False,
        )

    def upload_log(self, level: str, mode: str, message: str) -> None:
        self._enqueue_upload(
            "PUSH",
            "robot/logs",
            {
                "timestamp": datetime.now(timezone.utc).isoformat(),
                "level": level,
                "mode": mode,
                "message": message,
            },
            critical=False,
        )

    def upload_attendance(
        self,
        date_str: str,
        records: list[Dict[str, Any]],
        absent: Optional[list[Dict[str, Any]]] = None,
        location: Optional[str] = None,
    ) -> None:
        payload: Dict[str, Any] = {
            "date": date_str,
            "total_present": len(records),
            "total_absent": len(absent or []),
            "present": records,
            "absent": absent or [],
            "uploaded_at": datetime.now(timezone.utc).isoformat(),
        }
        if location:
            payload["location"] = location
        self._enqueue_upload(
            "SET",
            f"robot/attendance/{date_str}",
            payload,
            critical=True,
        )
        # Immediately enforce rolling 1-month retention window & refresh monthly % summary
        parsed_ref = parse_attendance_date_key(date_str) or date.today()
        self.prune_old_attendance(reference_date=parsed_ref)
        self.compute_and_upload_monthly_summary(reference_date=parsed_ref)

    def compute_and_upload_monthly_summary(
        self, reference_date: Optional[date] = None
    ) -> Dict[str, Any]:
        """
        Aggregate rolling 1-month attendance across `/robot/attendance` into
        per-student percentages and `< 75%` low-attendance alerts at `/robot/attendance_summary`.
        """
        today = reference_date or date.today()
        cutoff = subtract_months(today, config.ATTENDANCE_RETENTION_MONTHS)
        data = self.get_node("robot/attendance") if self.enabled else None

        stats: Dict[str, Dict[str, Any]] = {}
        if isinstance(data, dict):
            for date_key, day_obj in sorted(data.items()):
                entry_date = parse_attendance_date_key(date_key)
                if entry_date is None or entry_date < cutoff or not isinstance(day_obj, dict):
                    continue
                loc = str(day_obj.get("location", ""))
                for status_key, field in (("present", "days_present"), ("absent", "days_absent")):
                    records = day_obj.get(status_key)
                    if not isinstance(records, list):
                        continue
                    for rec in records:
                        if not isinstance(rec, dict):
                            continue
                        sid = str(rec.get("student_id", "")).strip()
                        if not sid:
                            continue
                        st = stats.setdefault(
                            sid,
                            {
                                "student_id": sid,
                                "name": str(rec.get("name", sid)),
                                "class_year": loc,
                                "days_present": 0,
                                "days_absent": 0,
                            },
                        )
                        st[field] += 1
                        if loc and not st["class_year"]:
                            st["class_year"] = loc

        low_alerts: List[Dict[str, Any]] = []
        threshold = config.LOW_ATTENDANCE_THRESHOLD_PCT
        for sid, st in stats.items():
            total = st["days_present"] + st["days_absent"]
            pct = round((st["days_present"] / total) * 100.0, 1) if total > 0 else 0.0
            st["total_days"] = total
            st["attendance_pct"] = pct
            st["low_attendance"] = total > 0 and pct < threshold
            if st["low_attendance"]:
                low_alerts.append(
                    {
                        "student_id": sid,
                        "name": st["name"],
                        "class_year": st["class_year"],
                        "attendance_pct": pct,
                    }
                )

        summary = {
            "window_start": cutoff.isoformat(),
            "window_end": today.isoformat(),
            "low_attendance_threshold_pct": threshold,
            "total_students_tracked": len(stats),
            "low_attendance_count": len(low_alerts),
            "low_attendance_alerts": low_alerts,
            "students": stats,
            "updated_at": datetime.now(timezone.utc).isoformat(),
        }
        if self.enabled:
            self._enqueue_upload("SET", "robot/attendance_summary", summary, critical=False)
        return summary

    def prune_old_attendance(self, reference_date: Optional[date] = None) -> List[str]:
        """
        Keep strictly 1 rolling calendar month of daily attendance in Firebase.

        Example:
          - On 2026-02-01, cutoff is 2026-01-01 -> keeps 2026-01-01 .. 2026-02-01.
          - On 2026-02-02, cutoff is 2026-01-02 -> deletes 2026-01-01 (strictly older).
          - On 2026-02-03, cutoff is 2026-01-03 -> deletes 2026-01-02.
        """
        if not self.enabled:
            return []
        today = reference_date or date.today()
        cutoff = subtract_months(today, config.ATTENDANCE_RETENTION_MONTHS)
        data = self.get_node("robot/attendance")
        if not isinstance(data, dict):
            self._last_retention_date = today
            return []

        deleted: List[str] = []
        for date_key in sorted(data.keys()):
            entry_date = parse_attendance_date_key(date_key)
            if entry_date is not None and entry_date < cutoff:
                if self.delete_node(f"robot/attendance/{date_key}"):
                    deleted.append(date_key)
                    logger.info(
                        "Rolling 1-month retention: deleted expired attendance %s (cutoff=%s, today=%s).",
                        date_key,
                        cutoff.isoformat(),
                        today.isoformat(),
                    )
        self._last_retention_date = today
        return deleted

    def upload_notification(
        self,
        notif_type: str,
        title: str,
        message: str,
        severity: str = "WARNING",
        play_sound: bool = True,
        extra: Optional[Dict[str, Any]] = None,
    ) -> None:
        """Push high-priority alert to `/robot/notifications` for instant app sound/popup."""
        payload: Dict[str, Any] = {
            "type": notif_type,
            "severity": severity.upper(),
            "title": title,
            "message": message,
            "play_sound": bool(play_sound),
            "timestamp": datetime.now(timezone.utc).isoformat(),
        }
        if extra:
            payload.update(extra)
        self._enqueue_upload("PUSH", "robot/notifications", payload, critical=True)

    def upload_alert(self, alert_data: Dict[str, Any]) -> None:
        payload = {
            **alert_data,
            "timestamp": datetime.now(timezone.utc).isoformat(),
        }
        self._enqueue_upload("PUSH", "robot/alerts", payload, critical=True)
        self.upload_notification(
            notif_type=str(alert_data.get("type", "EXAM_MALPRACTICE_SUSPECTED")),
            title="Exam Malpractice Alert",
            message=str(alert_data.get("cv_reason", "Suspicious exam behavior detected.")),
            severity="CRITICAL",
            play_sound=True,
        )

    def upload_delivery(self, delivery_data: Dict[str, Any]) -> None:
        payload = {
            **delivery_data,
            "timestamp": datetime.now(timezone.utc).isoformat(),
        }
        self._enqueue_upload("PUSH", "robot/deliveries", payload, critical=True)

    def upload_circuit_debug(self, debug_data: Dict[str, Any]) -> None:
        payload = {
            **debug_data,
            "timestamp": datetime.now(timezone.utc).isoformat(),
        }
        self._enqueue_upload("PUSH", "robot/circuit_debug", payload, critical=False)

    def upload_qa_history(self, qa_data: Dict[str, Any]) -> None:
        payload = {
            **qa_data,
            "timestamp": datetime.now(timezone.utc).isoformat(),
        }
        self._enqueue_upload("PUSH", "robot/qa_history", payload, critical=False)

    def upload_lesson_plan(
        self,
        schedule: Dict[str, Any],
        current_day_index: int = 0,
        completed_days: Optional[List[int]] = None,
    ) -> None:
        """Publish the day-by-day syllabus lesson plan to `/robot/lesson_plan`."""
        done_set = {int(d) for d in (completed_days or [])}
        days_out: List[Dict[str, Any]] = []
        for idx, day in enumerate(schedule.get("days", [])):
            if not isinstance(day, dict):
                continue
            day_num = int(day.get("day", idx + 1))
            days_out.append(
                {
                    "day": day_num,
                    "topic": str(day.get("topic", f"Day {day_num}")),
                    "key_points": [str(p) for p in day.get("key_points", [])],
                    "quiz_question": str(day.get("quiz_question", "")),
                    "completed": day_num in done_set,
                }
            )
        payload = {
            "course_title": str(schedule.get("course_title", "Course Plan")),
            "current_day_index": max(0, int(current_day_index)),
            "days": days_out,
            "updated_at": datetime.now(timezone.utc).isoformat(),
        }
        self._enqueue_upload("SET", "robot/lesson_plan", payload, critical=False)

    def upload_live_camera(self, frame_b64: str, obstacle_info: Dict[str, Any]) -> None:
        payload = {
            "frame_b64": frame_b64,
            "blocked": bool(obstacle_info.get("blocked", False)),
            "reason": str(obstacle_info.get("reason", "clear")),
            "left_clearance": float(obstacle_info.get("left_clearance", 1.0)),
            "center_clearance": float(obstacle_info.get("center_clearance", 1.0)),
            "right_clearance": float(obstacle_info.get("right_clearance", 1.0)),
            "timestamp": datetime.now(timezone.utc).isoformat(),
        }
        self._enqueue_upload("SET", "robot/live_camera", payload, critical=False)

    def upload_enrollment_status(self, payload: Dict[str, Any]) -> None:
        """Publish live 3-step enrollment progress to `/robot/enrollment_status`."""
        self._enqueue_upload("SET", "robot/enrollment_status", payload, critical=False)

    def upload_enrolled_student(self, student_id: str, student_data: Dict[str, Any]) -> None:
        """Store enrolled student profile under `/robot/students/<student_id>`."""
        safe_id = "".join(c if c.isalnum() or c in "-_" else "_" for c in str(student_id).strip())
        if not safe_id:
            return
        self._enqueue_upload("SET", f"robot/students/{safe_id}", student_data, critical=True)

    # -------------------------------------------------------------------------
    # Background Listener & Async Upload Worker
    # -------------------------------------------------------------------------
    def start_listening(self) -> None:
        self._stop_event.clear()
        if not (self._upload_thread and self._upload_thread.is_alive()):
            self._upload_thread = threading.Thread(
                target=self._upload_loop, name="CloudUploadWorker", daemon=True
            )
            self._upload_thread.start()
        if not (self._poll_thread and self._poll_thread.is_alive()):
            self._poll_thread = threading.Thread(
                target=self._poll_loop, name="CloudSyncListener", daemon=True
            )
            self._poll_thread.start()
        if not (self._retention_thread and self._retention_thread.is_alive()):
            self._retention_thread = threading.Thread(
                target=self._retention_loop, name="AttendanceRetentionLoop", daemon=True
            )
            self._retention_thread.start()
        logger.info("CloudSyncManager listener, uploader & 1-month retention loop started.")

    def _retention_loop(self) -> None:
        """Automatically prune expired attendance dates on startup and each new day."""
        while not self._stop_event.is_set():
            if self.enabled:
                today = date.today()
                if self._last_retention_date != today:
                    try:
                        self.prune_old_attendance(reference_date=today)
                    except Exception as exc:
                        logger.debug("Attendance retention check failed: %s", exc)
            self._stop_event.wait(config.ATTENDANCE_CLEANUP_CHECK_SEC)

    def _upload_loop(self) -> None:
        while not self._stop_event.is_set() or not self._upload_queue.empty():
            # Flush offline retry buffer first
            if self._retry_buffer and self.enabled:
                op, path, payload = self._retry_buffer[0]
                if self._send_now(op, path, payload):
                    self._retry_buffer.pop(0)

            try:
                op, path, payload, critical = self._upload_queue.get(timeout=0.3)
            except queue.Empty:
                continue

            ok = self._send_now(op, path, payload)
            if not ok and critical and len(self._retry_buffer) < 100:
                self._retry_buffer.append((op, path, payload))
            self._upload_queue.task_done()

    def _poll_loop(self) -> None:
        while not self._stop_event.is_set():
            if self.enabled:
                self._check_remote_nodes()
            self._stop_event.wait(config.CLOUD_POLL_INTERVAL_SEC)

    @staticmethod
    def is_stale_command(payload: Dict[str, Any], max_age_sec: float = 90.0) -> bool:
        """
        Replay protection: a command whose `timestamp` (epoch ms) is older (or further in the future)
        than `max_age_sec` is ignored. Prevents an old `safe_shutdown`/`reboot` left in the database
        from firing again when the robot boots, and blunts replay of captured commands.
        Privileged power actions must be even fresher (30 s).
        """
        action = str(payload.get("action", "")).lower()
        if action in ("safe_shutdown", "reboot"):
            max_age_sec = min(max_age_sec, 30.0)
        ts = payload.get("timestamp")
        if isinstance(ts, bool) or not isinstance(ts, (int, float)):
            return True  # commands without a numeric timestamp are never executed
        return abs(time.time() - float(ts) / 1000.0) > max_age_sec

    def _check_remote_nodes(self) -> None:
        cmd = self.get_node("robot/command")
        if isinstance(cmd, dict):
            ts = cmd.get("timestamp") or json.dumps(cmd, sort_keys=True)
            if ts != self._last_command_ts:
                self._last_command_ts = ts
                if self.is_stale_command(cmd):
                    logger.warning("Ignored stale/invalid cloud command (replay protection): %s", cmd.get("mode"))
                elif self.on_command:
                    self.on_command(cmd)

        manual = self.get_node("robot/manual_control")
        if isinstance(manual, dict):
            ts = manual.get("timestamp") or json.dumps(manual, sort_keys=True)
            if ts != self._last_manual_ts:
                self._last_manual_ts = ts
                if self.is_stale_command(manual):
                    logger.warning("Ignored stale/invalid manual control (replay protection): %s", manual.get("action"))
                elif self.on_manual_control:
                    self.on_manual_control(manual)

        cfg = self.get_node("robot/config")
        if isinstance(cfg, dict):
            cfg_hash = json.dumps(cfg, sort_keys=True)
            if cfg_hash != self._last_config_hash:
                self._last_config_hash = cfg_hash
                self._apply_motion_config(cfg)
                if self.on_config_update:
                    self.on_config_update(cfg)

        syl = self.get_node("robot/syllabus")
        if isinstance(syl, dict) and syl.get("content"):
            syl_hash = json.dumps(syl, sort_keys=True)
            if syl_hash != self._last_syllabus_hash:
                self._last_syllabus_hash = syl_hash
                if self.on_syllabus_update:
                    self.on_syllabus_update(syl)

        loc = self.get_node("robot/location")
        remote_loc = ""
        if isinstance(loc, dict):
            remote_loc = str(loc.get("current_location", "")).strip()
        elif isinstance(loc, str):
            remote_loc = loc.strip()
        if remote_loc and remote_loc != self._last_location_val:
            self._last_location_val = remote_loc
            if self.on_location_update:
                self.on_location_update(remote_loc)

        enroll_req = self.get_node("robot/enroll_request")
        if isinstance(enroll_req, dict) and enroll_req.get("name"):
            ts = enroll_req.get("timestamp") or json.dumps(enroll_req, sort_keys=True)
            if ts != self._last_enroll_ts:
                self._last_enroll_ts = ts
                if self.is_stale_command(enroll_req, max_age_sec=120.0):
                    logger.warning(
                        "Ignored stale/old enroll_request on boot (replay protection): %s",
                        enroll_req.get("name"),
                    )
                elif self.on_enroll_request:
                    self.on_enroll_request(enroll_req)

    @staticmethod
    def _apply_motion_config(cfg: Dict[str, Any]) -> None:
        """Apply safe runtime updates to `config.MOTION` from mobile app."""
        allowed_fields = {
            "default_drive_speed": (0.1, 1.0),
            "turn_speed": (0.1, 1.0),
            "patrol_speed": (0.1, 1.0),
            "head_lift_speed": (0.1, 1.0),
            "head_lift_up_sec": (0.2, 15.0),
            "head_lift_down_sec": (0.2, 15.0),
            "servo_step_deg": (5, 90),
            "servo_settle_sec": (0.1, 5.0),
            "chin_up_angle": (5.0, 60.0),
            "chin_down_angle": (-60.0, -5.0),
            "lab_bench_drive_sec": (0.5, 30.0),
            "patrol_segment_sec": (0.5, 15.0),
            "manual_drive_timeout_sec": (0.5, 15.0),
        }
        for key, (lo, hi) in allowed_fields.items():
            if key in cfg:
                try:
                    raw = cfg[key]
                    val = int(raw) if isinstance(lo, int) and isinstance(hi, int) else float(raw)
                    clamped = max(lo, min(hi, val))
                    setattr(config.MOTION, key, clamped)
                    logger.info("Cloud config updated: MOTION.%s = %s", key, clamped)
                except (TypeError, ValueError):
                    logger.warning("Ignoring invalid cloud config value for %s: %r", key, cfg[key])

        # Bilingual Voice & Research Settings (Phase 1)
        if "language_mode" in cfg:
            lang = str(cfg["language_mode"]).strip().lower()
            if lang in ("auto", "tamil", "english"):
                config.AUDIO.language_mode = lang
                logger.info("Cloud config updated: AUDIO.language_mode = %s", lang)
        if "tamil_voice" in cfg and str(cfg["tamil_voice"]).startswith("ta-"):
            config.AUDIO.tamil_voice = str(cfg["tamil_voice"]).strip()
            logger.info("Cloud config updated: AUDIO.tamil_voice = %s", config.AUDIO.tamil_voice)
        if "english_voice" in cfg and str(cfg["english_voice"]).startswith("en-"):
            config.AUDIO.english_voice = str(cfg["english_voice"]).strip()
            logger.info("Cloud config updated: AUDIO.english_voice = %s", config.AUDIO.english_voice)
        if "enable_research" in cfg:
            config.AUDIO.enable_research = bool(cfg["enable_research"])
            logger.info("Cloud config updated: AUDIO.enable_research = %s", config.AUDIO.enable_research)
        if "obstacle_avoidance_enabled" in cfg:
            config.OBSTACLE.enabled = bool(cfg["obstacle_avoidance_enabled"])
            logger.info("Cloud config updated: OBSTACLE.enabled = %s", config.OBSTACLE.enabled)
        if "obstacle_backup_sec" in cfg:
            try:
                val = max(0.2, min(5.0, float(cfg["obstacle_backup_sec"])))
                config.OBSTACLE.backup_sec = val
                logger.info("Cloud config updated: OBSTACLE.backup_sec = %s", val)
            except (TypeError, ValueError):
                logger.warning(
                    "Ignoring invalid cloud config value for obstacle_backup_sec: %r",
                    cfg["obstacle_backup_sec"],
                )

    def stop(self) -> None:
        self._stop_event.set()
        if self._poll_thread and self._poll_thread.is_alive():
            self._poll_thread.join(timeout=2.0)
        if self._retention_thread and self._retention_thread.is_alive():
            self._retention_thread.join(timeout=2.0)
        if self._upload_thread and self._upload_thread.is_alive():
            self._upload_thread.join(timeout=3.0)
        logger.info("CloudSyncManager stopped.")
