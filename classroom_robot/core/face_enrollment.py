"""
Guided 3-Step Multi-Angle Face ID Enrollment Engine (Blink Straight + Left + Right).

Supports:
  1. Real-time Tutor enrollment triggered from Firebase (`/robot/enroll_request`)
     or CLI (`enroll_student.py --id STU005 --name "Owshik"`):
       - Step 1: Look straight & blink eyes -> saves `<id>_straight.jpg`
       - Step 2: Turn head LEFT             -> saves `<id>_left.jpg`
       - Step 3: Turn head RIGHT            -> saves `<id>_right.jpg`
  2. Single-photo, 3-photo, Base64-upload, or bulk-folder enrollment for existing
     student image files.
  3. Persists all angle images & optional encodings in `data/student_faces/students.json`
     and syncs live progress + enrolled roster to Firebase RTDB.
"""

from __future__ import annotations

import base64
import json
import logging
import time
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple

import cv2
import numpy as np

import config

logger = logging.getLogger("robot.enroll")

STUDENTS_META_PATH = config.STUDENT_FACES_DIR / "students.json"

# MediaPipe Face Mesh landmark indices for eye blink (EAR) & head yaw
_LEFT_EYE_IDX = (33, 160, 158, 133, 153, 144)
_RIGHT_EYE_IDX = (362, 385, 387, 263, 373, 380)
_POSE_3D_MODEL = np.array(
    [
        (0.0, 0.0, 0.0),        # Nose tip (1)
        (0.0, -63.6, -12.5),    # Chin (152)
        (-43.3, 32.7, -26.0),   # Left eye outer (33)
        (43.3, 32.7, -26.0),    # Right eye outer (263)
        (-28.9, -28.9, -24.1),  # Left mouth corner (61)
        (28.9, -28.9, -24.1),   # Right mouth corner (291)
    ],
    dtype=np.float64,
)
_POSE_LM_INDICES = (1, 152, 33, 263, 61, 291)


@dataclass
class FacePoseMetrics:
    face_detected: bool
    yaw_deg: float = 0.0          # Negative = turned left, Positive = turned right
    ear: float = 0.30             # Eye Aspect Ratio (drops < ~0.21 during blink)
    eyes_detected: int = 2
    sharpness: float = 0.0


def safe_student_id(student_id: str) -> str:
    return "".join(c if c.isalnum() or c in "-_" else "_" for c in str(student_id).strip())


def compute_ear(landmarks: Any, indices: Tuple[int, ...], w: int, h: int) -> float:
    """Compute Eye Aspect Ratio (EAR) from 6 MediaPipe eye landmarks."""
    pts = [np.array([landmarks[i].x * w, landmarks[i].y * h], dtype=np.float64) for i in indices]
    v1 = np.linalg.norm(pts[1] - pts[5])
    v2 = np.linalg.norm(pts[2] - pts[4])
    horiz = np.linalg.norm(pts[0] - pts[3])
    if horiz <= 1e-6:
        return 0.30
    return float((v1 + v2) / (2.0 * horiz))


