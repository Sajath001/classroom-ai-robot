"""
Mode 5: Exam Hall Patrol, Face/Head-Pose/Reaction Malpractice Detection.

Upgrades:
  - 3D Head Pose Estimation (Yaw/Pitch/Roll) via MediaPipe Face Mesh + `cv2.solvePnP`
  - Rapid Head-Turn Velocity / Reaction Detection (sudden darting glances)
  - Per-sector Alert Cooldown to prevent duplicate alert spam
  - Attaches compact Base64 JPEG thumbnail directly to Firebase `/robot/alerts`
  - Automatic patrol return-to-start after completing the aisle
"""

from __future__ import annotations

import time
from datetime import datetime
from typing import Any, Dict, List, Optional

import cv2
import numpy as np

import config
from modes import BaseMode, RobotContext

_MODEL_POINTS_3D = np.array(
    [
        (0.0, 0.0, 0.0),           # Nose tip (landmark 1)
        (0.0, -330.0, -65.0),      # Chin (landmark 152)
        (-225.0, 170.0, -135.0),   # Left eye left corner (landmark 33)
        (225.0, 170.0, -135.0),    # Right eye right corner (landmark 263)
        (-150.0, -150.0, -125.0),  # Left mouth corner (landmark 61)
        (150.0, -150.0, -125.0),   # Right mouth corner (landmark 291)
    ],
    dtype=np.float64,
)
_LANDMARK_INDICES = (1, 152, 33, 263, 61, 291)


class HeadPoseAnalyzer:
    """MediaPipe Face Mesh + OpenCV solvePnP head pose analyzer with Haar fallback."""

    def __init__(self) -> None:
        self._face_mesh: Any = None
        self._cascade = cv2.CascadeClassifier(
            cv2.data.haarcascades + "haarcascade_frontalface_default.xml"
        )
        try:
            import mediapipe as mp

            if hasattr(mp, "solutions") and hasattr(mp.solutions, "face_mesh"):
                self._face_mesh = mp.solutions.face_mesh.FaceMesh(
                    static_image_mode=False,
                    max_num_faces=4,
                    refine_landmarks=False,
                    min_detection_confidence=0.5,
                    min_tracking_confidence=0.5,
                )
        except Exception:
            self._face_mesh = None

    @property
    def backend_name(self) -> str:
        return "mediapipe-facemesh-pnp" if self._face_mesh is not None else "opencv-haar-fallback"

    def analyze(self, frame_bgr: np.ndarray) -> List[Dict[str, Any]]:
        """Return list of per-face dicts: {'yaw', 'pitch', 'roll', 'bbox', 'suspicious_reason'}."""
        h, w = frame_bgr.shape[:2]
        detections: List[Dict[str, Any]] = []

        if self._face_mesh is not None:
            rgb = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2RGB)
            res = self._face_mesh.process(rgb)
            if not res.multi_face_landmarks:
                return detections

            focal_length = float(w)
            cam_matrix = np.array(
                [[focal_length, 0, w / 2.0], [0, focal_length, h / 2.0], [0, 0, 1]],
                dtype=np.float64,
            )
            dist_coeffs = np.zeros((4, 1), dtype=np.float64)

            for face_lm in res.multi_face_landmarks:
                pts_2d = np.array(
                    [
                        (face_lm.landmark[i].x * w, face_lm.landmark[i].y * h)
                        for i in _LANDMARK_INDICES
                    ],
                    dtype=np.float64,
                )
                ok, rot_vec, _ = cv2.solvePnP(
                    _MODEL_POINTS_3D,
                    pts_2d,
                    cam_matrix,
                    dist_coeffs,
                    flags=cv2.SOLVEPNP_ITERATIVE,
                )
                if not ok:
                    continue

                rmat, _ = cv2.Rodrigues(rot_vec)
                angles, _, _, _, _, _ = cv2.RQDecomp3x3(rmat)
                pitch = float(angles[0])
                yaw = float(angles[1])
                roll = float(angles[2])

                xs = [int(lm.x * w) for lm in face_lm.landmark]
                ys = [int(lm.y * h) for lm in face_lm.landmark]
                bbox = (max(0, min(xs)), max(0, min(ys)), min(w, max(xs)), min(h, max(ys)))

                reason = self._classify_pose(yaw, pitch)
                detections.append(
                    {
                        "yaw": round(yaw, 1),
                        "pitch": round(pitch, 1),
                        "roll": round(roll, 1),
                        "bbox": bbox,
                        "suspicious_reason": reason,
                    }
                )
            return detections

        # Fallback: OpenCV Haar Cascade
        gray = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2GRAY)
        faces = self._cascade.detectMultiScale(gray, 1.15, 5, minSize=(60, 60))
        for (x, y, fw, fh) in faces:
            detections.append(
                {
                    "yaw": 0.0,
                    "pitch": 0.0,
                    "roll": 0.0,
                    "bbox": (int(x), int(y), int(x + fw), int(y + fh)),
                    "suspicious_reason": None,
                }
            )
        return detections

    @staticmethod
    def _classify_pose(yaw: float, pitch: float) -> Optional[str]:
        if abs(yaw) >= config.PROCTOR_YAW_THRESHOLD_DEG:
            direction = "right" if yaw > 0 else "left"
            return f"Excessive head turn {direction} (yaw={yaw:+.1f}°)"
        if pitch <= config.PROCTOR_PITCH_DOWN_THRESHOLD_DEG:
            return f"Sustained downward glance under desk (pitch={pitch:+.1f}°)"
        return None

    def close(self) -> None:
        if self._face_mesh is not None:
            try:
                self._face_mesh.close()
            except Exception:
                pass


