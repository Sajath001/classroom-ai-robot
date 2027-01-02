"""
Central configuration for the Autonomous 5-in-1 Classroom & Lab AI Robot.

Toggle `SIMULATION_MODE` to switch between:
  - True  : PC / zero-hardware development (mocked GPIO/motors/servo, OpenCV webcam)
  - False : Raspberry Pi 5 hardware (gpiozero + lgpio pin factory, picamera2 Cam Module 3)
"""

from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, Optional

# Base directories
BASE_DIR = Path(__file__).resolve().parent
DATA_DIR = BASE_DIR / "data"
STUDENTS_FACE_IDS_DIR = BASE_DIR / "students face ids"
STUDENT_YEAR_FOLDERS = ("1 year", "2 year", "3 year")
STUDENT_FACES_DIR = STUDENTS_FACE_IDS_DIR
SUBJECTS_DIR = BASE_DIR / "subjects"
SYLLABUS_DIR = SUBJECTS_DIR
MODELS_DIR = DATA_DIR / "models"
LOGS_DIR = DATA_DIR / "logs"

# Ensure Raspberry Pi 5 internal storage directories exist at import time
for _d in (
    STUDENTS_FACE_IDS_DIR,
    *(STUDENTS_FACE_IDS_DIR / _yr for _yr in STUDENT_YEAR_FOLDERS),
    SUBJECTS_DIR,
    MODELS_DIR,
    LOGS_DIR,
):
    _d.mkdir(parents=True, exist_ok=True)


def get_student_year_subdir(class_year: str) -> str:
    """Map class labels ('1st Year', '2nd Year', '3rd Year', etc.) to Pi 5 folder names."""
    raw = (class_year or "").strip().lower()
    if any(tok in raw for tok in ("1st", "first", "1 year", "year 1")) or raw == "1":
        return "1 year"
    if any(tok in raw for tok in ("2nd", "second", "2 year", "year 2")) or raw == "2":
        return "2 year"
    if any(tok in raw for tok in ("3rd", "third", "3 year", "year 3")) or raw == "3":
        return "3 year"
    cleaned = "".join(c if c.isalnum() or c in " -_" else "_" for c in (class_year or "")).strip()
    return cleaned or "1 year"


def get_student_year_dir(class_year: str, base_dir: Optional[Path] = None) -> Path:
    """Return (and create) the per-year folder inside `students face ids/`."""
    root = base_dir if base_dir is not None else STUDENT_FACES_DIR
    year_dir = root / get_student_year_subdir(class_year)
    year_dir.mkdir(parents=True, exist_ok=True)
    return year_dir

# Load .env from project root if python-dotenv is installed
try:
    from dotenv import load_dotenv

    load_dotenv(BASE_DIR / ".env")
except ImportError:
    pass


def _env_bool(key: str, default: bool) -> bool:
    val = os.getenv(key)
    if val is None:
        return default
    return val.strip().lower() in {"1", "true", "yes", "on"}


# =============================================================================
# MASTER HARDWARE / SIMULATION SWITCH
# =============================================================================
SIMULATION_MODE: bool = _env_bool("SIMULATION_MODE", True)

# In simulation mode, allow typing voice commands when no mic is available
SIM_TEXT_INPUT_FALLBACK: bool = _env_bool("SIM_TEXT_INPUT_FALLBACK", True)

# =============================================================================
# API KEYS & CLOUD CONFIGURATION
# =============================================================================
GEMINI_API_KEY: str = os.getenv("GEMINI_API_KEY", "")
GEMINI_MODEL: str = os.getenv("GEMINI_MODEL", "gemini-3.5-flash-lite")
GEMINI_MAX_RETRIES: int = int(os.getenv("GEMINI_MAX_RETRIES", "4"))
GEMINI_BASE_BACKOFF_SEC: float = float(os.getenv("GEMINI_BASE_BACKOFF_SEC", "2.0"))
GEMINI_MIN_REQUEST_INTERVAL_SEC: float = float(os.getenv("GEMINI_MIN_REQUEST_INTERVAL_SEC", "1.0"))
GEMINI_MAX_IMAGE_DIM: int = int(os.getenv("GEMINI_MAX_IMAGE_DIM", "1024"))

