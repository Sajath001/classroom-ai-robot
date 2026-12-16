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


if __name__ == "__main__":
    unittest.main()
