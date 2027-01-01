"""
Main Autonomous State Machine & Thread Coordinator for the
5-in-1 Classroom & Lab AI Robot (Raspberry Pi 5 / PC Simulation).

Usage:
  python main.py                  # Interactive console + Cloud listener
  python main.py --mode 2         # Run a specific mode immediately (1-5)
  python main.py --self-test      # Quick non-interactive hardware/subsystem smoke test
"""

from __future__ import annotations

import argparse
import logging
import signal
import subprocess
import sys
import threading
import time
from datetime import datetime, timezone
from enum import Enum
from typing import Any, Dict, Optional

import config
from core.audio import AudioManager
from core.camera import CameraManager
from core.cloud_sync import CloudSyncManager
from core.face_enrollment import FaceEnrollmentManager, safe_student_id
from core.gemini_client import GeminiClient
from core.hardware_hal import HardwareHAL
from core.motors import MotorController
from core.obstacle_avoidance import ObstacleAvoider
from core.sensors import BatteryMonitor, UltrasonicSensor
from core.system_health import get_system_health
from modes import BaseMode, RobotContext
from modes.mode1_tutor import TutorMode
from modes.mode2_attendance import AttendanceMode
from modes.mode3_lab_assistant import LabAssistantMode
from modes.mode4_circuit_debug import CircuitDebugMode
from modes.mode5_exam_proctor import ExamProctorMode


class RobotState(str, Enum):
    IDLE = "IDLE"
    TUTOR = "TUTOR"
    ATTENDANCE = "ATTENDANCE"
    LAB_ASSISTANT = "LAB_ASSISTANT"
    CIRCUIT_DEBUG = "CIRCUIT_DEBUG"
    EXAM_PROCTOR = "EXAM_PROCTOR"
    FACE_ENROLL = "FACE_ENROLL"
    MANUAL_OVERRIDE = "MANUAL_OVERRIDE"
    EMERGENCY_STOP = "EMERGENCY_STOP"


MODE_ALIASES: Dict[str, RobotState] = {
    "0": RobotState.IDLE,
    "idle": RobotState.IDLE,
    "stop": RobotState.IDLE,
    "1": RobotState.TUTOR,
    "tutor": RobotState.TUTOR,
    "2": RobotState.ATTENDANCE,
    "attendance": RobotState.ATTENDANCE,
    "3": RobotState.LAB_ASSISTANT,
    "lab": RobotState.LAB_ASSISTANT,
    "lab_assistant": RobotState.LAB_ASSISTANT,
    "4": RobotState.CIRCUIT_DEBUG,
    "circuit": RobotState.CIRCUIT_DEBUG,
    "circuit_debug": RobotState.CIRCUIT_DEBUG,
    "5": RobotState.EXAM_PROCTOR,
    "proctor": RobotState.EXAM_PROCTOR,
    "exam_proctor": RobotState.EXAM_PROCTOR,
}


def setup_logging() -> None:
    log_format = "%(asctime)s | %(levelname)-7s | %(name)-22s | %(message)s"
    handlers: list[logging.Handler] = [
        logging.StreamHandler(sys.stdout),
        logging.FileHandler(config.LOG_FILE, encoding="utf-8"),
    ]
    logging.basicConfig(
        level=getattr(logging, config.LOG_LEVEL, logging.INFO),
        format=log_format,
        handlers=handlers,
    )