# Firebase Realtime Database (REST or firebase-admin)
DEFAULT_FIREBASE_URL: str = "https://classroom-ai-robot-saj01-default-rtdb.firebaseio.com"
FIREBASE_URL: str = os.getenv("FIREBASE_URL", DEFAULT_FIREBASE_URL).strip().rstrip("/")
FIREBASE_AUTH_TOKEN: str = os.getenv("FIREBASE_AUTH_TOKEN", "")
# Robot's own Firebase Auth account (role=robot). Public Web API key is not a secret.
DEFAULT_FIREBASE_API_KEY: str = "AIzaSyA5HHMcbXe4_bi7sF6K8geY3SnQMo_sHqw"
FIREBASE_API_KEY: str = os.getenv("FIREBASE_API_KEY", DEFAULT_FIREBASE_API_KEY).strip()
ROBOT_AUTH_EMAIL: str = os.getenv("ROBOT_AUTH_EMAIL", "").strip()
ROBOT_AUTH_PASSWORD: str = os.getenv("ROBOT_AUTH_PASSWORD", "")
FIREBASE_CREDENTIALS_PATH: str = os.getenv("FIREBASE_CREDENTIALS_PATH", "")
CLOUD_POLL_INTERVAL_SEC: float = float(os.getenv("CLOUD_POLL_INTERVAL_SEC", "1.0"))
TELEMETRY_INTERVAL_SEC: float = float(os.getenv("TELEMETRY_INTERVAL_SEC", "2.0"))

# Classroom Location & Rolling 1-Month Attendance Retention
ROBOT_DEFAULT_LOCATION: str = os.getenv("ROBOT_LOCATION", "1st Year").strip() or "1st Year"
CLASSROOM_LOCATIONS: tuple[str, ...] = (
    "1st Year",
    "2nd Year",
    "3rd Year",
    "Robotics Lab",
    "Exam Hall",
    "Staff Room",
)
ATTENDANCE_RETENTION_MONTHS: int = int(os.getenv("ATTENDANCE_RETENTION_MONTHS", "1"))
ATTENDANCE_CLEANUP_CHECK_SEC: float = float(os.getenv("ATTENDANCE_CLEANUP_CHECK_SEC", "60.0"))
LOW_ATTENDANCE_THRESHOLD_PCT: float = float(os.getenv("LOW_ATTENDANCE_THRESHOLD_PCT", "75.0"))

# System Health, Battery Monitor (INA219) & Ultrasonic Sensor (HC-SR04)
CPU_OVERHEAT_TEMP_C: float = float(os.getenv("CPU_OVERHEAT_TEMP_C", "75.0"))
BATTERY_MONITOR_ENABLED: bool = _env_bool("BATTERY_MONITOR_ENABLED", True)
BATTERY_LOW_PCT: float = float(os.getenv("BATTERY_LOW_PCT", "20.0"))
BATTERY_MIN_VOLTAGE: float = float(os.getenv("BATTERY_MIN_VOLTAGE", "10.8"))
BATTERY_MAX_VOLTAGE: float = float(os.getenv("BATTERY_MAX_VOLTAGE", "12.8"))
ULTRASONIC_ENABLED: bool = _env_bool("ULTRASONIC_ENABLED", False)
ULTRASONIC_STOP_CM: float = float(os.getenv("ULTRASONIC_STOP_CM", "35.0"))

# =============================================================================
# RASPBERRY PI 5 GPIO PIN MAPPINGS (BCM NUMBERING)
# Compatible with gpiozero + lgpio pin factory (RP1 chip on Pi 5)
# =============================================================================
@dataclass(frozen=True)
class PinConfig:
    # Left DC Drive Motor (L298N / TB6612FNG / BTS7960 H-bridge)
    LEFT_MOTOR_FORWARD: int = 17
    LEFT_MOTOR_BACKWARD: int = 27
    LEFT_MOTOR_ENABLE: Optional[int] = 22  # Optional enable pin; None if tied HIGH

    # Right DC Drive Motor
    RIGHT_MOTOR_FORWARD: int = 23
    RIGHT_MOTOR_BACKWARD: int = 24
    RIGHT_MOTOR_ENABLE: Optional[int] = 25

    # Timed DC Head-Lift Motor (scissor lift / linear actuator via H-bridge)
    HEAD_LIFT_UP: int = 5
    HEAD_LIFT_DOWN: int = 6
    HEAD_LIFT_ENABLE: Optional[int] = 13

    # 180-degree Pan Servo Motor (SG90 / MG996R signal pin)
    PAN_SERVO_PIN: int = 18

    # Chin / Tilt Servo Motor (SG90 / MG996R signal pin — Chin Up / Chin Down)
    CHIN_SERVO_PIN: int = 12

    # Optional Front Ultrasonic Sensor (HC-SR04) for dark/blank-wall obstacle backup
    ULTRASONIC_TRIG: int = 16
    ULTRASONIC_ECHO: int = 20