class FacePoseAnalyzer:
    """Detects face presence, eye blink (EAR), and left/right head yaw."""

    def __init__(self) -> None:
        self._face_mesh: Any = None
        try:
            import mediapipe as mp

            if hasattr(mp, "solutions") and hasattr(mp.solutions, "face_mesh"):
                self._face_mesh = mp.solutions.face_mesh.FaceMesh(
                    static_image_mode=False,
                    max_num_faces=1,
                    refine_landmarks=True,
                    min_detection_confidence=0.5,
                    min_tracking_confidence=0.5,
                )
        except Exception:
            self._face_mesh = None

        self._face_cascade = cv2.CascadeClassifier(
            cv2.data.haarcascades + "haarcascade_frontalface_default.xml"
        )
        self._profile_cascade = cv2.CascadeClassifier(
            cv2.data.haarcascades + "haarcascade_profileface.xml"
        )
        self._eye_cascade = cv2.CascadeClassifier(
            cv2.data.haarcascades + "haarcascade_eye.xml"
        )

    def analyze(self, frame_bgr: np.ndarray) -> FacePoseMetrics:
        gray = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2GRAY)
        sharpness = float(cv2.Laplacian(gray, cv2.CV_64F).var())
        h, w = frame_bgr.shape[:2]

        # 1. MediaPipe Face Mesh (accurate EAR blink + 3D yaw angle)
        if self._face_mesh is not None:
            rgb = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2RGB)
            res = self._face_mesh.process(rgb)
            if res.multi_face_landmarks:
                lms = res.multi_face_landmarks[0].landmark
                ear_l = compute_ear(lms, _LEFT_EYE_IDX, w, h)
                ear_r = compute_ear(lms, _RIGHT_EYE_IDX, w, h)
                ear = (ear_l + ear_r) / 2.0

                img_pts = np.array(
                    [(lms[idx].x * w, lms[idx].y * h) for idx in _POSE_LM_INDICES],
                    dtype=np.float64,
                )
                cam_mat = np.array(
                    [[w, 0, w / 2.0], [0, w, h / 2.0], [0, 0, 1]], dtype=np.float64
                )
                ok, rvec, _ = cv2.solvePnP(
                    _POSE_3D_MODEL, img_pts, cam_mat, np.zeros((4, 1)), flags=cv2.SOLVEPNP_ITERATIVE
                )
                yaw_deg = 0.0
                if ok:
                    rmat, _ = cv2.Rodrigues(rvec)
                    angles, _, _, _, _, _ = cv2.RQDecomp3x3(rmat)
                    yaw_deg = float(angles[1])
                return FacePoseMetrics(
                    face_detected=True,
                    yaw_deg=yaw_deg,
                    ear=ear,
                    eyes_detected=2 if ear >= 0.20 else 0,
                    sharpness=sharpness,
                )

        # 2. OpenCV Haar Cascade fallback (frontal + left/right profile + eyes)
        frontal = self._face_cascade.detectMultiScale(
            gray, scaleFactor=1.15, minNeighbors=4, minSize=(60, 60)
        )
        if len(frontal) > 0:
            x, y, fw, fh = max(frontal, key=lambda b: b[2] * b[3])
            roi_gray = gray[y : y + int(fh * 0.65), x : x + fw]
            eyes = self._eye_cascade.detectMultiScale(
                roi_gray, scaleFactor=1.1, minNeighbors=3, minSize=(16, 16)
            )
            # Estimate rough yaw from face center offset or single-eye visibility
            cx_norm = ((x + fw / 2.0) - (w / 2.0)) / max(1.0, w / 2.0)
            est_yaw = float(cx_norm * 25.0)
            eyes_cnt = len(eyes)
            est_ear = 0.30 if eyes_cnt >= 1 else 0.16
            return FacePoseMetrics(
                face_detected=True,
                yaw_deg=est_yaw,
                ear=est_ear,
                eyes_detected=eyes_cnt,
                sharpness=sharpness,
            )

        # Check left/right profile face
        prof_r = self._profile_cascade.detectMultiScale(
            gray, scaleFactor=1.15, minNeighbors=4, minSize=(60, 60)
        )
        if len(prof_r) > 0:
            return FacePoseMetrics(
                face_detected=True, yaw_deg=25.0, ear=0.25, eyes_detected=1, sharpness=sharpness
            )
        flipped = cv2.flip(gray, 1)
        prof_l = self._profile_cascade.detectMultiScale(
            flipped, scaleFactor=1.15, minNeighbors=4, minSize=(60, 60)
        )
        if len(prof_l) > 0:
            return FacePoseMetrics(
                face_detected=True, yaw_deg=-25.0, ear=0.25, eyes_detected=1, sharpness=sharpness
            )

        return FacePoseMetrics(face_detected=False, sharpness=sharpness)

    def close(self) -> None:
        if self._face_mesh is not None:
            try:
                self._face_mesh.close()
            except Exception:
                pass


