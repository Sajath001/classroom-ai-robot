"""
Automated Unit & Integration Tests for Classroom Robot (Zero-Hardware Simulation).

Run with:
    python -m unittest discover -s tests -v
"""

from __future__ import annotations

import os
import sys
import time
import unittest
from pathlib import Path

# Force simulation + console audio before importing project modules
os.environ["SIMULATION_MODE"] = "true"
os.environ["TTS_ENGINE"] = "console"
os.environ["STT_ENGINE"] = "console"
os.environ["GEMINI_API_KEY"] = ""
os.environ["FIREBASE_URL"] = ""

PROJECT_ROOT = Path(__file__).resolve().parent.parent
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

import config  # noqa: E402
from core.audio import AudioManager  # noqa: E402
from core.hardware_hal import HardwareHAL  # noqa: E402
from core.motors import MotorController  # noqa: E402


class TestHardwareAndMotors(unittest.TestCase):
    def setUp(self) -> None:
        self.hal = HardwareHAL(simulation_mode=True)
        self.motors = MotorController(self.hal)

    def tearDown(self) -> None:
        self.motors.close()

    def test_drive_watchdog_auto_stops(self) -> None:
        self.motors.forward(speed=0.6, watchdog_sec=0.15)
        self.assertGreater(abs(self.motors.left_motor.value), 0.0)
        time.sleep(0.30)
        self.assertEqual(self.motors.left_motor.value, 0.0)
        self.assertEqual(self.motors.right_motor.value, 0.0)

    def test_emergency_stop_blocks_motion(self) -> None:
        self.motors.emergency_stop()
        self.assertTrue(self.motors.is_estop_active)
        self.motors.forward(speed=0.8)
        self.assertEqual(self.motors.left_motor.value, 0.0)
        self.motors.clear_emergency_stop()
        self.assertFalse(self.motors.is_estop_active)

    def test_head_lift_state_transitions(self) -> None:
        self.assertTrue(self.motors.lift_head_up(duration_sec=0.05, force=True))
        self.assertEqual(self.motors.head_state, "UP")
        self.assertTrue(self.motors.lower_head_down(duration_sec=0.05, force=True))
        self.assertEqual(self.motors.head_state, "DOWN")

    def test_smooth_servo_sweep(self) -> None:
        angles = list(
            self.motors.sweep_180(step_deg=90, settle_sec=0.01, return_to_center=True)
        )
        self.assertEqual(angles, [-90.0, 0.0, 90.0])
        self.assertEqual(self.motors.current_pan_angle, 0.0)

    def test_chin_servo_up_down_and_center(self) -> None:
        self.assertTrue(self.motors.chin_up())
        self.assertEqual(self.motors.chin_state, "UP")
        self.assertEqual(self.motors.current_chin_angle, config.MOTION.chin_up_angle)

        self.assertTrue(self.motors.chin_down())
        self.assertEqual(self.motors.chin_state, "DOWN")
        self.assertEqual(self.motors.current_chin_angle, config.MOTION.chin_down_angle)

        self.assertTrue(self.motors.center_chin())
        self.assertEqual(self.motors.chin_state, "CENTER")
        self.assertEqual(self.motors.current_chin_angle, 0.0)

        # Clamps safely to configured min/max limits
        self.assertTrue(self.motors.chin_to(120.0, settle_sec=0.01))
        self.assertEqual(self.motors.current_chin_angle, config.MOTION.chin_servo_max_angle)
        self.assertTrue(self.motors.chin_to(-120.0, settle_sec=0.01))
        self.assertEqual(self.motors.current_chin_angle, config.MOTION.chin_servo_min_angle)

    def test_hal_device_states_telemetry(self) -> None:
        states = self.hal.get_device_states()
        self.assertIn("left_drive", states)
        self.assertIn("pan_servo", states)