PINS = PinConfig()

# =============================================================================
# MOTOR, HEAD-LIFT & SERVO TIMING DEFAULTS (Dynamically updatable via Cloud)
# =============================================================================
@dataclass
class MotionConfig:
    # Software PWM duty cycle (0.0 to 1.0)
    default_drive_speed: float = 0.65
    turn_speed: float = 0.55
    patrol_speed: float = 0.45

    # Motor polarity inversion (flip in software if a wheel spins backward)
    invert_left_motor: bool = _env_bool("INVERT_LEFT_MOTOR", False)
    invert_right_motor: bool = _env_bool("INVERT_RIGHT_MOTOR", False)
    invert_head_lift: bool = _env_bool("INVERT_HEAD_LIFT", False)

    # Soft-start PWM acceleration ramp (prevents Pi 5 brownout on sudden motor startup)
    ramp_steps: int = 4
    ramp_duration_sec: float = 0.20

    # Dead-man's watchdog for remote manual drive (auto-stops if mobile app disconnects)
    manual_drive_timeout_sec: float = 3.0

    # Timed DC head-lift durations (seconds)
    head_lift_speed: float = 0.75
    head_lift_up_sec: float = 2.5
    head_lift_down_sec: float = 2.3

    # 180-degree pan servo settings (-90 deg = full left, 0 = center, +90 = full right)
    servo_min_angle: float = -90.0
    servo_max_angle: float = 90.0
    servo_min_pulse_width: float = 0.0005  # 0.5 ms
    servo_max_pulse_width: float = 0.0025  # 2.5 ms
    servo_step_deg: int = 30
    servo_smooth_step_deg: float = 6.0     # Micro-step for jerk-free camera panning
    servo_smooth_delay_sec: float = 0.02   # Delay per micro-step
    servo_settle_sec: float = 0.5

    # Chin / Tilt servo settings (-45 deg = chin down, 0 = level, +45 = chin up)
    chin_servo_min_angle: float = -45.0
    chin_servo_max_angle: float = 45.0
    chin_up_angle: float = 30.0
    chin_down_angle: float = -30.0
    chin_center_angle: float = 0.0
    chin_servo_min_pulse_width: float = 0.0005
    chin_servo_max_pulse_width: float = 0.0025

    # Lab navigation timed segments (seconds) - calibrate to your room layout
    lab_bench_drive_sec: float = 3.0
    lab_turn_90_sec: float = 0.85
    patrol_segment_sec: float = 2.0


MOTION = MotionConfig()

# =============================================================================
# CAMERA CONFIGURATION
# =============================================================================
@dataclass(frozen=True)
class CameraConfig:
    width: int = 1280
    height: int = 720
    fps: int = 15
    camera_index: int = int(os.getenv("CAMERA_INDEX", "0"))  # Used in SIMULATION_MODE
    rotation_deg: int = int(os.getenv("CAMERA_ROTATION_DEG", "0"))  # 0, 90, 180, 270
    enable_autofocus: bool = True  # Pi Camera Module 3 continuous/triggered AF
    jpeg_quality: int = 85
    use_background_grabber: bool = True  # Keeps latest frame hot with zero buffer lag


CAMERA = CameraConfig()

# =============================================================================
# AUDIO (STT & TTS) CONFIGURATION
# =============================================================================
@dataclass
class AudioConfig:
    tts_engine: str = os.getenv("TTS_ENGINE", "edge-tts")  # "edge-tts" | "pyttsx3" | "espeak" | "console"
    tts_rate: int = 165
    tts_volume: float = 0.95
    language_mode: str = os.getenv("LANGUAGE_MODE", "auto")  # "auto" | "tamil" | "english"
    tamil_voice: str = os.getenv("TAMIL_VOICE", "ta-IN-PallaviNeural")
    english_voice: str = os.getenv("ENGLISH_VOICE", "en-IN-NeerjaNeural")
    edge_tts_voice: str = os.getenv("EDGE_TTS_VOICE", "en-IN-NeerjaNeural")
    enable_research: bool = _env_bool("ENABLE_RESEARCH", True)
    stt_engine: str = os.getenv("STT_ENGINE", "google")  # "google" | "gemini" | "sphinx" | "console"
    stt_language: str = os.getenv("STT_LANGUAGE", "en-IN")
    stt_timeout_sec: float = 6.0
    stt_phrase_limit_sec: float = 12.0


