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


class TestGuided3StepFaceEnrollment(unittest.TestCase):
    def test_3step_blink_left_right_enrollment_and_multi_angle_loading(self) -> None:
        import tempfile
        from unittest.mock import MagicMock
        import numpy as np
        from core import face_enrollment as fe
        from modes import mode2_attendance as m2

        orig_dir = config.STUDENT_FACES_DIR
        orig_fe_meta = fe.STUDENTS_META_PATH
        orig_m2_meta = m2.STUDENTS_META_PATH

        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            config.STUDENT_FACES_DIR = tmp_path
            fe.STUDENTS_META_PATH = tmp_path / "students.json"
            m2.STUDENTS_META_PATH = tmp_path / "students.json"
            try:
                fake_frame = np.full((240, 320, 3), 120, dtype=np.uint8)
                cam = MagicMock()
                cam.capture_frame.return_value = fake_frame
                cam.encode_base64_thumbnail.return_value = "ZmFrZQ=="

                status_events: list[dict] = []
                student_uploads: list[tuple[str, dict]] = []
                cloud = MagicMock()
                cloud.upload_enrollment_status.side_effect = status_events.append
                cloud.upload_enrolled_student.side_effect = lambda student_id, student_data: student_uploads.append(
                    (student_id, student_data)
                )

                enroller = fe.FaceEnrollmentManager(camera=cam, audio=None, cloud=cloud)
                # Sequence: Step 1 (open -> blink closed -> reopen), Step 2 (yaw=-22°), Step 3 (yaw=+24°)
                pose_seq = iter(
                    [
                        fe.FacePoseMetrics(face_detected=True, yaw_deg=0.0, ear=0.30, sharpness=80.0),
                        fe.FacePoseMetrics(face_detected=True, yaw_deg=1.0, ear=0.16, sharpness=85.0),
                        fe.FacePoseMetrics(face_detected=True, yaw_deg=0.0, ear=0.31, sharpness=90.0),
                        fe.FacePoseMetrics(face_detected=True, yaw_deg=-22.0, ear=0.28, sharpness=88.0),
                        fe.FacePoseMetrics(face_detected=True, yaw_deg=24.0, ear=0.28, sharpness=87.0),
                    ]
                )
                enroller.analyzer.analyze = lambda _f: next(  # type: ignore[method-assign]
                    pose_seq,
                    fe.FacePoseMetrics(face_detected=True, yaw_deg=24.0, ear=0.28, sharpness=87.0),
                )

                orig_capture = enroller._capture_step_frame
                enroller._capture_step_frame = lambda pose, timeout_sec=18.0, min_wait_sec=0.0, on_frame=None: orig_capture(  # type: ignore[method-assign]
                    pose=pose, timeout_sec=timeout_sec, min_wait_sec=0.0, on_frame=on_frame
                )

                rec = enroller.enroll_student_guided_3step(
                    student_id="STU_OWSHIK",
                    name="Owshik",
                    class_year="1st Year",
                    timeout_per_step_sec=3.0,
                )
                self.assertEqual(rec["name"], "Owshik")
                self.assertEqual(rec["pose_verified"], {"straight": True, "left": True, "right": True})
                self.assertEqual(set(rec["images"].keys()), {"straight", "left", "right"})
                for fname in rec["images"].values():
                    self.assertTrue((tmp_path / fname).exists())
                self.assertEqual(status_events[-1]["status"], "COMPLETED")
                self.assertEqual(len(student_uploads), 1)
                self.assertEqual(student_uploads[0][0], "STU_OWSHIK")

                # Attendance backend must load all 3 angle templates for Owshik
                backend = m2.FaceRecognizerBackend()
                self.assertEqual(len(backend.enrolled_roster), 1)
                self.assertEqual(backend.known_ids.count("STU_OWSHIK"), 3)
                enroller.close()
            finally:
                config.STUDENT_FACES_DIR = orig_dir
                fe.STUDENTS_META_PATH = orig_fe_meta
                m2.STUDENTS_META_PATH = orig_m2_meta