class TestAudioPriorityQueue(unittest.TestCase):
    def test_priority_and_non_blocking_speak(self) -> None:
        audio = AudioManager()
        try:
            audio.speak("Normal message", blocking=False)
            audio.speak("Urgent safety warning", blocking=True, priority=True)
            audio.wait_until_quiet(timeout=3.0)
        finally:
            audio.close()

    def test_tamil_script_detection(self) -> None:
        from core.audio import detect_text_language

        self.assertEqual(detect_text_language("வணக்கம் மாணவர்களே"), "ta")
        self.assertEqual(detect_text_language("Hello students, what is PWM?"), "en")


class TestOptionalVisionAndCloud(unittest.TestCase):
    def test_cloud_config_clamping(self) -> None:
        try:
            from core.cloud_sync import CloudSyncManager
        except ImportError:
            self.skipTest("requests not installed in base Python")

        CloudSyncManager._apply_motion_config(
            {
                "default_drive_speed": 99.0,
                "head_lift_up_sec": -5.0,
                "language_mode": "tamil",
                "tamil_voice": "ta-IN-ValluvarNeural",
                "enable_research": False,
            }
        )
        self.assertEqual(config.MOTION.default_drive_speed, 1.0)
        self.assertEqual(config.MOTION.head_lift_up_sec, 0.2)
        self.assertEqual(config.AUDIO.language_mode, "tamil")
        self.assertEqual(config.AUDIO.tamil_voice, "ta-IN-ValluvarNeural")
        self.assertFalse(config.AUDIO.enable_research)
        # Restore defaults
        config.MOTION.default_drive_speed = 0.65
        config.MOTION.head_lift_up_sec = 2.5
        config.AUDIO.language_mode = "auto"
        config.AUDIO.tamil_voice = "ta-IN-PallaviNeural"
        config.AUDIO.enable_research = True

    def test_camera_and_gemini_mock(self) -> None:
        try:
            from core.camera import CameraManager
            from core.gemini_client import ConversationMemory, GeminiClient
        except ImportError:
            self.skipTest("cv2/PIL not installed in base Python")

        cam = CameraManager(simulation_mode=True)
        cam.start()
        try:
            frame = cam.capture_sharpest_frame(samples=2, delay_sec=0.01)
            self.assertEqual(frame.ndim, 3)
            thumb = cam.encode_base64_thumbnail(frame)
            self.assertGreater(len(thumb), 50)
        finally:
            cam.close()

        gem = GeminiClient(api_key="")
        mem = ConversationMemory()
        sched = gem.generate_json("Convert this syllabus into a schedule", memory=mem)
        self.assertIn("days", sched)

        # Bilingual Tamil, Tanglish & English Q&A checks
        ta_res = gem.ask_bilingual_with_research("PWM என்றால் என்ன?", memory=mem)
        self.assertEqual(ta_res["reply_language"], "ta")
        self.assertTrue(ta_res["researched"])

        tanglish_res = gem.ask_bilingual_with_research("LED burn aagama irukka enna pannanum?")
        self.assertEqual(tanglish_res["reply_language"], "ta")

        en_res = gem.ask_bilingual_with_research("What is Ohm's Law?")
        self.assertEqual(en_res["reply_language"], "en")