class ClassroomRobotController:
    """Finite State Machine orchestrating all 5 modes, telemetry, and cloud overrides."""

    def __init__(self) -> None:
        self.logger = logging.getLogger("robot.main")
        self._state_lock = threading.RLock()
        self._shutdown_event = threading.Event()
        self._shutdown_done = False

        self.state: RobotState = RobotState.IDLE
        self.current_location: str = config.ROBOT_DEFAULT_LOCATION
        self._active_mode: Optional[BaseMode] = None
        self._mode_thread: Optional[threading.Thread] = None
        self._start_time = time.monotonic()

        # Initialize Core Subsystems
        self.hal = HardwareHAL()
        self.motors = MotorController(self.hal)
        self.camera = CameraManager()
        self.audio = AudioManager()
        self.cloud = CloudSyncManager()
        self.gemini = GeminiClient()
        self.battery = BatteryMonitor()
        self.ultrasonic = UltrasonicSensor()
        self.navigator = ObstacleAvoider(
            self.motors, self.camera, self.audio, self.cloud, ultrasonic=self.ultrasonic
        )
        self.enroller = FaceEnrollmentManager(
            camera=self.camera, audio=self.audio, cloud=self.cloud
        )
        self._enroll_lock = threading.Lock()
        self._last_overheat_alert_ts: float = 0.0
        self._last_low_bat_alert_ts: float = 0.0
        self._last_control_action: str = "none"
        self._last_control_at: str = ""
        self._last_announcement: str = ""
        self._last_camera_scan: Dict[str, Any] = {
            "blocked": False,
            "reason": "clear",
            "left_clearance": 1.0,
            "center_clearance": 1.0,
            "right_clearance": 1.0,
        }
        self._cached_sys_health: Dict[str, Any] = {}
        self._cached_battery: Dict[str, Any] = {}
        self._cached_ultra_cm: Optional[float] = None

        self.ctx = RobotContext(
            motors=self.motors,
            camera=self.camera,
            audio=self.audio,
            cloud=self.cloud,
            gemini=self.gemini,
            navigator=self.navigator,
        )

        # Instantiate All 5 Operational Modes
        self.modes: Dict[RobotState, BaseMode] = {
            RobotState.TUTOR: TutorMode(self.ctx),
            RobotState.ATTENDANCE: AttendanceMode(self.ctx),
            RobotState.LAB_ASSISTANT: LabAssistantMode(self.ctx),
            RobotState.CIRCUIT_DEBUG: CircuitDebugMode(self.ctx),
            RobotState.EXAM_PROCTOR: ExamProctorMode(self.ctx),
        }

        # Wire Firebase Cloud Callbacks
        self.motors.on_head_state_change = self.cloud.upload_head_state
        self.cloud.on_command = self._on_cloud_command
        self.cloud.on_manual_control = self._on_manual_control
        self.cloud.on_config_update = self._on_config_update
        self.cloud.on_syllabus_update = self._on_syllabus_update
        self.cloud.on_location_update = self._on_location_update
        self.cloud.on_enroll_request = self._on_enroll_request

        # Background Telemetry Heartbeat Thread
        self._telemetry_thread = threading.Thread(
            target=self._telemetry_loop, name="TelemetryHeartbeat", daemon=True
        )

    def start(self) -> None:
        self.camera.start()
        if self.cloud.enabled:
            persisted_head = self.cloud.get_persisted_head_state()
            if persisted_head in ("UP", "DOWN"):
                self.motors.set_head_state_from_cloud(persisted_head)
                self.logger.info("Restored persisted head state from Firebase: %s", persisted_head)
            elif self.motors.head_state == "UP":
                self.cloud.upload_head_state("UP")

            persisted_loc = self.cloud.get_persisted_location()
            if persisted_loc:
                self.current_location = persisted_loc
                self.cloud._last_location_val = persisted_loc
            else:
                self.cloud.upload_location(self.current_location)

        self.cloud.start_listening()
        self._cached_sys_health = get_system_health()
        self._cached_battery = self.battery.read()
        self._cached_ultra_cm = self.ultrasonic.read_distance_cm()
        self.publish_status_now(last_action="boot")
        self._telemetry_thread.start()
        mode_tag = "SIMULATION MODE (PC)" if config.SIMULATION_MODE else "RASPBERRY PI 5 HARDWARE"
        self.logger.info(
            "Classroom Robot Controller started [%s | Location: %s].",
            mode_tag,
            self.current_location,
        )
        self.audio.speak("Classroom assistant robot online and ready.")

    def set_location(self, location: str, publish: bool = True) -> None:
        clean = str(location).strip()
        if not clean:
            return
        self.current_location = clean
        if publish:
            self.cloud.upload_location(clean)
        self.logger.info("Robot classroom location -> %s", clean)
        self.cloud.upload_log("INFO", "LOCATION", f"Robot location updated to {clean}")
        self.publish_status_now(last_action=f"location:{clean}")

    # -------------------------------------------------------------------------
    # State Transitions
    # -------------------------------------------------------------------------
    def transition_to(self, target: RobotState) -> None:
        with self._state_lock:
            if target == RobotState.EMERGENCY_STOP:
                self._stop_active_mode()
                self.motors.emergency_stop()
                self.state = RobotState.EMERGENCY_STOP
                self.cloud.upload_log("WARNING", "MAIN", "Emergency stop activated.")
                self.cloud.upload_notification(
                    notif_type="EMERGENCY_STOP",
                    title="Robot Emergency Stop",
                    message="E-STOP triggered — all robot motors halted.",
                    severity="CRITICAL",
                    play_sound=True,
                )
                self.publish_status_now(last_action="estop")
                return

            if self.motors.is_estop_active:
                self.motors.clear_emergency_stop()

            self._stop_active_mode()

            if target in (RobotState.IDLE, RobotState.MANUAL_OVERRIDE):
                self.state = target
                self.logger.info("State -> %s", target.value)
                self.publish_status_now(last_action=f"mode:{target.value}")
                return

            mode_impl = self.modes.get(target)
            if mode_impl is None:
                self.logger.warning("No mode implementation for state %s", target)
                return

            self.state = target
            self._active_mode = mode_impl
            self._mode_thread = threading.Thread(
                target=self._run_mode_wrapper,
                args=(target, mode_impl),
                name=f"Mode-{target.value}",
                daemon=True,
            )
            self._mode_thread.start()
            self.logger.info("Transitioned to mode: %s", target.value)
            self.publish_status_now(last_action=f"mode:{target.value}")

    def _run_mode_wrapper(self, state: RobotState, mode_impl: BaseMode) -> None:
        try:
            mode_impl.run()
        except Exception as exc:
            self.logger.exception("Unhandled error in mode %s: %s", state.value, exc)
            self.cloud.upload_log("ERROR", state.value, f"Mode crashed: {exc}")
        finally:
            with self._state_lock:
                if self._active_mode is mode_impl:
                    self._active_mode = None
                    if self.state == state:
                        self.state = RobotState.IDLE
                        self.logger.info("Mode %s finished -> returning to IDLE.", state.value)
                        self.publish_status_now(last_action=f"finished:{state.value}")

    def _stop_active_mode(self) -> None:
        if self._active_mode is not None:
            self.logger.info("Stopping active mode: %s", self._active_mode.NAME)
            self._active_mode.stop()
        if self._mode_thread is not None and self._mode_thread.is_alive():
            if threading.current_thread() is not self._mode_thread:
                self._mode_thread.join(timeout=4.0)
        self._active_mode = None
        self._mode_thread = None

    def wait_for_active_mode(self) -> None:
        t = self._mode_thread
        if t is not None and t.is_alive():
            t.join()

    # -------------------------------------------------------------------------
    # Cloud Callbacks (Mobile App Control)
    # -------------------------------------------------------------------------
    def _on_cloud_command(self, cmd: Dict[str, Any]) -> None:
        raw_mode = str(cmd.get("mode", "")).strip().lower()
        self.logger.info("Cloud command received: %s", cmd)
        loc = str(cmd.get("location") or cmd.get("class_name") or "").strip()
        if loc:
            self.set_location(loc)
        if raw_mode in ("estop", "emergency_stop"):
            self.transition_to(RobotState.EMERGENCY_STOP)
            self.cloud.upload_command_ack("EMERGENCY_STOP", "accepted")
            return
        target = MODE_ALIASES.get(raw_mode)
        if target:
            self.transition_to(target)
            self.cloud.upload_command_ack(target.value, "accepted")
        else:
            self.logger.warning("Unknown cloud mode command: %r", raw_mode)
            self.cloud.upload_command_ack(raw_mode, "rejected_unknown")

    def _publish_live_camera_frame(self, save_snapshot_disk: bool = False) -> None:
        """Capture a compact live frame + obstacle metrics and upload to Firebase."""
        try:
            frame = self.camera.capture_frame()
            if save_snapshot_disk:
                ts = time.strftime("%Y%m%d_%H%M%S")
                snap_path = self.camera.save_snapshot(
                    config.LOGS_DIR / f"manual_snapshot_{ts}.jpg", frame
                )
                self.cloud.upload_log("INFO", "CAMERA", f"Saved manual snapshot: {snap_path.name}")
            scan = self.navigator.detector.analyze_frame(frame)
            scan_info = {
                "blocked": scan.blocked,
                "reason": scan.reason,
                "left_clearance": scan.left_clearance,
                "center_clearance": scan.center_clearance,
                "right_clearance": scan.right_clearance,
            }
            self._last_camera_scan = scan_info
            frame_b64 = self.camera.encode_base64_thumbnail(
                frame, max_width=320, quality=55
            )
            self.cloud.upload_live_camera(frame_b64, scan_info)
        except Exception as exc:
            self.logger.debug("Live camera upload skipped: %s", exc)

    def _on_manual_control(self, ctrl: Dict[str, Any]) -> None:
        action = str(ctrl.get("action", "stop")).strip().lower()
        speed = ctrl.get("speed")
        self.logger.info("Manual override command: %s", ctrl)

        if action == "clear_estop":
            self.motors.clear_emergency_stop()
            self.transition_to(RobotState.IDLE)
            self.cloud.upload_log("INFO", "MAIN", "Emergency stop cleared from mobile app.")
            self.publish_status_now(last_action="clear_estop")
            return
        if action == "estop":
            self.transition_to(RobotState.EMERGENCY_STOP)
            return
        if action == "speak":
            text = str(ctrl.get("text", "")).strip()
            if text:
                self._last_announcement = text[:300]
                self.audio.speak(text)
                self.publish_status_now(last_action="speak")
            return
        if action == "autofocus":
            self.camera.trigger_autofocus()
            self.publish_status_now(last_action="autofocus")
            return
        if action == "snapshot":
            self._publish_live_camera_frame(save_snapshot_disk=True)
            self.publish_status_now(last_action="snapshot")
            return
        if action == "set_location":
            loc = str(ctrl.get("location") or ctrl.get("class_name") or "").strip()
            if loc:
                self.set_location(loc)
            return
        if action == "enroll_face":
            self._on_enroll_request(ctrl)
            return
        if action in ("safe_shutdown", "reboot"):
            self.publish_status_now(last_action=action)
            self._handle_power_action(action)
            return
        if action == "obstacle_toggle":
            if "enabled" in ctrl:
                config.OBSTACLE.enabled = bool(ctrl["enabled"])
            else:
                config.OBSTACLE.enabled = not config.OBSTACLE.enabled
            self.cloud.upload_log(
                "INFO", "NAV", f"Obstacle avoidance set to {config.OBSTACLE.enabled}."
            )
            self.publish_status_now(last_action=f"obstacle_toggle:{config.OBSTACLE.enabled}")
            return

        if self.state not in (RobotState.IDLE, RobotState.MANUAL_OVERRIDE):
            self.transition_to(RobotState.MANUAL_OVERRIDE)
        else:
            self.state = RobotState.MANUAL_OVERRIDE

        def _run_and_sync(fn: Any, action_label: str, *args: Any) -> None:
            def _job() -> None:
                try:
                    fn(*args)
                finally:
                    self.publish_status_now(last_action=action_label)

            threading.Thread(target=_job, name=f"Manual-{action_label}", daemon=True).start()

        wd = config.MOTION.manual_drive_timeout_sec
        if action == "forward":
            self.motors.forward(speed, watchdog_sec=wd)
            self.publish_status_now(last_action="forward")
        elif action == "backward":
            self.motors.backward(speed, watchdog_sec=wd)
            self.publish_status_now(last_action="backward")
        elif action == "left":
            self.motors.turn_left(speed, watchdog_sec=wd)
            self.publish_status_now(last_action="left")
        elif action == "right":
            self.motors.turn_right(speed, watchdog_sec=wd)
            self.publish_status_now(last_action="right")
        elif action == "stop":
            self.motors.stop_drive()
            self.publish_status_now(last_action="stop")
        elif action == "lift_up":
            self.publish_status_now(last_action="lift_up")
            _run_and_sync(self.motors.lift_head_up, "lift_up")
        elif action == "lift_down":
            self.publish_status_now(last_action="lift_down")
            _run_and_sync(self.motors.lower_head_down, "lift_down")
        elif action == "pan" and "angle" in ctrl:
            self.motors.pan_to(float(ctrl["angle"]))
            self.publish_status_now(last_action=f"pan:{float(ctrl['angle']):.0f}")
        elif action == "chin_up":
            _run_and_sync(self.motors.chin_up, "chin_up")
        elif action == "chin_down":
            _run_and_sync(self.motors.chin_down, "chin_down")
        elif action == "chin_center":
            _run_and_sync(self.motors.center_chin, "chin_center")
        elif action == "chin" and "angle" in ctrl:
            self.motors.chin_to(float(ctrl["angle"]))
            self.publish_status_now(last_action=f"chin:{float(ctrl['angle']):.0f}")
        elif action == "sweep":
            self.publish_status_now(last_action="sweep")
            _run_and_sync(lambda: list(self.motors.sweep_180(return_to_center=True)), "sweep")
        elif action == "rotate_left_90":
            self.publish_status_now(last_action="rotate_left_90")
            _run_and_sync(self.motors.drive_for_duration, "rotate_left_90", "left", config.MOTION.lab_turn_90_sec)
        elif action == "rotate_right_90":
            self.publish_status_now(last_action="rotate_right_90")
            _run_and_sync(self.motors.drive_for_duration, "rotate_right_90", "right", config.MOTION.lab_turn_90_sec)
        elif action == "turn_180":
            self.publish_status_now(last_action="turn_180")
            _run_and_sync(self.motors.drive_for_duration, "turn_180", "left", config.MOTION.lab_turn_90_sec * 2.0)

    def _on_config_update(self, _cfg: Dict[str, Any]) -> None:
        self.publish_status_now(last_action="config_updated")

    def _on_syllabus_update(self, syl: Dict[str, Any]) -> None:
        tutor: TutorMode = self.modes[RobotState.TUTOR]  # type: ignore[assignment]
        tutor.save_cloud_syllabus(
            title=str(syl.get("title", "mobile_syllabus")),
            content=str(syl.get("content", "")),
        )
        self.audio.speak("New course syllabus received from mobile app.")

    def _on_location_update(self, location: str) -> None:
        self.set_location(location, publish=False)

    def _enter_face_enroll_state(self) -> None:
        """Robot switches to the Face ID enrollment option: stop work, face forward, camera ready."""
        with self._state_lock:
            self._stop_active_mode()
            self.motors.stop_drive()
            self.state = RobotState.FACE_ENROLL
        self.logger.info("State -> FACE_ENROLL (camera open for student Face ID scan).")
        try:
            self.motors.pan_to(0.0)
            self.motors.center_chin()
        except Exception as exc:  # never block enrollment on a servo hiccup
            self.logger.debug("Pre-enroll servo centering skipped: %s", exc)
        self.publish_status_now(last_action="face_enroll_start")

    def _exit_face_enroll_state(self) -> None:
        with self._state_lock:
            if self.state == RobotState.FACE_ENROLL:
                self.state = RobotState.IDLE
        self.logger.info("Face ID enrollment finished -> IDLE.")
        self.publish_status_now(last_action="face_enroll_end")

    def _on_enroll_request(self, req: Dict[str, Any]) -> None:
        """Handle real-time Tutor Face ID enrollment requests from Firebase."""
        name = str(req.get("name", "")).strip()
        if not name:
            return
        student_id = str(req.get("student_id") or req.get("id") or safe_student_id(name).upper()).strip()
        class_year = str(req.get("class_year") or req.get("location") or self.current_location).strip()
        images_b64 = req.get("images_b64")
        single_b64 = req.get("image_b64")
        req_ts = req.get("timestamp") if isinstance(req.get("timestamp"), (int, float)) else None

        def _worker() -> None:
            if not self._enroll_lock.acquire(blocking=False):
                self.logger.warning("Face enrollment already in progress; ignoring duplicate request.")
                return
            try:
                self.logger.info("Starting real-time Face ID enrollment for %s (%s)...", name, student_id)
                if isinstance(images_b64, dict) and images_b64:
                    self.enroller.enroll_from_base64(student_id, name, images_b64, class_year=class_year)
                elif isinstance(single_b64, str) and single_b64.strip():
                    self.enroller.enroll_from_base64(
                        student_id, name, {"straight": single_b64.strip()}, class_year=class_year
                    )
                else:
                    timeout_sec = float(req.get("timeout_per_step_sec", 18.0))
                    self.cloud.upload_enrollment_status(
                        {
                            "student_id": student_id,
                            "name": name,
                            "step": 0,
                            "total_steps": 3,
                            "pose": "starting",
                            "status": "STARTING",
                            "instruction": "Robot is switching to Face ID mode and opening the camera...",
                            "captured_poses": [],
                            "attempt": 1,
                            "request_timestamp": req_ts,
                        }
                    )
                    self._enter_face_enroll_state()
                    try:
                        self.enroller.enroll_with_review(
                            student_id=student_id,
                            name=name,
                            class_year=class_year,
                            timeout_per_step_sec=timeout_sec,
                            request_timestamp=req_ts,
                        )
                    finally:
                        self._exit_face_enroll_state()
                # Refresh AttendanceMode recognizer immediately so new student is active
                att_mode = self.modes.get(RobotState.ATTENDANCE)
                if att_mode is not None and hasattr(att_mode, "recognizer"):
                    att_mode.recognizer.load_enrolled_students()  # type: ignore[attr-defined]
            except Exception as exc:
                self.logger.exception("Face enrollment failed for %s: %s", name, exc)
                self.cloud.upload_enrollment_status(
                    {
                        "student_id": student_id,
                        "name": name,
                        "status": "FAILED",
                        "instruction": f"Enrollment failed: {exc}",
                    }
                )
            finally:
                self._enroll_lock.release()

        threading.Thread(target=_worker, name=f"Enroll-{student_id}", daemon=True).start()

    def _handle_power_action(self, action: str) -> None:
        """Admin-only safe shutdown or reboot to protect Pi 5 microSD card."""
        is_reboot = action == "reboot"
        label = "Rebooting" if is_reboot else "Shutting down safely"
        self.logger.warning("Remote power command received: %s", action)
        self.cloud.upload_log("WARNING", "POWER", f"{label} robot from Admin app...")
        self.cloud.upload_notification(
            notif_type="POWER_ACTION",
            title=f"Robot {label}",
            message=f"Admin requested {action}. Stopping motors safely.",
            severity="WARNING",
            play_sound=False,
        )
        self.audio.speak(f"{label} now.", blocking=True)

        def _do_power() -> None:
            time.sleep(0.5)
            self.shutdown()
            if not config.SIMULATION_MODE:
                cmd = ["sudo", "reboot"] if is_reboot else ["sudo", "shutdown", "-h", "now"]
                try:
                    subprocess.Popen(cmd)
                except Exception as exc:
                    self.logger.error("OS power command %s failed: %s", cmd, exc)
            else:
                self.logger.info("SIMULATION_MODE: skipped OS %s command.", action)

        threading.Thread(target=_do_power, name="SafePowerAction", daemon=True).start()

    # -------------------------------------------------------------------------
    # Real-Time Status Snapshot & Telemetry Loop
    # -------------------------------------------------------------------------
    def build_status_payload(
        self,
        sys_health: Optional[Dict[str, Any]] = None,
        bat_info: Optional[Dict[str, Any]] = None,
        ultra_cm: Optional[float] = None,
    ) -> Dict[str, Any]:
        """Build full `/robot/status` snapshot including real-time `/robot/status/controls`."""
        now_mono = time.monotonic()
        motor_st = self.motors.get_status()
        resolved_sys = sys_health if sys_health is not None else self._cached_sys_health
        resolved_bat = bat_info if bat_info is not None else self._cached_battery
        resolved_ultra = ultra_cm if ultra_cm is not None else self._cached_ultra_cm
        scan = self._last_camera_scan

        controls = {
            "active_mode": self.state.value,
            "current_location": self.current_location,
            "drive_direction": motor_st["drive_direction"],
            "drive_speed_pct": int(round(config.MOTION.default_drive_speed * 100)),
            "turn_speed_pct": int(round(config.MOTION.turn_speed * 100)),
            "patrol_speed_pct": int(round(config.MOTION.patrol_speed * 100)),
            "active_drive_speed": motor_st["active_drive_speed"],
            "left_motor_pwm": motor_st["left_pwm"],
            "right_motor_pwm": motor_st["right_pwm"],
            "pan_angle_deg": motor_st["pan_angle_deg"],
            "chin_angle_deg": motor_st["chin_angle_deg"],
            "chin_state": motor_st["chin_state"],
            "is_sweeping": motor_st["is_sweeping"],
            "estop_active": motor_st["estop_active"],
            "obstacle_avoidance": config.OBSTACLE.enabled,
            "path_blocked": bool(scan.get("blocked", False)),
            "obstacle_reason": str(scan.get("reason", "clear")),
            "left_clearance": float(scan.get("left_clearance", 1.0)),
            "center_clearance": float(scan.get("center_clearance", 1.0)),
            "right_clearance": float(scan.get("right_clearance", 1.0)),
            "ultrasonic_cm": resolved_ultra,
            "camera_active": self.camera.is_running,
            "camera_backend": self.camera.backend_name,
            "autofocus_enabled": config.CAMERA.enable_autofocus,
            "language_mode": config.AUDIO.language_mode,
            "tamil_voice": config.AUDIO.tamil_voice,
            "english_voice": config.AUDIO.english_voice,
            "enable_research": config.AUDIO.enable_research,
            "last_action": self._last_control_action,
            "last_action_at": self._last_control_at,
            "last_announcement": self._last_announcement,
        }
        return {
            "state": self.state.value,
            "current_location": self.current_location,
            "uptime_sec": round(now_mono - self._start_time, 1),
            "motors": motor_st,
            "controls": controls,
            "system": resolved_sys,
            "battery": resolved_bat,
            "ultrasonic_cm": resolved_ultra,
            "gemini_mock": self.gemini.mock_mode,
            "language_mode": config.AUDIO.language_mode,
            "tamil_voice": config.AUDIO.tamil_voice,
            "english_voice": config.AUDIO.english_voice,
            "enable_research": config.AUDIO.enable_research,
            "obstacle_avoidance": config.OBSTACLE.enabled,
        }

    def publish_status_now(self, last_action: Optional[str] = None) -> Dict[str, Any]:
        """Immediately push `/robot/status` (including all live controls) to Firebase RTDB."""
        if last_action:
            self._last_control_action = str(last_action)
            self._last_control_at = datetime.now(timezone.utc).isoformat()
        payload = self.build_status_payload()
        self.cloud.upload_status(payload)
        return payload

    def _telemetry_loop(self) -> None:
        while not self._shutdown_event.is_set():
            sys_health = get_system_health()
            bat_info = self.battery.read()
            ultra_cm = self.ultrasonic.read_distance_cm()
            self._cached_sys_health = sys_health
            self._cached_battery = bat_info
            self._cached_ultra_cm = ultra_cm
            now_mono = time.monotonic()

            if sys_health.get("overheating") and (now_mono - self._last_overheat_alert_ts) > 120.0:
                self._last_overheat_alert_ts = now_mono
                self.cloud.upload_notification(
                    notif_type="OVERHEATING",
                    title="Pi 5 Overheating Warning",
                    message=f"CPU temperature reached {sys_health['cpu_temp_c']}°C!",
                    severity="CRITICAL",
                    play_sound=True,
                )

            if bat_info.get("low_battery") and (now_mono - self._last_low_bat_alert_ts) > 180.0:
                self._last_low_bat_alert_ts = now_mono
                self.cloud.upload_notification(
                    notif_type="LOW_BATTERY",
                    title="Low Robot Battery",
                    message=f"Battery at {bat_info['battery_pct']}% ({bat_info['voltage']}V). Please recharge.",
                    severity="WARNING",
                    play_sound=True,
                )

            self._publish_live_camera_frame(save_snapshot_disk=False)
            status = self.build_status_payload(
                sys_health=sys_health, bat_info=bat_info, ultra_cm=ultra_cm
            )
            self.cloud.upload_status(status)
            self._shutdown_event.wait(config.TELEMETRY_INTERVAL_SEC)

    def run_self_test(self) -> None:
        """Non-interactive smoke test verifying HAL, motors, servo, camera, cloud, and Gemini."""
        self.logger.info("=== Running Autonomous Robot Self-Test ===")
        self.motors.drive_for_duration("forward", 0.3, speed=0.5)
        self.motors.lift_head_up(duration_sec=0.3)
        for angle in self.motors.sweep_180(step_deg=90, settle_sec=0.1, return_to_center=True):
            frame = self.camera.capture_frame()
            self.logger.info("Captured frame at %.0f°: shape=%s", angle, frame.shape)
        self.motors.chin_up()
        self.motors.chin_down()
        self.motors.center_chin()
        self.motors.lower_head_down(duration_sec=0.3)
        reply = self.gemini.generate_text("Say hello in one sentence.")
        self.logger.info("Gemini test reply: %s", reply)
        self.cloud.upload_log("INFO", "SELF_TEST", "All subsystems passed self-test.")
        self.logger.info("=== Self-Test Complete ===")

    def shutdown(self) -> None:
        with self._state_lock:
            if self._shutdown_done:
                return
            self._shutdown_done = True
        self.logger.info("Shutting down Classroom Robot Controller...")
        self._shutdown_event.set()
        self._stop_active_mode()
        self.motors.stop_drive()
        self.cloud.stop()
        self.enroller.close()
        proctor = self.modes.get(RobotState.EXAM_PROCTOR)
        if proctor is not None and hasattr(proctor, "analyzer"):
            proctor.analyzer.close()  # type: ignore[attr-defined]
        self.battery.close()
        self.ultrasonic.close()
        self.camera.close()
        self.audio.close()
        self.motors.close()
        self.logger.info("Shutdown complete.")