class TestClassFilteringHealthBatteryAndSummary(unittest.TestCase):
    def test_class_wise_attendance_filtering(self) -> None:
        import json
        import tempfile
        import cv2
        import numpy as np
        from modes import mode2_attendance as m2

        orig_dir = config.STUDENT_FACES_DIR
        orig_meta = m2.STUDENTS_META_PATH
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            config.STUDENT_FACES_DIR = tmp_path
            m2.STUDENTS_META_PATH = tmp_path / "students.json"
            try:
                img = np.full((120, 120, 3), 100, dtype=np.uint8)
                cv2.imwrite(str(tmp_path / "s1.jpg"), img)
                cv2.imwrite(str(tmp_path / "s2.jpg"), img)
                m2.STUDENTS_META_PATH.write_text(
                    json.dumps(
                        {
                            "students": [
                                {"id": "S1", "name": "Arjun", "class_year": "1st Year", "image_file": "s1.jpg"},
                                {"id": "S2", "name": "Owshik", "class_year": "2nd Year", "image_file": "s2.jpg"},
                            ]
                        }
                    ),
                    encoding="utf-8",
                )
                backend = m2.FaceRecognizerBackend()
                backend.load_enrolled_students(class_year="2nd Year")
                self.assertEqual([s["student_id"] for s in backend.enrolled_roster], ["S2"])
                backend.load_enrolled_students(class_year="1st Year")
                self.assertEqual([s["student_id"] for s in backend.enrolled_roster], ["S1"])
            finally:
                config.STUDENT_FACES_DIR = orig_dir
                m2.STUDENTS_META_PATH = orig_meta

    def test_monthly_attendance_percentage_and_low_attendance_alerts(self) -> None:
        from datetime import date
        from core.cloud_sync import CloudSyncManager

        cloud = CloudSyncManager()
        cloud.enabled = True
        mock_att = {
            "2026-02-01": {
                "location": "1st Year",
                "present": [{"student_id": "S1", "name": "Arjun"}, {"student_id": "S2", "name": "Owshik"}],
                "absent": [],
            },
            "2026-02-02": {
                "location": "1st Year",
                "present": [{"student_id": "S1", "name": "Arjun"}],
                "absent": [{"student_id": "S2", "name": "Owshik"}],
            },
            "2026-02-03": {
                "location": "1st Year",
                "present": [{"student_id": "S1", "name": "Arjun"}],
                "absent": [{"student_id": "S2", "name": "Owshik"}],
            },
            "2026-02-04": {
                "location": "1st Year",
                "present": [{"student_id": "S1", "name": "Arjun"}, {"student_id": "S2", "name": "Owshik"}],
                "absent": [],
            },
        }
        uploaded: list[tuple] = []
        cloud.get_node = lambda path: mock_att if path == "robot/attendance" else None  # type: ignore[method-assign]
        cloud._enqueue_upload = lambda op, path, payload, critical=False: uploaded.append((path, payload))  # type: ignore[method-assign]

        summary = cloud.compute_and_upload_monthly_summary(reference_date=date(2026, 2, 4))
        self.assertEqual(summary["students"]["S1"]["attendance_pct"], 100.0)
        self.assertFalse(summary["students"]["S1"]["low_attendance"])
        self.assertEqual(summary["students"]["S2"]["attendance_pct"], 50.0)
        self.assertTrue(summary["students"]["S2"]["low_attendance"])
        self.assertEqual(summary["low_attendance_count"], 1)
        self.assertEqual(uploaded[-1][0], "robot/attendance_summary")

    def test_system_health_battery_and_ultrasonic_sensors(self) -> None:
        from core.sensors import BatteryMonitor, UltrasonicSensor
        from core.system_health import get_system_health

        health = get_system_health()
        self.assertIn("cpu_temp_c", health)
        self.assertIn("ram_pct", health)
        self.assertIn("wifi_signal_pct", health)

        bat = BatteryMonitor(simulation_mode=True)
        bat._sim_voltage = 11.0
        low_reading = bat.read()
        self.assertTrue(low_reading["low_battery"])
        self.assertLessEqual(low_reading["battery_pct"], 20.0)
        bat.close()

        ultra = UltrasonicSensor(simulation_mode=True)
        ultra._sim_distance_cm = 20.0
        self.assertTrue(ultra.is_obstacle_close(threshold_cm=35.0))
        ultra._sim_distance_cm = 120.0
        self.assertFalse(ultra.is_obstacle_close(threshold_cm=35.0))
        ultra.close()