class TestObstacleAvoidance(unittest.TestCase):
    def setUp(self) -> None:
        self._orig_cfg = (
            config.OBSTACLE.enabled,
            config.OBSTACLE.check_interval_sec,
            config.OBSTACLE.backup_sec,
            config.OBSTACLE.detour_turn_sec,
            config.OBSTACLE.detour_sidestep_sec,
            config.OBSTACLE.recenter_after_pass,
            config.OBSTACLE.max_detour_attempts,
            config.MOTION.servo_smooth_delay_sec,
            config.MOTION.servo_settle_sec,
        )
        config.OBSTACLE.enabled = True
        config.OBSTACLE.check_interval_sec = 0.02
        config.OBSTACLE.backup_sec = 0.05
        config.OBSTACLE.detour_turn_sec = 0.04
        config.OBSTACLE.detour_sidestep_sec = 0.06
        config.OBSTACLE.recenter_after_pass = True
        config.OBSTACLE.max_detour_attempts = 2
        config.MOTION.servo_smooth_delay_sec = 0.0
        config.MOTION.servo_settle_sec = 0.01

    def tearDown(self) -> None:
        (
            config.OBSTACLE.enabled,
            config.OBSTACLE.check_interval_sec,
            config.OBSTACLE.backup_sec,
            config.OBSTACLE.detour_turn_sec,
            config.OBSTACLE.detour_sidestep_sec,
            config.OBSTACLE.recenter_after_pass,
            config.OBSTACLE.max_detour_attempts,
            config.MOTION.servo_smooth_delay_sec,
            config.MOTION.servo_settle_sec,
        ) = self._orig_cfg

    @staticmethod
    def _make_clear_frame():
        import numpy as np

        frame = np.zeros((360, 640, 3), dtype=np.uint8)
        frame[:] = (40, 42, 48)
        return frame

    @staticmethod
    def _make_blocked_frame():
        import cv2
        import numpy as np

        frame = np.zeros((360, 640, 3), dtype=np.uint8)
        frame[:] = (40, 42, 48)
        # Draw a large high-contrast obstacle block in the center lower-to-mid ROI
        cv2.rectangle(frame, (235, 175), (405, 330), (245, 245, 245), -1)
        for y in range(185, 325, 12):
            cv2.line(frame, (245, y), (395, y), (20, 20, 20), 2)
        return frame

    def test_detector_clear_vs_blocked_frame(self) -> None:
        from core.camera import CameraManager
        from core.obstacle_avoidance import VisionObstacleDetector

        detector = VisionObstacleDetector()
        cam = CameraManager(simulation_mode=True)
        synth_frame = cam._generate_synthetic_frame()
        synth_res = detector.analyze_frame(synth_frame)
        self.assertFalse(synth_res.blocked)

        clear_res = detector.analyze_frame(self._make_clear_frame())
        self.assertFalse(clear_res.blocked)
        self.assertEqual(clear_res.center_clearance, 1.0)

        blocked_res = detector.analyze_frame(self._make_blocked_frame())
        self.assertTrue(blocked_res.blocked)
        self.assertLess(blocked_res.center_clearance, blocked_res.left_clearance)
        self.assertLess(blocked_res.center_clearance, blocked_res.right_clearance)

    def test_avoider_backs_up_scans_detours_and_reaches_target(self) -> None:
        from unittest.mock import MagicMock
        from core.cloud_sync import CloudSyncManager
        from core.obstacle_avoidance import ObstacleAvoider

        hal = HardwareHAL(simulation_mode=True)
        motors = MotorController(hal)
        audio = AudioManager()
        cloud = CloudSyncManager()
        cam = MagicMock()

        clear_frame = self._make_clear_frame()
        blocked_frame = self._make_blocked_frame()
        # 1st forward check: blocked -> scan left (-50°): blocked -> scan right (+50°): clear -> remaining: clear
        frames = iter([blocked_frame, blocked_frame, clear_frame])
        cam.capture_frame.side_effect = lambda: next(frames, clear_frame)

        drive_calls: list[str] = []
        orig_drive = motors.drive_for_duration

        def spy_drive(direction: str, *args, **kwargs):
            drive_calls.append(direction)
            return orig_drive(direction, *args, **kwargs)

        motors.drive_for_duration = spy_drive  # type: ignore[method-assign]

        pan_angles: list[float] = []
        orig_pan = motors.pan_to

        def spy_pan(angle: float, *args, **kwargs):
            pan_angles.append(angle)
            return orig_pan(angle, *args, **kwargs)

        motors.pan_to = spy_pan  # type: ignore[method-assign]

        avoider = ObstacleAvoider(motors, cam, audio, cloud)
        try:
            reached = avoider.navigate_to_target(target_duration_sec=0.12)
            self.assertTrue(reached)
            self.assertIn("backward", drive_calls)
            self.assertIn(-config.OBSTACLE.scan_pan_angle_deg, pan_angles)
            self.assertIn(config.OBSTACLE.scan_pan_angle_deg, pan_angles)
            self.assertEqual(pan_angles[-1], 0.0)
            # Detour picked right (since left scan was blocked, right scan was clear)
            backup_idx = drive_calls.index("backward")
            self.assertEqual(drive_calls[backup_idx + 1], "right")
            self.assertEqual(motors.current_pan_angle, 0.0)
        finally:
            cloud.stop()
            audio.close()
            motors.close()

    def test_avoider_stops_safely_when_completely_boxed_in(self) -> None:
        from unittest.mock import MagicMock
        from core.cloud_sync import CloudSyncManager
        from core.obstacle_avoidance import ObstacleAvoider

        hal = HardwareHAL(simulation_mode=True)
        motors = MotorController(hal)
        audio = AudioManager()
        cloud = CloudSyncManager()
        cam = MagicMock()
        cam.capture_frame.return_value = self._make_blocked_frame()

        avoider = ObstacleAvoider(motors, cam, audio, cloud)
        try:
            reached = avoider.navigate_to_target(target_duration_sec=0.2)
            self.assertFalse(reached)
            self.assertEqual(motors.left_motor.value, 0.0)
            self.assertEqual(motors.right_motor.value, 0.0)
        finally:
            cloud.stop()
            audio.close()
            motors.close()