def interactive_console(robot: ClassroomRobotController) -> None:
    menu = (
        "\n============================================================\n"
        f" Autonomous 5-in-1 Classroom Robot [{'SIMULATION' if config.SIMULATION_MODE else 'PI 5'}]\n"
        "============================================================\n"
        "  1 | Tutor Mode (Syllabus Planner & Interactive Q&A)\n"
        "  2 | Attendance Mode (Head-Lift + 180° Sweep + Face Rec)\n"
        "  3 | Lab Assistant Mode (Voice Request & Component Delivery)\n"
        "  4 | Circuit Debugger Mode (Vision Analysis & Fix Loop)\n"
        "  5 | Exam Proctor Mode (Hall Patrol & Head-Pose Detection)\n"
        "  f  | Enroll Student Face ID (3-step: Blink Straight -> Left -> Right)\n"
        "  l  | Set classroom location (1st Year, 2nd Year, 3rd Year, ...)\n"
        "  cu | Chin UP (tilt servo up)   | cd | Chin DOWN   | cc | Chin Center\n"
        "  s  | Stop current mode (IDLE)\n"
        "  e | Emergency Stop\n"
        "  t | Run quick hardware/AI self-test\n"
        "  q | Quit\n"
        "------------------------------------------------------------"
    )
    print(menu)

    while not robot._shutdown_event.is_set():
        try:
            cmd = input("\n[ROBOT CLI] Select command (1-5, s, e, t, q): ").strip().lower()
        except (EOFError, KeyboardInterrupt):
            break

        if cmd in ("q", "quit", "exit"):
            break
        if cmd == "f":
            sname = input("Student Name (e.g. Owshik): ").strip()
            if sname:
                sid = input(f"Student ID [default {safe_student_id(sname).upper()}]: ").strip()
                sid = sid or safe_student_id(sname).upper()
                robot.enroller.enroll_student_guided_3step(
                    student_id=sid, name=sname, class_year=robot.current_location
                )
        elif cmd == "l":
            print("Classes:", ", ".join(config.CLASSROOM_LOCATIONS))
            new_loc = input("Enter classroom location (e.g. 1st Year, 2nd Year, 3rd Year): ").strip()
            if new_loc:
                robot.set_location(new_loc)
        elif cmd == "cu":
            robot.motors.chin_up()
        elif cmd == "cd":
            robot.motors.chin_down()
        elif cmd == "cc":
            robot.motors.center_chin()
        elif cmd == "s":
            robot.transition_to(RobotState.IDLE)
        elif cmd == "e":
            robot.transition_to(RobotState.EMERGENCY_STOP)
        elif cmd == "t":
            robot.run_self_test()
        elif cmd in MODE_ALIASES:
            target = MODE_ALIASES[cmd]
            robot.transition_to(target)
            # In interactive PC mode, wait so stdin isn't fought over by STT text fallback
            if config.SIMULATION_MODE:
                robot.wait_for_active_mode()
        elif cmd:
            print(f"Unknown command: {cmd!r}")