class ExamProctorMode(BaseMode):
    NAME = "EXAM_PROCTOR"

    def __init__(self, ctx: RobotContext) -> None:
        super().__init__(ctx)
        self.analyzer = HeadPoseAnalyzer()
        self._sector_last_alert: Dict[int, float] = {}

    def run(self, max_patrol_cycles: int = 3) -> None:
        self.reset()
        self._sector_last_alert.clear()
        self.logger.info(
            "Starting Mode 5: Exam Proctor (CV backend=%s).", self.analyzer.backend_name
        )
        self.ctx.cloud.upload_log("INFO", self.NAME, "Exam proctoring patrol started.")
        self.ctx.audio.speak("Exam proctoring mode active. Beginning hall patrol.")

        completed_segments = 0
        try:
            for cycle in range(1, max_patrol_cycles + 1):
                if self.stop_event.is_set():
                    break

                self.logger.info(
                    "Patrol cycle %d/%d: advancing along aisle...", cycle, max_patrol_cycles
                )
                if not self.ctx.motors.drive_for_duration(
                    "forward",
                    config.MOTION.patrol_segment_sec,
                    speed=config.MOTION.patrol_speed,
                    stop_event=self.stop_event,
                ):
                    break
                completed_segments += 1

                for angle in self.ctx.motors.sweep_180(
                    step_deg=45,
                    settle_sec=0.45,
                    return_to_center=True,
                    stop_event=self.stop_event,
                ):
                    if self.stop_event.is_set():
                        break
                    self._monitor_sector(
                        angle, observe_sec=config.PROCTOR_SUSPICIOUS_DURATION_SEC + 0.5
                    )

            # Return smoothly to starting end of aisle
            if completed_segments > 0 and not self.stop_event.is_set():
                self.logger.info("Returning to patrol start (%d segments)...", completed_segments)
                self.ctx.motors.drive_for_duration(
                    "backward",
                    config.MOTION.patrol_segment_sec * completed_segments,
                    speed=config.MOTION.patrol_speed,
                    stop_event=self.stop_event,
                )

        finally:
            self.ctx.motors.stop_drive()
            self.ctx.motors.center_head()
            self.ctx.cloud.upload_log("INFO", self.NAME, "Exam proctoring patrol ended.")

    def _monitor_sector(self, pan_angle: float, observe_sec: float) -> None:
        """Observe a single pan angle for sustained pose anomalies or sudden darting glances."""
        sector_key = int(round(pan_angle / 15.0))
        last_alert = self._sector_last_alert.get(sector_key, 0.0)
        if time.monotonic() - last_alert < config.PROCTOR_ALERT_COOLDOWN_SEC:
            return

        start_t = time.monotonic()
        suspicious_since: Optional[float] = None
        last_reason: Optional[str] = None
        last_frame: Optional[np.ndarray] = None
        last_detections: List[Dict[str, Any]] = []
        prev_yaw: Optional[float] = None
        prev_ts: Optional[float] = None

        while time.monotonic() - start_t < observe_sec:
            if self.stop_event.is_set():
                return
            now = time.monotonic()
            frame = self.ctx.camera.capture_frame()
            detections = self.analyzer.analyze(frame)
            last_frame = frame
            last_detections = detections

            reasons = [d["suspicious_reason"] for d in detections if d.get("suspicious_reason")]

            # Rapid head-turn reaction check (sudden darting glance)
            if detections and prev_yaw is not None and prev_ts is not None:
                dt = max(0.05, now - prev_ts)
                yaw_vel = abs(detections[0]["yaw"] - prev_yaw) / dt
                if yaw_vel >= config.PROCTOR_RAPID_TURN_DEG_PER_SEC:
                    reasons.append(f"Sudden rapid head turn ({yaw_vel:.0f}°/s)")

            if detections:
                prev_yaw = detections[0]["yaw"]
                prev_ts = now

            if reasons:
                if suspicious_since is None:
                    suspicious_since = now
                last_reason = reasons[0]
                if now - suspicious_since >= config.PROCTOR_SUSPICIOUS_DURATION_SEC:
                    self._sector_last_alert[sector_key] = now
                    self._handle_alert(pan_angle, last_reason, last_frame, last_detections)
                    return
            else:
                suspicious_since = None

            time.sleep(0.15)

    def _handle_alert(
        self,
        pan_angle: float,
        cv_reason: str,
        frame: np.ndarray,
        detections: List[Dict[str, Any]],
    ) -> None:
        """Verify alert (optionally with Gemini Vision), save annotated snapshot, and notify cloud."""
        verified = True
        ai_note = "Local CV trigger"

        if config.PROCTOR_USE_GEMINI_VERIFICATION:
            try:
                ai_res = self.ctx.gemini.generate_json(
                    prompt=(
                        f"Local head-pose detector flagged: '{cv_reason}'. "
                        "Inspect this exam hall frame for potential academic malpractice "
                        "(peeking at neighbor's paper, using a hidden phone, whispering). "
                        'Return JSON: {"suspicious": bool, "confidence": float, "reason": str}'
                    ),
                    system_instruction="You are an objective, fair exam proctoring vision assistant.",
                    image=frame,
                )
                verified = bool(ai_res.get("suspicious", True))
                ai_note = str(ai_res.get("reason", ai_note))
            except Exception as exc:
                self.logger.warning("Gemini verification skipped: %s", exc)

        if not verified:
            self.logger.info("Alert dismissed by Gemini Vision verification.")
            return

        annotated = frame.copy()
        for det in detections:
            x1, y1, x2, y2 = det["bbox"]
            color = (0, 0, 255) if det.get("suspicious_reason") else (0, 200, 0)
            cv2.rectangle(annotated, (x1, y1), (x2, y2), color, 2)
            label = f"Y:{det['yaw']} P:{det['pitch']}"
            cv2.putText(
                annotated,
                label,
                (x1, max(20, y1 - 8)),
                cv2.FONT_HERSHEY_SIMPLEX,
                0.55,
                color,
                2,
            )

        ts = datetime.now().strftime("%Y%m%d_%H%M%S")
        snap_path = self.ctx.camera.save_snapshot(
            config.LOGS_DIR / f"malpractice_{ts}.jpg", annotated
        )
        thumb_b64 = self.ctx.camera.encode_base64_thumbnail(annotated)

        alert_payload = {
            "type": "EXAM_MALPRACTICE_SUSPECTED",
            "pan_angle_deg": pan_angle,
            "cv_reason": cv_reason,
            "ai_verification": ai_note,
            "snapshot_file": snap_path.name,
            "thumbnail_b64": thumb_b64,
        }
        self.ctx.cloud.upload_alert(alert_payload)
        self.logger.warning("MALPRACTICE ALERT: %s | %s", cv_reason, ai_note)

        if config.PROCTOR_VERBAL_WARNING:
            self.ctx.audio.speak(
                "Please keep your eyes on your own exam paper.", priority=True
            )