class FaceEnrollmentManager:
    """Handles 3-step live camera enrollment (blink straight, left, right) & image uploads."""

    BLINK_EAR_CLOSED = 0.21
    BLINK_EAR_OPEN = 0.24
    LEFT_YAW_THRESHOLD_DEG = -14.0
    RIGHT_YAW_THRESHOLD_DEG = 14.0
    STRAIGHT_MAX_YAW_DEG = 14.0

    def __init__(
        self,
        camera: Any = None,
        audio: Any = None,
        cloud: Any = None,
    ) -> None:
        self.camera = camera
        self.audio = audio
        self.cloud = cloud
        self.analyzer = FacePoseAnalyzer()
        # Staff-review session context (echoed in every status so the app can match its own request)
        self.request_timestamp: Optional[int] = None
        self.attempt: int = 1

    def _speak(self, msg: str) -> None:
        logger.info("[ENROLL] %s", msg)
        if self.audio is not None:
            self.audio.speak(msg, blocking=False)

    def _publish_status(
        self,
        student_id: str,
        name: str,
        step: int,
        pose: str,
        status: str,
        instruction: str,
        captured_poses: Optional[List[str]] = None,
        extra: Optional[Dict[str, Any]] = None,
    ) -> None:
        payload: Dict[str, Any] = {
            "student_id": student_id,
            "name": name,
            "step": step,
            "total_steps": 3,
            "pose": pose,
            "status": status,
            "instruction": instruction,
            "captured_poses": captured_poses or [],
            "updated_at": datetime.now(timezone.utc).isoformat(),
        }
        payload["attempt"] = self.attempt
        if self.request_timestamp is not None:
            payload["request_timestamp"] = self.request_timestamp
        if extra:
            payload.update(extra)
        if self.cloud is not None and hasattr(self.cloud, "upload_enrollment_status"):
            self.cloud.upload_enrollment_status(payload)

    def _publish_live_frame(self, frame_bgr: np.ndarray) -> None:
        if self.camera is None or self.cloud is None:
            return
        try:
            b64 = self.camera.encode_base64_thumbnail(frame_bgr, max_width=320, quality=55)
            self.cloud.upload_live_camera(
                b64,
                {
                    "blocked": False,
                    "reason": "enrolling_face",
                    "left_clearance": 1.0,
                    "center_clearance": 1.0,
                    "right_clearance": 1.0,
                },
            )
        except Exception:
            pass

    def _capture_step_frame(
        self,
        pose: str,
        timeout_sec: float = 18.0,
        min_wait_sec: float = 1.2,
        on_frame: Optional[Callable[[np.ndarray], None]] = None,
    ) -> Tuple[np.ndarray, bool]:
        """
        Capture one enrollment pose:
          - `straight`: requires looking straight + eye blink (closed -> open)
          - `left`:     requires head turned left (yaw <= -14°)
          - `right`:    requires head turned right (yaw >= +14°)

        Returns `(frame_bgr, matched_pose_strictly)`. If timeout elapses before a
        strict pose trigger (e.g., synthetic simulation frame), returns the sharpest
        frame seen so enrollment completes cleanly without hanging.
        """
        start = time.monotonic()
        deadline = start + max(2.0, timeout_sec)

        blink_saw_open = False
        blink_saw_closed = False
        best_frame: Optional[np.ndarray] = None
        best_sharpness = -1.0
        last_cam_push = 0.0

        while time.monotonic() < deadline:
            frame = self.camera.capture_frame()
            if on_frame is not None:
                on_frame(frame)
            now = time.monotonic()
            if now - last_cam_push >= 0.45:
                self._publish_live_frame(frame)
                last_cam_push = now

            metrics = self.analyzer.analyze(frame)
            if metrics.sharpness > best_sharpness:
                best_sharpness = metrics.sharpness
                best_frame = frame

            elapsed = now - start
            if metrics.face_detected:
                if pose == "straight":
                    is_straight = abs(metrics.yaw_deg) <= self.STRAIGHT_MAX_YAW_DEG
                    if is_straight:
                        if metrics.ear >= self.BLINK_EAR_OPEN:
                            if blink_saw_closed:
                                logger.info("Step 1 (straight + blink) verified! (EAR=%.2f)", metrics.ear)
                                return frame, True
                            blink_saw_open = True
                        elif metrics.ear <= self.BLINK_EAR_CLOSED and blink_saw_open:
                            blink_saw_closed = True
                            logger.info("Eye blink detected (EAR=%.2f) — capturing straight pose on open...", metrics.ear)
                elif pose == "left":
                    if elapsed >= min_wait_sec and metrics.yaw_deg <= self.LEFT_YAW_THRESHOLD_DEG:
                        logger.info("Step 2 (turn left) verified! (yaw=%.1f°)", metrics.yaw_deg)
                        return frame, True
                elif pose == "right":
                    if elapsed >= min_wait_sec and metrics.yaw_deg >= self.RIGHT_YAW_THRESHOLD_DEG:
                        logger.info("Step 3 (turn right) verified! (yaw=%.1f°)", metrics.yaw_deg)
                        return frame, True

            time.sleep(0.08)

        logger.warning(
            "Pose '%s' timed out after %.1fs — using sharpest captured frame.",
            pose,
            timeout_sec,
        )
        assert best_frame is not None
        return best_frame, False

    def enroll_student_guided_3step(
        self,
        student_id: str,
        name: str,
        class_year: str = "",
        timeout_per_step_sec: float = 18.0,
        on_frame: Optional[Callable[[np.ndarray], None]] = None,
        commit: bool = True,
    ) -> Any:
        """
        Run the full 3-step live camera enrollment: Blink Straight -> Left -> Right.

        `commit=True`  -> saves the student immediately and returns the record (CLI / legacy).
        `commit=False` -> only captures and returns `(frames_by_pose, pose_verified)` so staff can review.
        """
        if self.camera is None:
            raise RuntimeError("Camera is required for guided 3-step face enrollment.")

        captured_frames: Dict[str, np.ndarray] = {}
        captured_poses: List[str] = []
        pose_verified: Dict[str, bool] = {}

        steps = [
            (
                1,
                "straight",
                f"Enrolling {name}. Step 1 of 3: Please look straight at my camera and blink your eyes.",
                "Look straight at camera and blink your eyes",
            ),
            (
                2,
                "left",
                "Step 2 of 3: Good! Now turn your face to the left.",
                "Turn your face to the left",
            ),
            (
                3,
                "right",
                "Step 3 of 3: Great! Now turn your face to the right.",
                "Turn your face to the right",
            ),
        ]

        for step_num, pose, voice_prompt, ui_instruction in steps:
            self._speak(voice_prompt)
            self._publish_status(
                student_id=student_id,
                name=name,
                step=step_num,
                pose=pose,
                status="SCANNING",
                instruction=ui_instruction,
                captured_poses=list(captured_poses),
            )
            self.camera.trigger_autofocus()
            frame, strict_ok = self._capture_step_frame(
                pose=pose,
                timeout_sec=timeout_per_step_sec,
                on_frame=on_frame,
            )
            captured_frames[pose] = frame
            captured_poses.append(pose)
            pose_verified[pose] = strict_ok
            self._publish_status(
                student_id=student_id,
                name=name,
                step=step_num,
                pose=pose,
                status="CAPTURED",
                instruction=f"Captured {pose} pose!",
                captured_poses=list(captured_poses),
            )
            time.sleep(0.35)

        if not commit:
            return captured_frames, pose_verified

        record = self.save_student_record(
            student_id=student_id,
            name=name,
            frames_by_pose=captured_frames,
            class_year=class_year,
            pose_verified=pose_verified,
        )

        self._speak(f"Enrollment complete! {name} is registered with all 3 face angles.")
        self._publish_status(
            student_id=student_id,
            name=name,
            step=3,
            pose="done",
            status="COMPLETED",
            instruction=f"Enrolled {name} ({student_id}) with straight, left, and right photos.",
            captured_poses=list(captured_poses),
            extra={"pose_verified": pose_verified},
        )
        return record

    @staticmethod
    def _preview_b64(frame_bgr: np.ndarray, width: int = 220) -> str:
        """Small JPEG preview (Base64) of one captured pose for the staff review screen."""
        h, w = frame_bgr.shape[:2]
        scale = width / float(max(1, w))
        small = cv2.resize(frame_bgr, (width, max(1, int(h * scale))))
        ok, buf = cv2.imencode(".jpg", small, [int(cv2.IMWRITE_JPEG_QUALITY), 60])
        return base64.b64encode(buf.tobytes()).decode("ascii") if ok else ""

    @staticmethod
    def _decision_for(
        payload: Any, student_id: str, attempt: int, request_timestamp: Optional[int]
    ) -> Optional[str]:
        """Return accept/reattempt/cancel only if the decision belongs to THIS student, session and attempt."""
        if not isinstance(payload, dict):
            return None
        if str(payload.get("student_id", "")) != str(student_id):
            return None
        if request_timestamp is not None and payload.get("request_timestamp") != request_timestamp:
            return None
        if payload.get("attempt") != attempt:
            return None
        decision = str(payload.get("decision", "")).strip().lower()
        return decision if decision in ("accept", "reattempt", "cancel") else None

    def enroll_with_review(
        self,
        student_id: str,
        name: str,
        class_year: str = "",
        timeout_per_step_sec: float = 18.0,
        decision_timeout_sec: float = 180.0,
        max_attempts: int = 5,
        request_timestamp: Optional[int] = None,
        get_decision: Optional[Callable[[], Optional[Dict[str, Any]]]] = None,
        poll_interval_sec: float = 1.0,
        on_frame: Optional[Callable[[np.ndarray], None]] = None,
    ) -> Optional[Dict[str, Any]]:
        """
        Staff-supervised Face ID enrollment:
          capture 3 poses (blink straight / left / right) -> publish REVIEW photos ->
          wait for staff: OK (save) | Reattempt (capture again) | Cancel.
        Nothing is stored until staff taps OK.
        """
        self.request_timestamp = request_timestamp
        if get_decision is None and self.cloud is not None:
            get_decision = getattr(self.cloud, "get_enroll_decision", None)

        for attempt in range(1, max(1, max_attempts) + 1):
            self.attempt = attempt
            frames, verified = self.enroll_student_guided_3step(
                student_id=student_id,
                name=name,
                class_year=class_year,
                timeout_per_step_sec=timeout_per_step_sec,
                on_frame=on_frame,
                commit=False,
            )
            previews = {pose: self._preview_b64(img) for pose, img in frames.items()}
            self._speak("All three photos are captured. Please wait while staff checks them.")
            self._publish_status(
                student_id=student_id,
                name=name,
                step=3,
                pose="review",
                status="REVIEW",
                instruction="Check the 3 photos. Tap OK to save this Face ID, or Reattempt to scan again.",
                captured_poses=list(frames.keys()),
                extra={"previews": previews, "pose_verified": verified},
            )

            decision: Optional[str] = None
            deadline = time.monotonic() + max(0.2, decision_timeout_sec)
            while time.monotonic() < deadline and get_decision is not None:
                decision = self._decision_for(get_decision(), student_id, attempt, request_timestamp)
                if decision:
                    break
                time.sleep(max(0.05, poll_interval_sec))

            if decision == "accept":
                record = self.save_student_record(
                    student_id=student_id,
                    name=name,
                    frames_by_pose=frames,
                    class_year=class_year,
                    pose_verified=verified,
                )
                self._speak(f"Face ID saved. {name} is enrolled.")
                self._publish_status(
                    student_id, name, 3, "done", "COMPLETED",
                    f"Enrolled {name} ({student_id}) with straight, left, and right photos.",
                    list(frames.keys()), extra={"pose_verified": verified},
                )
                return record
            if decision == "reattempt":
                self._speak("Okay, let us try again.")
                self._publish_status(
                    student_id, name, 0, "restart", "REATTEMPT",
                    "Starting reattempt. Look straight at the camera and blink.", [],
                )
                continue
            if decision == "cancel":
                self._publish_status(student_id, name, 0, "cancelled", "CANCELLED", "Enrollment cancelled by staff.", [])
                return None
            self._publish_status(
                student_id, name, 0, "expired", "EXPIRED",
                "No confirmation received from staff. Nothing was saved. Please enroll again.", [],
            )
            return None

        self._publish_status(
            student_id, name, 0, "failed", "FAILED",
            f"Stopped after {max_attempts} attempts. Nothing was saved.", [],
        )
        return None

    def save_student_record(
        self,
        student_id: str,
        name: str,
        frames_by_pose: Dict[str, np.ndarray],
        class_year: str = "",
        pose_verified: Optional[Dict[str, bool]] = None,
    ) -> Dict[str, Any]:
        """Save all angle images, optional dlib encodings, `students.json`, and Firebase metadata."""
        resolved_year = class_year or config.ROBOT_DEFAULT_LOCATION
        year_subdir = config.get_student_year_subdir(resolved_year)
        year_dir = config.get_student_year_dir(resolved_year, base_dir=config.STUDENT_FACES_DIR)
        sid_safe = safe_student_id(student_id)
        images_map: Dict[str, str] = {}
        encoding_files: List[str] = []

        fr_mod: Any = None
        try:
            import face_recognition

            fr_mod = face_recognition
        except ImportError:
            fr_mod = None

        for pose, frame in frames_by_pose.items():
            img_name = f"{sid_safe}_{pose}.jpg"
            img_path = year_dir / img_name
            cv2.imwrite(str(img_path), frame)
            rel_img = f"{year_subdir}/{img_name}"
            images_map[pose] = rel_img

            if fr_mod is not None:
                try:
                    rgb = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
                    encs = fr_mod.face_encodings(rgb)
                    if encs:
                        enc_name = f"{sid_safe}_{pose}.npy"
                        np.save(year_dir / enc_name, encs[0])
                        encoding_files.append(f"{year_subdir}/{enc_name}")
                except Exception:
                    pass

        primary_img = images_map.get("straight") or next(iter(images_map.values()))
        primary_enc = encoding_files[0] if encoding_files else None

        if STUDENTS_META_PATH.exists():
            try:
                meta = json.loads(STUDENTS_META_PATH.read_text(encoding="utf-8"))
            except Exception:
                meta = {"students": []}
        else:
            meta = {"students": []}

        students = [s for s in meta.get("students", []) if s.get("id") != student_id]
        record: Dict[str, Any] = {
            "id": student_id,
            "name": name,
            "class_year": resolved_year,
            "year_folder": year_subdir,
            "image_file": primary_img,
            "images": images_map,
            "encoding_file": primary_enc,
            "encoding_files": encoding_files,
            "pose_verified": pose_verified or {},
            "enrolled_at": datetime.now(timezone.utc).isoformat(),
        }
        students.append(record)
        meta["students"] = students
        STUDENTS_META_PATH.write_text(json.dumps(meta, indent=2), encoding="utf-8")

        # Sync enrolled student profile + thumbnail to Firebase `/robot/students/<id>`
        if self.cloud is not None and hasattr(self.cloud, "upload_enrolled_student"):
            thumb_b64 = ""
            primary_frame = frames_by_pose.get("straight")
            if primary_frame is None and frames_by_pose:
                primary_frame = next(iter(frames_by_pose.values()))
            if primary_frame is not None:
                ok, buf = cv2.imencode(
                    ".jpg",
                    cv2.resize(primary_frame, (180, 180)),
                    [int(cv2.IMWRITE_JPEG_QUALITY), 65],
                )
                if ok:
                    thumb_b64 = base64.b64encode(buf.tobytes()).decode("ascii")
            self.cloud.upload_enrolled_student(
                student_id=student_id,
                student_data={
                    "id": student_id,
                    "name": name,
                    "class_year": record["class_year"],
                    "angles_enrolled": list(images_map.keys()),
                    "thumbnail_b64": thumb_b64,
                    "enrolled_at": record["enrolled_at"],
                },
            )
            self.cloud.upload_log(
                "INFO",
                "ENROLL",
                f"Enrolled student {name} ({student_id}) with {len(images_map)} angle image(s).",
            )

        logger.info(
            "Saved enrolled student %s (%s) with poses=%s -> %s",
            name,
            student_id,
            list(images_map.keys()),
            STUDENTS_META_PATH,
        )
        return record

    def enroll_from_image_paths(
        self,
        student_id: str,
        name: str,
        straight_path: str,
        left_path: Optional[str] = None,
        right_path: Optional[str] = None,
        class_year: str = "",
    ) -> Dict[str, Any]:
        """Enroll a student from 1 or 3 existing image files on disk."""
        frames: Dict[str, np.ndarray] = {}
        for pose, path_str in (("straight", straight_path), ("left", left_path), ("right", right_path)):
            if not path_str:
                continue
            p = Path(path_str)
            if not p.exists():
                raise FileNotFoundError(f"Student image not found: {p}")
            img = cv2.imread(str(p))
            if img is None:
                raise ValueError(f"Could not decode student image: {p}")
            frames[pose] = img
        return self.save_student_record(student_id, name, frames, class_year=class_year)

    def enroll_from_base64(
        self,
        student_id: str,
        name: str,
        images_b64: Dict[str, str],
        class_year: str = "",
    ) -> Dict[str, Any]:
        """Enroll a student from Base64 image(s) uploaded via Firebase from the Tutor app."""
        frames: Dict[str, np.ndarray] = {}
        for pose, b64_str in images_b64.items():
            if not b64_str:
                continue
            raw = base64.b64decode(b64_str)
            arr = np.frombuffer(raw, dtype=np.uint8)
            img = cv2.imdecode(arr, cv2.IMREAD_COLOR)
            if img is not None:
                frames[pose] = img
        if not frames:
            raise ValueError("No valid Base64 face images decoded.")
        return self.save_student_record(student_id, name, frames, class_year=class_year)

    def enroll_from_folder(self, folder_path: str, class_year: str = "") -> List[Dict[str, Any]]:
        """
        Bulk-enroll a folder of student photos.

        Supported filename patterns:
          - `STU001_Owshik.jpg` (ID_Name.jpg)
          - `Owshik.jpg` (uses sanitized name as ID)
          - Multi-angle grouping: `STU001_Owshik_straight.jpg`, `STU001_Owshik_left.jpg`, `STU001_Owshik_right.jpg`
        """
        folder = Path(folder_path)
        if not folder.is_dir():
            raise FileNotFoundError(f"Folder not found: {folder}")

        grouped: Dict[str, Dict[str, Any]] = {}
        valid_exts = {".jpg", ".jpeg", ".png", ".bmp"}

        for img_file in sorted(folder.iterdir()):
            if img_file.suffix.lower() not in valid_exts:
                continue
            stem = img_file.stem
            pose = "straight"
            for suffix in ("_straight", "_left", "_right"):
                if stem.lower().endswith(suffix):
                    pose = suffix.lstrip("_")
                    stem = stem[: -len(suffix)]
                    break

            parts = stem.split("_", 1)
            if len(parts) == 2 and parts[0].strip() and parts[1].strip():
                sid = parts[0].strip()
                sname = parts[1].replace("_", " ").strip()
            else:
                sid = safe_student_id(stem).upper()
                sname = stem.replace("_", " ").strip()

            img = cv2.imread(str(img_file))
            if img is None:
                continue
            entry = grouped.setdefault(sid, {"name": sname, "frames": {}})
            entry["frames"][pose] = img

        results: List[Dict[str, Any]] = []
        for sid, info in grouped.items():
            rec = self.save_student_record(
                student_id=sid,
                name=info["name"],
                frames_by_pose=info["frames"],
                class_year=class_year,
            )
            results.append(rec)
        return results

    def close(self) -> None:
        self.analyzer.close()