class TestStaffReviewFaceEnrollment(unittest.TestCase):
    """Robot waits for staff: OK saves, Reattempt re-captures, Cancel/timeout store NOTHING."""

    def _make(self, tmp_path):
        import numpy as np
        from unittest.mock import MagicMock
        from core import face_enrollment as fe

        config.STUDENT_FACES_DIR = tmp_path
        fe.STUDENTS_META_PATH = tmp_path / "students.json"
        statuses: list = []
        cloud = MagicMock()
        cloud.upload_enrollment_status.side_effect = statuses.append
        enroller = fe.FaceEnrollmentManager(camera=MagicMock(), audio=None, cloud=cloud)
        frame = np.full((180, 240, 3), 90, dtype=np.uint8)
        captures: list = []

        def fake_capture(student_id, name, class_year="", timeout_per_step_sec=18.0, on_frame=None, commit=True):
            captures.append(enroller.attempt)
            return ({"straight": frame, "left": frame, "right": frame}, {"straight": True, "left": True, "right": True})

        enroller.enroll_student_guided_3step = fake_capture  # type: ignore[method-assign]
        return fe, enroller, statuses, captures

    def test_reattempt_then_ok_saves_once(self) -> None:
        import json
        import tempfile

        orig_dir = config.STUDENT_FACES_DIR
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            fe, enroller, statuses, captures = self._make(tmp_path)
            try:
                def decide():
                    return {
                        "student_id": "STU9", "request_timestamp": 555, "attempt": enroller.attempt,
                        "decision": "reattempt" if enroller.attempt == 1 else "accept", "timestamp": 1,
                    }

                record = enroller.enroll_with_review(
                    "STU9", "Owshik", "1st Year", request_timestamp=555,
                    get_decision=decide, decision_timeout_sec=5, poll_interval_sec=0.05,
                )
                self.assertIsNotNone(record)
                self.assertEqual(captures, [1, 2])  # first scan rejected, second accepted
                kinds = [s["status"] for s in statuses]
                self.assertEqual(kinds.count("REVIEW"), 2)
                self.assertIn("REATTEMPT", kinds)
                self.assertEqual(kinds[-1], "COMPLETED")
                review = next(s for s in statuses if s["status"] == "REVIEW")
                self.assertEqual(set(review["previews"]), {"straight", "left", "right"})
                self.assertEqual(review["request_timestamp"], 555)
                saved = json.loads((tmp_path / "students.json").read_text(encoding="utf-8"))
                self.assertEqual([s["id"] for s in saved["students"]], ["STU9"])
            finally:
                enroller.close()
                config.STUDENT_FACES_DIR = orig_dir

    def test_cancel_timeout_and_foreign_decisions_save_nothing(self) -> None:
        import tempfile

        orig_dir = config.STUDENT_FACES_DIR
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            fe, enroller, statuses, _ = self._make(tmp_path)
            try:
                cancel = lambda: {"student_id": "S1", "request_timestamp": 7, "attempt": 1, "decision": "cancel"}
                self.assertIsNone(enroller.enroll_with_review(
                    "S1", "A", request_timestamp=7, get_decision=cancel, decision_timeout_sec=2, poll_interval_sec=0.05))
                self.assertEqual(statuses[-1]["status"], "CANCELLED")

                # Decision for another student / another session / another attempt must be ignored -> EXPIRED
                for bad in (
                    {"student_id": "OTHER", "request_timestamp": 7, "attempt": 1, "decision": "accept"},
                    {"student_id": "S1", "request_timestamp": 999, "attempt": 1, "decision": "accept"},
                    {"student_id": "S1", "request_timestamp": 7, "attempt": 9, "decision": "accept"},
                    {"student_id": "S1", "request_timestamp": 7, "attempt": 1, "decision": "delete_all"},
                ):
                    self.assertIsNone(enroller.enroll_with_review(
                        "S1", "A", request_timestamp=7, get_decision=lambda b=bad: b,
                        decision_timeout_sec=0.3, poll_interval_sec=0.05))
                    self.assertEqual(statuses[-1]["status"], "EXPIRED")
                self.assertFalse((tmp_path / "students.json").exists())
            finally:
                enroller.close()
                config.STUDENT_FACES_DIR = orig_dir