class TestLocationHeadStateAndAttendanceRetention(unittest.TestCase):
    def test_motor_status_excludes_head_state_and_persists_separately(self) -> None:
        hal = HardwareHAL(simulation_mode=True)
        motors = MotorController(hal)
        events: list[str] = []
        motors.on_head_state_change = events.append
        try:
            self.assertNotIn("head_state", motors.get_status())
            motors.set_head_state_from_cloud("UP")
            self.assertEqual(motors.head_state, "UP")
            # Already UP -> lift_head_up skips moving and does not overwrite
            self.assertTrue(motors.lift_head_up(duration_sec=0.05))
            self.assertEqual(events, [])
            # Lowering updates head state via callback
            self.assertTrue(motors.lower_head_down(duration_sec=0.05))
            self.assertEqual(events[-1], "DOWN")
        finally:
            motors.close()

    def test_rolling_one_month_attendance_retention(self) -> None:
        from datetime import date
        from core.cloud_sync import CloudSyncManager, subtract_months

        self.assertEqual(subtract_months(date(2026, 2, 1), 1), date(2026, 1, 1))
        self.assertEqual(subtract_months(date(2026, 2, 2), 1), date(2026, 1, 2))
        self.assertEqual(subtract_months(date(2026, 2, 3), 1), date(2026, 1, 3))

        # In-memory simulated Firebase /robot/attendance tree
        store: dict[str, dict] = {
            "2026-01-01": {"date": "2026-01-01"},
            "2026-01-02": {"date": "2026-01-02"},
            "2026-01-03": {"date": "2026-01-03"},
            "2026-02-01": {"date": "2026-02-01"},
        }
        cloud = CloudSyncManager()
        cloud.enabled = True
        cloud.get_node = lambda path: dict(store) if path == "robot/attendance" else None  # type: ignore[method-assign]

        def fake_delete(path: str) -> bool:
            key = path.rsplit("/", 1)[-1]
            return store.pop(key, None) is not None

        cloud.delete_node = fake_delete  # type: ignore[method-assign]

        # On 1/2/2026 -> 1/1/2026 is still inside the 1-month window
        self.assertEqual(cloud.prune_old_attendance(reference_date=date(2026, 2, 1)), [])
        self.assertIn("2026-01-01", store)

        # On 2/2/2026 -> 1/1/2026 is automatically deleted
        store["2026-02-02"] = {"date": "2026-02-02"}
        self.assertEqual(cloud.prune_old_attendance(reference_date=date(2026, 2, 2)), ["2026-01-01"])
        self.assertNotIn("2026-01-01", store)
        self.assertIn("2026-01-02", store)

        # On 3/2/2026 -> 2/1/2026 is automatically deleted
        store["2026-02-03"] = {"date": "2026-02-03"}
        self.assertEqual(cloud.prune_old_attendance(reference_date=date(2026, 2, 3)), ["2026-01-02"])
        self.assertNotIn("2026-01-02", store)
        self.assertIn("2026-01-03", store)


if __name__ == "__main__":
    unittest.main()