AUDIO = AudioConfig()

# =============================================================================
# CAMERA-BASED OBSTACLE AVOIDANCE & DETOUR NAVIGATION
# =============================================================================
@dataclass
class ObstacleConfig:
    enabled: bool = _env_bool("OBSTACLE_AVOIDANCE_ENABLED", True)
    check_interval_sec: float = 0.15
    roi_top_frac: float = 0.45
    roi_bottom_frac: float = 0.95
    edge_density_threshold: float = 0.085
    large_contour_area_frac: float = 0.14
    person_face_width_frac: float = 0.16
    clear_score_threshold: float = 0.55
    backup_sec: float = 0.8
    backup_speed: float = 0.45
    scan_pan_angle_deg: float = 50.0
    detour_turn_sec: float = 0.65
    detour_sidestep_sec: float = 1.2
    recenter_after_pass: bool = True
    max_detour_attempts: int = 3


OBSTACLE = ObstacleConfig()

# =============================================================================
# MODE-SPECIFIC SETTINGS
# =============================================================================
# Mode 2: Attendance
FACE_RECOGNITION_BACKEND: str = os.getenv("FACE_RECOGNITION_BACKEND", "auto")  # auto | sface | dlib | opencv
ATTENDANCE_MATCH_THRESHOLD: float = 0.52       # dlib max distance (lower = stricter)
ATTENDANCE_SFACE_COSINE_THRESHOLD: float = 0.363  # OpenCV SFace cosine similarity (higher = stricter)
ATTENDANCE_SWEEP_FRAMES_PER_ANGLE: int = 3
ATTENDANCE_MIN_HITS: int = 1
YUNET_MODEL_PATH: Path = MODELS_DIR / "face_detection_yunet_2023mar.onnx"
SFACE_MODEL_PATH: Path = MODELS_DIR / "face_recognition_sface_2021dec.onnx"

# Mode 5: Exam Proctor (Head Pose & Malpractice Detection)
PROCTOR_YAW_THRESHOLD_DEG: float = 32.0           # Looking left/right at neighbor
PROCTOR_PITCH_DOWN_THRESHOLD_DEG: float = -28.0   # Looking down under desk
PROCTOR_RAPID_TURN_DEG_PER_SEC: float = 85.0      # Sudden darting glance velocity
PROCTOR_SUSPICIOUS_DURATION_SEC: float = 2.5      # Must persist to avoid false alerts
PROCTOR_ALERT_COOLDOWN_SEC: float = 15.0          # Prevent duplicate alerts per sector
PROCTOR_USE_GEMINI_VERIFICATION: bool = True
PROCTOR_VERBAL_WARNING: bool = False              # Silent alert by default during exams

# Mode 3: Default Lab Component Inventory (maps component -> storage shelf & route)
DEFAULT_LAB_INVENTORY: Dict[str, Dict[str, str | int | float]] = {
    "220 ohm resistor": {"shelf": "Shelf A1", "qty": 50, "drive_sec": 2.5},
    "1k ohm resistor": {"shelf": "Shelf A1", "qty": 50, "drive_sec": 2.5},
    "10k ohm resistor": {"shelf": "Shelf A1", "qty": 40, "drive_sec": 2.5},
    "red led": {"shelf": "Shelf A2", "qty": 30, "drive_sec": 2.8},
    "green led": {"shelf": "Shelf A2", "qty": 30, "drive_sec": 2.8},
    "breadboard": {"shelf": "Shelf B1", "qty": 15, "drive_sec": 3.2},
    "jumper wires": {"shelf": "Shelf B2", "qty": 100, "drive_sec": 3.2},
    "arduino uno": {"shelf": "Shelf C1", "qty": 10, "drive_sec": 3.6},
    "esp32": {"shelf": "Shelf C1", "qty": 10, "drive_sec": 3.6},
    "ultrasonic sensor": {"shelf": "Shelf C2", "qty": 12, "drive_sec": 3.8},
    "multimeter": {"shelf": "Shelf D1", "qty": 6, "drive_sec": 4.0},
    "servo motor": {"shelf": "Shelf C3", "qty": 15, "drive_sec": 3.8},
}

# Logging
LOG_LEVEL: str = os.getenv("LOG_LEVEL", "INFO").upper()
LOG_FILE: Path = LOGS_DIR / "robot_system.log"
HEAD_STATE_FILE: Path = LOGS_DIR / "head_state.json"