class TestRobotFirebaseAuth(unittest.TestCase):
    def test_replay_protection_rejects_stale_and_untimestamped_commands(self) -> None:
        import time as _t
        from core.cloud_sync import CloudSyncManager

        now_ms = int(_t.time() * 1000)
        self.assertFalse(CloudSyncManager.is_stale_command({"action": "forward", "timestamp": now_ms}))
        self.assertTrue(CloudSyncManager.is_stale_command({"action": "forward", "timestamp": now_ms - 10 * 60 * 1000}))
        self.assertTrue(CloudSyncManager.is_stale_command({"action": "forward", "timestamp": now_ms + 10 * 60 * 1000}))
        self.assertTrue(CloudSyncManager.is_stale_command({"action": "forward"}))
        self.assertTrue(CloudSyncManager.is_stale_command({"action": "forward", "timestamp": "now"}))
        # Power actions must be much fresher (30 s) than normal commands (90 s)
        self.assertTrue(CloudSyncManager.is_stale_command({"action": "safe_shutdown", "timestamp": now_ms - 60 * 1000}))
        self.assertFalse(CloudSyncManager.is_stale_command({"action": "forward", "timestamp": now_ms - 60 * 1000}))
        self.assertFalse(CloudSyncManager.is_stale_command({"action": "reboot", "timestamp": now_ms - 5 * 1000}))
    def test_token_sign_in_refresh_and_failure_backoff(self) -> None:
        from unittest.mock import MagicMock, patch
        from core.firebase_auth import FirebaseRestAuth

        def fake_resp(status: int, body: dict) -> MagicMock:
            r = MagicMock()
            r.status_code = status
            r.json.return_value = body
            return r

        auth = FirebaseRestAuth("KEY", "robot@example.com", "pw")
        self.assertTrue(auth.configured)
        with patch("core.firebase_auth.requests.post") as post:
            post.return_value = fake_resp(
                200, {"idToken": "T1", "refreshToken": "R1", "expiresIn": "3600", "localId": "uid1"}
            )
            self.assertEqual(auth.get_token(), "T1")
            self.assertEqual(auth.get_token(), "T1")  # cached, no second HTTP call
            self.assertEqual(post.call_count, 1)

            auth._expires_at = 0.0  # force expiry -> uses refresh token
            post.return_value = fake_resp(
                200, {"id_token": "T2", "refresh_token": "R2", "expires_in": "3600"}
            )
            self.assertEqual(auth.get_token(), "T2")
            self.assertIn("securetoken", post.call_args.args[0])

        bad = FirebaseRestAuth("KEY", "robot@example.com", "wrong")
        with patch("core.firebase_auth.requests.post") as post:
            post.return_value = fake_resp(400, {"error": {"message": "INVALID_PASSWORD"}})
            self.assertEqual(bad.get_token(), "")
            self.assertEqual(bad.get_token(), "")  # back-off: no hammering the auth API
            self.assertEqual(post.call_count, 1)

        self.assertFalse(FirebaseRestAuth("", "", "").configured)


