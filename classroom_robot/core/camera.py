"""
Unified Camera Wrapper for Raspberry Pi 5 (Camera Module 3 via picamera2)
and PC Simulation Mode (OpenCV webcam with automatic synthetic frame fallback).

Upgrades:
  - Background frame-grabber thread for zero-lag latest frame access
  - Configurable 0/90/180/270° frame rotation (for inverted pan-servo mounts)
  - Laplacian sharpness scoring (`capture_sharpest_frame`) for crisp circuit/face captures
  - Lightweight Base64 JPEG thumbnail generator for Firebase mobile app alerts
"""

from __future__ import annotations

import base64
import logging
import threading
import time
from datetime import datetime
from pathlib import Path
from typing import Any, Optional

import cv2
import numpy as np
from PIL import Image

import config

logger = logging.getLogger("robot.camera")


class CameraManager:
    """Thread-safe camera interface returning OpenCV BGR frames on both Pi 5 and PC."""

    def __init__(self, simulation_mode: Optional[bool] = None) -> None:
        self.simulation_mode = (
            config.SIMULATION_MODE if simulation_mode is None else simulation_mode
        )
        self._lock = threading.RLock()
        self._picam: Any = None
        self._cap: Optional[cv2.VideoCapture] = None
        self._using_synthetic = False
        self._is_open = False

        # Background grabber state
        self._latest_frame: Optional[np.ndarray] = None
        self._consecutive_failures: int = 0
        self._grab_stop = threading.Event()
        self._grab_thread: Optional[threading.Thread] = None

    @property
    def is_running(self) -> bool:
        return self._is_open

    @property
    def backend_name(self) -> str:
        if not self._is_open:
            return "closed"
        if not self.simulation_mode and self._picam is not None:
            return "picamera2"
        if self._cap is not None and not self._using_synthetic:
            return "opencv-webcam"
        return "synthetic"

    def start(self) -> None:
        with self._lock:
            if self._is_open:
                return
            if self.simulation_mode:
                self._start_opencv_webcam()
            else:
                self._start_picamera2()
            self._is_open = True

            if config.CAMERA.use_background_grabber and not self._using_synthetic:
                self._grab_stop.clear()
                self._grab_thread = threading.Thread(
                    target=self._grab_loop, name="CameraGrabber", daemon=True
                )
                self._grab_thread.start()

    def _start_picamera2(self) -> None:
        """Initialize Raspberry Pi Camera Module 3 with continuous autofocus."""
        try:
            from libcamera import controls
            from picamera2 import Picamera2

            self._picam = Picamera2()
            cam_config = self._picam.create_preview_configuration(
                main={
                    "size": (config.CAMERA.width, config.CAMERA.height),
                    "format": "RGB888",
                }
            )
            self._picam.configure(cam_config)
            self._picam.start()

            if config.CAMERA.enable_autofocus:
                try:
                    self._picam.set_controls(
                        {"AfMode": controls.AfModeEnum.Continuous}
                    )
                    logger.info("Pi Camera Module 3 continuous autofocus enabled.")
                except Exception as af_exc:
                    logger.warning("Autofocus control not supported: %s", af_exc)

            time.sleep(0.5)
            logger.info(
                "PiCamera2 started (%dx%d).", config.CAMERA.width, config.CAMERA.height
            )
        except Exception as exc:
            raise RuntimeError(
                "Failed to initialize picamera2 on Raspberry Pi 5. "
                "Verify ribbon cable, enable camera, and run setup_pi5.sh."
            ) from exc

    def _start_opencv_webcam(self) -> None:
        """Open PC webcam via OpenCV; fall back to synthetic frames if headless."""
        cap = cv2.VideoCapture(config.CAMERA.camera_index)
        if cap is not None and cap.isOpened():
            cap.set(cv2.CAP_PROP_FRAME_WIDTH, config.CAMERA.width)
            cap.set(cv2.CAP_PROP_FRAME_HEIGHT, config.CAMERA.height)
            cap.set(cv2.CAP_PROP_BUFFERSIZE, 1)
            ret, frame = cap.read()
            if ret and frame is not None:
                self._cap = cap
                self._latest_frame = self._apply_rotation(frame)
                self._using_synthetic = False
                logger.info(
                    "SIMULATION_MODE: Opened PC webcam (index=%d).",
                    config.CAMERA.camera_index,
                )
                return
            cap.release()

        self._cap = None
        self._using_synthetic = True
        logger.warning(
            "SIMULATION_MODE: No physical webcam found at index %d. "
            "Using synthetic test frames.",
            config.CAMERA.camera_index,
        )

    def _grab_loop(self) -> None:
        """Continuously drains camera buffer so capture_frame() always returns the newest image."""
        interval = 1.0 / max(1, config.CAMERA.fps)
        while not self._grab_stop.is_set():
            frame = self._read_raw_frame()
            if frame is not None:
                with self._lock:
                    self._latest_frame = frame
                    self._consecutive_failures = 0
            else:
                with self._lock:
                    self._consecutive_failures += 1
                    if self._consecutive_failures >= 25:
                        logger.warning(
                            "Camera grabber lost stream (%d failed reads); switching to synthetic fallback.",
                            self._consecutive_failures,
                        )
                        self._latest_frame = None
                        self._using_synthetic = True
                        if self._cap is not None:
                            try:
                                self._cap.release()
                            except Exception:
                                pass
                            self._cap = None
                        return
            self._grab_stop.wait(interval)

    def _read_raw_frame(self) -> Optional[np.ndarray]:
        if not self.simulation_mode and self._picam is not None:
            try:
                rgb = self._picam.capture_array("main")
                return self._apply_rotation(cv2.cvtColor(rgb, cv2.COLOR_RGB2BGR))
            except Exception as exc:
                logger.debug("PiCamera2 grab failed: %s", exc)
                return None

        if self._cap is not None and self._cap.isOpened():
            ret, frame = self._cap.read()
            if ret and frame is not None:
                return self._apply_rotation(frame)
        return None

    @staticmethod
    def _apply_rotation(frame: np.ndarray) -> np.ndarray:
        rot = config.CAMERA.rotation_deg % 360
        if rot == 90:
            return cv2.rotate(frame, cv2.ROTATE_90_CLOCKWISE)
        if rot == 180:
            return cv2.rotate(frame, cv2.ROTATE_180)
        if rot == 270:
            return cv2.rotate(frame, cv2.ROTATE_90_COUNTERCLOCKWISE)
        return frame

    def trigger_autofocus(self) -> None:
        """Trigger a focus cycle on Pi Camera Module 3 (useful for close-up circuit debugging)."""
        if self.simulation_mode or self._picam is None:
            return
        with self._lock:
            try:
                self._picam.autofocus_cycle()
            except Exception as exc:
                logger.debug("Autofocus cycle skipped: %s", exc)

    def _generate_synthetic_frame(self) -> np.ndarray:
        """Create an informative placeholder BGR frame when no webcam is attached."""
        frame = np.zeros((config.CAMERA.height, config.CAMERA.width, 3), dtype=np.uint8)
        frame[:] = (35, 38, 46)
        ts = datetime.now().strftime("%Y-%m-%d %H:%M:%S.%f")[:-3]
        cv2.putText(
            frame,
            "CLASSROOM ROBOT - SIMULATION CAMERA",
            (60, 120),
            cv2.FONT_HERSHEY_SIMPLEX,
            1.2,
            (100, 220, 255),
            2,
            cv2.LINE_AA,
        )
        cv2.putText(
            frame,
            f"Timestamp: {ts} | No Webcam Detected",
            (60, 180),
            cv2.FONT_HERSHEY_SIMPLEX,
            0.8,
            (200, 200, 200),
            1,
            cv2.LINE_AA,
        )
        for x in range(0, config.CAMERA.width, 160):
            cv2.line(frame, (x, 0), (x, config.CAMERA.height), (55, 60, 70), 1)
        for y in range(0, config.CAMERA.height, 120):
            cv2.line(frame, (0, y), (config.CAMERA.width, y), (55, 60, 70), 1)
        return self._apply_rotation(frame)

    def capture_frame(self) -> np.ndarray:
        """Capture the latest BGR frame (NumPy uint8 array)."""
        with self._lock:
            if not self._is_open:
                self.start()

            if self._grab_thread is not None and self._latest_frame is not None:
                return self._latest_frame.copy()

            raw = self._read_raw_frame()
            if raw is not None:
                return raw

            return self._generate_synthetic_frame()

    @staticmethod
    def sharpness_score(frame: np.ndarray) -> float:
        """Estimate image sharpness via variance of Laplacian (higher = sharper)."""
        gray = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
        return float(cv2.Laplacian(gray, cv2.CV_64F).var())

    def capture_sharpest_frame(self, samples: int = 3, delay_sec: float = 0.08) -> np.ndarray:
        """Capture multiple frames and return the sharpest one (reduces motion/AF blur)."""
        best_frame = self.capture_frame()
        best_score = self.sharpness_score(best_frame)
        for _ in range(max(0, samples - 1)):
            time.sleep(delay_sec)
            cand = self.capture_frame()
            score = self.sharpness_score(cand)
            if score > best_score:
                best_frame = cand
                best_score = score
        return best_frame

    def capture_pil_image(self) -> Image.Image:
        """Capture a frame and convert it to a PIL RGB Image."""
        bgr = self.capture_frame()
        rgb = cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB)
        return Image.fromarray(rgb)

    def capture_jpeg_bytes(self, frame: Optional[np.ndarray] = None) -> bytes:
        img = self.capture_frame() if frame is None else frame
        ok, buf = cv2.imencode(
            ".jpg", img, [int(cv2.IMWRITE_JPEG_QUALITY), config.CAMERA.jpeg_quality]
        )
        if not ok:
            raise RuntimeError("Failed to encode frame to JPEG.")
        return buf.tobytes()

    def encode_base64_thumbnail(
        self, frame: np.ndarray, max_width: int = 320, quality: int = 65
    ) -> str:
        """Encode a compact Base64 JPEG thumbnail suitable for Firebase mobile alerts."""
        h, w = frame.shape[:2]
        if w > max_width:
            scale = max_width / float(w)
            resized = cv2.resize(frame, (max_width, max(1, int(h * scale))))
        else:
            resized = frame
        ok, buf = cv2.imencode(".jpg", resized, [int(cv2.IMWRITE_JPEG_QUALITY), quality])
        if not ok:
            return ""
        return base64.b64encode(buf.tobytes()).decode("ascii")

    def save_snapshot(
        self, filepath: Path | str, frame: Optional[np.ndarray] = None
    ) -> Path:
        out_path = Path(filepath)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        img = self.capture_frame() if frame is None else frame
        cv2.imwrite(str(out_path), img)
        logger.info("Saved camera snapshot -> %s", out_path)
        return out_path

    def close(self) -> None:
        self._grab_stop.set()
        if self._grab_thread is not None and self._grab_thread.is_alive():
            self._grab_thread.join(timeout=2.0)
        self._grab_thread = None

        with self._lock:
            if self._picam is not None:
                try:
                    self._picam.stop()
                    self._picam.close()
                except Exception:
                    pass
                self._picam = None
            if self._cap is not None:
                self._cap.release()
                self._cap = None
            self._is_open = False
            logger.info("CameraManager closed.")