def main() -> None:
    setup_logging()
    parser = argparse.ArgumentParser(
        description="Autonomous 5-in-1 Classroom & Lab AI Robot (Raspberry Pi 5)"
    )
    parser.add_argument(
        "--mode",
        type=str,
        default=None,
        help="Immediately run mode: 1/tutor, 2/attendance, 3/lab, 4/circuit, 5/proctor",
    )
    parser.add_argument(
        "--self-test",
        action="store_true",
        help="Run a quick non-interactive subsystem self-test and exit.",
    )
    parser.add_argument(
        "--headless",
        action="store_true",
        help="Run without interactive CLI (cloud/remote control daemon mode for Pi 5).",
    )
    args = parser.parse_args()

    robot = ClassroomRobotController()

    def _handle_signal(signum: int, _frame: Any) -> None:
        logging.getLogger("robot.main").info("Received signal %d; shutting down...", signum)
        robot.shutdown()
        sys.exit(0)

    signal.signal(signal.SIGINT, _handle_signal)
    signal.signal(signal.SIGTERM, _handle_signal)

    robot.start()
    try:
        if args.self_test:
            robot.run_self_test()
        elif args.mode:
            target = MODE_ALIASES.get(args.mode.strip().lower())
            if not target:
                print(f"Invalid --mode: {args.mode}")
                sys.exit(1)
            robot.transition_to(target)
            robot.wait_for_active_mode()
        elif args.headless or not sys.stdin.isatty():
            logging.getLogger("robot.main").info("Running in headless cloud-controlled mode.")
            while not robot._shutdown_event.is_set():
                time.sleep(1.0)
        else:
            interactive_console(robot)
    finally:
        robot.shutdown()


if __name__ == "__main__":
    main()