class TestRealtimeControlsStatusInFirebase(unittest.TestCase):
    def test_manual_controls_publish_full_controls_inside_robot_status(self) -> None:
        from main import ClassroomRobotController

        robot = ClassroomRobotController()
        uploaded: list[dict] = []
        robot.cloud.upload_status = uploaded.append  # type: ignore[method-assign]
        robot.audio.speak = lambda *_a, **_kw: None  # type: ignore[method-assign]
        try:
            robot._on_manual_control({"action": "forward", "speed": 0.7})
            self.assertTrue(uploaded)
            c = uploaded[-1]["controls"]
            self.assertEqual(c["drive_direction"], "FORWARD")
            self.assertAlmostEqual(c["left_motor_pwm"], 0.7, places=2)
            self.assertAlmostEqual(c["right_motor_pwm"], 0.7, places=2)
            self.assertEqual(c["last_action"], "forward")
            self.assertNotIn("head_state", uploaded[-1]["motors"])

            robot._on_manual_control({"action": "pan", "angle": 45})
            self.assertAlmostEqual(uploaded[-1]["controls"]["pan_angle_deg"], 45.0, places=1)

            robot._on_manual_control({"action": "chin", "angle": 25})
            self.assertAlmostEqual(uploaded[-1]["controls"]["chin_angle_deg"], 25.0, places=1)
            self.assertEqual(uploaded[-1]["controls"]["chin_state"], "UP")

            robot._on_manual_control({"action": "speak", "text": "Vanakkam students"})
            self.assertEqual(uploaded[-1]["controls"]["last_announcement"], "Vanakkam students")

            robot._on_manual_control({"action": "stop"})
            self.assertEqual(uploaded[-1]["controls"]["drive_direction"], "STOPPED")
            self.assertEqual(uploaded[-1]["controls"]["left_motor_pwm"], 0.0)
        finally:
            robot.shutdown()
            # Idempotent second shutdown must not raise
            robot.shutdown()

    def test_cloud_sync_401_auto_refresh_and_stale_enroll_guard(self) -> None:
        from unittest.mock import MagicMock, patch
        from core.cloud_sync import CloudSyncManager

        cloud = CloudSyncManager()
        cloud.enabled = True
        cloud.firebase_url = "https://example.firebaseio.com"
        fake_auth = MagicMock()
        fake_auth.get_token.side_effect = ["EXPIRED_TOK", "FRESH_TOK"]
        cloud._auth = fake_auth

        r401 = MagicMock(status_code=401)
        r200 = MagicMock(status_code=200)
        r200.json.return_value = {"state": "IDLE"}
        with patch("core.cloud_sync.requests.get", side_effect=[r401, r200]):
            res = cloud.get_node("robot/status")
        self.assertEqual(res, {"state": "IDLE"})
        fake_auth.invalidate.assert_called_once()

        # Stale enroll_request left in Firebase must NOT fire on robot boot
        fired: list[dict] = []
        cloud.on_enroll_request = fired.append
        old_ts = int((time.time() - 600) * 1000)
        cloud.get_node = lambda p: {"name": "Owshik", "timestamp": old_ts} if p == "robot/enroll_request" else None  # type: ignore[method-assign]
        cloud._check_remote_nodes()
        self.assertEqual(fired, [])

    def test_camera_manager_lifecycle_sharpness_and_thumbnail(self) -> None:
        from core.camera import CameraManager

        cam = CameraManager(simulation_mode=True)
        self.assertFalse(cam.is_running)
        self.assertEqual(cam.backend_name, "closed")
        cam.start()
        try:
            self.assertTrue(cam.is_running)
            self.assertIn(cam.backend_name, ("opencv-webcam", "synthetic"))
            frame = cam.capture_sharpest_frame(samples=2, delay_sec=0.01)
            self.assertEqual(len(frame.shape), 3)
            self.assertGreaterEqual(cam.sharpness_score(frame), 0.0)
            b64 = cam.encode_base64_thumbnail(frame, max_width=240, quality=60)
            self.assertTrue(len(b64) > 100)
        finally:
            cam.close()
        self.assertFalse(cam.is_running)

    def test_student_face_id_stored_in_year_folders(self) -> None:
        import tempfile
        import numpy as np
        import core.face_enrollment as fe
        import modes.mode2_attendance as m2

        orig_dir = config.STUDENT_FACES_DIR
        orig_fe_meta = fe.STUDENTS_META_PATH
        orig_m2_meta = m2.STUDENTS_META_PATH
        with tempfile.TemporaryDirectory() as tmp:
            tmp_path = Path(tmp)
            config.STUDENT_FACES_DIR = tmp_path
            fe.STUDENTS_META_PATH = tmp_path / "students.json"
            m2.STUDENTS_META_PATH = tmp_path / "students.json"
            try:
                enroller = fe.FaceEnrollmentManager(camera=None, audio=None, cloud=None)
                img = np.full((120, 120, 3), 140, dtype=np.uint8)
                for sid, name, year_label, expected_folder in [
                    ("S101", "Asha", "1st Year", "1 year"),
                    ("S202", "Bala", "2nd Year", "2 year"),
                    ("S303", "Chitra", "3rd Year", "3 year"),
                ]:
                    rec = enroller.save_student_record(
                        student_id=sid,
                        name=name,
                        frames_by_pose={"straight": img, "left": img, "right": img},
                        class_year=year_label,
                    )
                    self.assertEqual(rec["year_folder"], expected_folder)
                    for pose in ("straight", "left", "right"):
                        self.assertTrue((tmp_path / expected_folder / f"{sid}_{pose}.jpg").exists())
                        self.assertEqual(rec["images"][pose], f"{expected_folder}/{sid}_{pose}.jpg")

                # Verify Attendance backend loads the 2nd Year images from `2 year/`
                recog = m2.FaceRecognizerBackend()
                recog.load_enrolled_students(class_year="2nd Year")
                self.assertEqual([r["student_id"] for r in recog.enrolled_roster], ["S202"])
                self.assertTrue(len(recog.known_hists) >= 3)
            finally:
                config.STUDENT_FACES_DIR = orig_dir
                fe.STUDENTS_META_PATH = orig_fe_meta
                m2.STUDENTS_META_PATH = orig_m2_meta

    def test_subjects_lesson_plan_exports_txt_and_pdf(self) -> None:
        import tempfile
        from modes.mode1_tutor import export_lesson_plan_files

        with tempfile.TemporaryDirectory() as tmp:
            subjects_dir = Path(tmp) / "subjects"
            schedule = {
                "course_title": "EE301 Embedded Systems",
                "days": [
                    {
                        "day": 1,
                        "topic": "GPIO and PWM Basics",
                        "key_points": ["GPIO pins read or drive digital signals.", "PWM controls motor speed."],
                        "quiz_question": "What does PWM stand for?",
                    },
                    {
                        "day": 2,
                        "topic": "Servo Control",
                        "key_points": ["180 degree pan servo uses GPIO 18."],
                        "quiz_question": "Which pin drives the pan servo?",
                    },
                ],
            }
            txt_path, pdf_path = export_lesson_plan_files(schedule, subjects_dir=subjects_dir)
            self.assertTrue(txt_path.exists())
            self.assertTrue(pdf_path.exists())
            self.assertIn("GPIO and PWM Basics", txt_path.read_text(encoding="utf-8"))
            pdf_bytes = pdf_path.read_bytes()
            self.assertTrue(pdf_bytes.startswith(b"%PDF-1.4"))
            self.assertIn(b"%%EOF", pdf_bytes)


if __name__ == "__main__":
    unittest.main()
