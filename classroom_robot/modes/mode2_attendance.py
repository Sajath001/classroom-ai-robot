"""
Mode 2: Timed Head-Lift + 180° Servo Sweep + Accurate Face Recognition Attendance.

Upgrades:
  - 3-tier recognition backend:
      1) OpenCV YuNet + SFace ONNX (fast, accurate on Pi 5 with zero dlib/cmake build!)
      2) `face_recognition` (dlib 128-d embeddings)
      3) OpenCV Haar Cascade + HSV histogram fallback (always available)
  - Captures sharpest frame at each pan angle (`capture_sharpest_frame`)
  - Tracks both PRESENT and ABSENT students against the full enrolled roster
  - Saves CSV (`data/logs/attendance_YYYY-MM-DD.csv`) and uploads full roster report to Firebase
"""

from __future__ import annotations

import csv
import json
from collections import Counter
from datetime import date, datetime
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import cv2
import numpy as np

import config
from modes import BaseMode, RobotContext

STUDENTS_META_PATH = config.STUDENT_FACES_DIR / "students.json"


class FaceRecognizerBackend:
    """Unified face recognition wrapper supporting OpenCV SFace/YuNet, dlib, and Haar fallback."""

    def __init__(self) -> None:
        self.backend: str = "opencv-fallback"
        self._fr: Any = None
        self._yunet: Any = None
        self._sface: Any = None

        self.enrolled_roster: List[Dict[str, str]] = []
        self.known_names: List[str] = []
        self.known_ids: List[str] = []
        self.known_encodings: List[np.ndarray] = []
        self.known_hists: List[np.ndarray] = []

        self._cascade = cv2.CascadeClassifier(
            cv2.data.haarcascades + "haarcascade_frontalface_default.xml"
        )

        self._select_backend()
        self.load_enrolled_students()

    def _select_backend(self) -> None:
        pref = config.FACE_RECOGNITION_BACKEND.lower()

        # 1. OpenCV YuNet + SFace ONNX (ideal for Pi 5 ARM64)
        if pref in ("auto", "sface"):
            if (
                hasattr(cv2, "FaceDetectorYN")
                and hasattr(cv2, "FaceRecognizerSF")
                and config.YUNET_MODEL_PATH.exists()
                and config.SFACE_MODEL_PATH.exists()
            ):
                try:
                    self._yunet = cv2.FaceDetectorYN.create(
                        str(config.YUNET_MODEL_PATH), "", (320, 320), 0.75, 0.3, 5000
                    )
                    self._sface = cv2.FaceRecognizerSF.create(
                        str(config.SFACE_MODEL_PATH), ""
                    )
                    self.backend = "opencv-sface"
                    return
                except Exception:
                    pass

        # 2. dlib face_recognition
        if pref in ("auto", "dlib"):
            try:
                import face_recognition

                self._fr = face_recognition
                self.backend = "dlib"
                return
            except Exception:
                pass

        self.backend = "opencv-fallback"

    def load_enrolled_students(self, class_year: Optional[str] = None) -> None:
        self.enrolled_roster.clear()
        self.known_names.clear()
        self.known_ids.clear()
        self.known_encodings.clear()
        self.known_hists.clear()

        if not STUDENTS_META_PATH.exists():
            return
        try:
            data = json.loads(STUDENTS_META_PATH.read_text(encoding="utf-8"))
        except Exception:
            return

        all_students = data.get("students", [])
        target_class = (class_year or "").strip().lower()
        if target_class:
            filtered = [
                s for s in all_students
                if str(s.get("class_year", "")).strip().lower() == target_class
            ]
            # Use class-filtered roster if matching students exist; otherwise fall back to all
            entries = filtered if filtered else all_students
        else:
            entries = all_students

        for entry in entries:
            student_id = str(entry.get("id", "unknown"))
            name = str(entry.get("name", student_id))
            self.enrolled_roster.append({"student_id": student_id, "name": name})

            # Collect all angle encodings (multi-angle: straight, left, right)
            enc_files: List[str] = []
            if isinstance(entry.get("encoding_files"), list):
                enc_files.extend(str(f) for f in entry["encoding_files"] if f)
            if entry.get("encoding_file") and str(entry["encoding_file"]) not in enc_files:
                enc_files.append(str(entry["encoding_file"]))

            loaded_dlib = False
            if self.backend == "dlib" and enc_files:
                for ef in enc_files:
                    enc_path = config.STUDENT_FACES_DIR / ef
                    if enc_path.exists():
                        self.known_ids.append(student_id)
                        self.known_names.append(name)
                        self.known_encodings.append(np.load(enc_path))
                        loaded_dlib = True
                if loaded_dlib:
                    continue

            # Collect all angle images (straight, left, right + legacy image_file)
            img_files: List[str] = []
            images_dict = entry.get("images")
            if isinstance(images_dict, dict):
                for pose_key in ("straight", "left", "right"):
                    fname = images_dict.get(pose_key)
                    if fname and str(fname) not in img_files:
                        img_files.append(str(fname))
                for fname in images_dict.values():
                    if fname and str(fname) not in img_files:
                        img_files.append(str(fname))
            if entry.get("image_file") and str(entry["image_file"]) not in img_files:
                img_files.append(str(entry["image_file"]))

            for img_file in img_files:
                img_path = config.STUDENT_FACES_DIR / img_file
                if not img_path.exists():
                    continue
                img = cv2.imread(str(img_path))
                if img is None:
                    continue
                if self.backend == "opencv-sface":
                    feat = self._extract_sface_feature(img)
                    if feat is not None:
                        self.known_ids.append(student_id)
                        self.known_names.append(name)
                        self.known_encodings.append(feat)
                        continue
                elif self.backend == "dlib":
                    rgb = cv2.cvtColor(img, cv2.COLOR_BGR2RGB)
                    encs = self._fr.face_encodings(rgb)
                    if encs:
                        self.known_ids.append(student_id)
                        self.known_names.append(name)
                        self.known_encodings.append(encs[0])
                        continue

                self.known_ids.append(student_id)
                self.known_names.append(name)
                self.known_hists.append(self._compute_face_hist(img))

    def _extract_sface_feature(self, img_bgr: np.ndarray) -> np.ndarray | None:
        h, w = img_bgr.shape[:2]
        self._yunet.setInputSize((w, h))
        _, faces = self._yunet.detect(img_bgr)
        if faces is None or len(faces) == 0:
            return None
        aligned = self._sface.alignCrop(img_bgr, faces[0])
        return self._sface.feature(aligned)

    @staticmethod
    def _compute_face_hist(face_bgr: np.ndarray) -> np.ndarray:
        resized = cv2.resize(face_bgr, (128, 128))
        hsv = cv2.cvtColor(resized, cv2.COLOR_BGR2HSV)
        hist = cv2.calcHist([hsv], [0, 1], None, [32, 32], [0, 180, 0, 256])
        cv2.normalize(hist, hist)
        return hist.flatten()

    def recognize_frame(self, frame_bgr: np.ndarray) -> List[Tuple[str, str, float]]:
        """Return list of `(student_id, name, confidence)` found in the frame."""
        results: List[Tuple[str, str, float]] = []

        if self.backend == "opencv-sface" and self.known_encodings:
            h, w = frame_bgr.shape[:2]
            self._yunet.setInputSize((w, h))
            _, faces = self._yunet.detect(frame_bgr)
            if faces is not None:
                for face in faces:
                    aligned = self._sface.alignCrop(frame_bgr, face)
                    feat = self._sface.feature(aligned)
                    scores = [
                        float(
                            self._sface.match(
                                feat, ref, cv2.FaceRecognizerSF_FR_COSINE
                            )
                        )
                        for ref in self.known_encodings
                    ]
                    best_idx = int(np.argmax(scores))
                    best_score = scores[best_idx]
                    if best_score >= config.ATTENDANCE_SFACE_COSINE_THRESHOLD:
                        results.append(
                            (self.known_ids[best_idx], self.known_names[best_idx], best_score)
                        )
            return results

        if self.backend == "dlib" and self.known_encodings:
            small = cv2.resize(frame_bgr, (0, 0), fx=0.5, fy=0.5)
            rgb = cv2.cvtColor(small, cv2.COLOR_BGR2RGB)
            locations = self._fr.face_locations(rgb, model="hog")
            encodings = self._fr.face_encodings(rgb, locations)

            for enc in encodings:
                distances = self._fr.face_distance(self.known_encodings, enc)
                best_idx = int(np.argmin(distances))
                best_dist = float(distances[best_idx])
                if best_dist <= config.ATTENDANCE_MATCH_THRESHOLD:
                    confidence = max(0.0, min(1.0, 1.0 - best_dist))
                    results.append(
                        (self.known_ids[best_idx], self.known_names[best_idx], confidence)
                    )
            return results

        # OpenCV Haar Cascade + HSV Histogram fallback
        gray = cv2.cvtColor(frame_bgr, cv2.COLOR_BGR2GRAY)
        faces = self._cascade.detectMultiScale(
            gray, scaleFactor=1.15, minNeighbors=5, minSize=(60, 60)
        )
        for (x, y, w, h) in faces:
            crop = frame_bgr[y : y + h, x : x + w]
            if not self.known_hists:
                results.append(("UNENROLLED", "Unenrolled Face", 0.50))
                continue
            hist = self._compute_face_hist(crop)
            scores = [
                float(cv2.compareHist(hist, ref, cv2.HISTCMP_CORREL))
                for ref in self.known_hists
            ]
            best_idx = int(np.argmax(scores))
            best_score = scores[best_idx]
            if best_score >= 0.55:
                results.append(
                    (self.known_ids[best_idx], self.known_names[best_idx], best_score)
                )
        return results


class AttendanceMode(BaseMode):
    NAME = "ATTENDANCE"

    def __init__(self, ctx: RobotContext) -> None:
        super().__init__(ctx)
        self.recognizer = FaceRecognizerBackend()

    def run(self) -> None:
        self.reset()
        current_loc = self.ctx.cloud._last_location_val or config.ROBOT_DEFAULT_LOCATION
        self.recognizer.load_enrolled_students(class_year=current_loc)
        self.logger.info(
            "Starting Mode 2: Attendance Scan (class=%s, backend=%s, enrolled=%d).",
            current_loc,
            self.recognizer.backend,
            len(self.recognizer.enrolled_roster),
        )
        self.ctx.cloud.upload_log("INFO", self.NAME, "Attendance scan started.")
        self.ctx.audio.speak("Starting classroom attendance scan. Please look toward my camera.")

        hit_counts: Counter[Tuple[str, str]] = Counter()
        best_confidence: Dict[Tuple[str, str], float] = {}
        first_seen_angle: Dict[Tuple[str, str], float] = {}

        try:
            # 1. Timed DC Head-Lift UP
            if not self.ctx.motors.lift_head_up(stop_event=self.stop_event):
                self.logger.warning("Head lift interrupted; aborting attendance scan.")
                return

            # 2. Smooth 180-degree Pan Servo Sweep
            for angle in self.ctx.motors.sweep_180(
                step_deg=config.MOTION.servo_step_deg,
                settle_sec=config.MOTION.servo_settle_sec,
                return_to_center=True,
                stop_event=self.stop_event,
            ):
                if self.stop_event.is_set():
                    break
                self.logger.info("Scanning attendance at pan angle %+.1f°...", angle)
                self.ctx.camera.trigger_autofocus()

                for _ in range(config.ATTENDANCE_SWEEP_FRAMES_PER_ANGLE):
                    if self.stop_event.is_set():
                        break
                    frame = self.ctx.camera.capture_sharpest_frame(samples=2, delay_sec=0.04)
                    matches = self.recognizer.recognize_frame(frame)
                    for sid, name, conf in matches:
                        key = (sid, name)
                        hit_counts[key] += 1
                        best_confidence[key] = max(best_confidence.get(key, 0.0), conf)
                        first_seen_angle.setdefault(key, angle)

        finally:
            # 3. Always return servo to center and lower head safely
            self.ctx.motors.center_head()
            self.ctx.motors.lower_head_down()

        # 4. Build Present & Absent roster report
        today_str = date.today().isoformat()
        now_str = datetime.now().strftime("%H:%M:%S")
        present_records: List[Dict[str, Any]] = []
        present_ids: set[str] = set()

        for (sid, name), count in hit_counts.items():
            if sid == "UNENROLLED":
                continue
            if count >= config.ATTENDANCE_MIN_HITS:
                present_ids.add(sid)
                present_records.append(
                    {
                        "student_id": sid,
                        "name": name,
                        "status": "PRESENT",
                        "confidence": round(best_confidence[(sid, name)], 3),
                        "pan_angle_deg": first_seen_angle[(sid, name)],
                        "timestamp": now_str,
                    }
                )

        absent_records: List[Dict[str, Any]] = [
            {
                "student_id": s["student_id"],
                "name": s["name"],
                "status": "ABSENT",
                "confidence": 0.0,
                "pan_angle_deg": "",
                "timestamp": now_str,
            }
            for s in self.recognizer.enrolled_roster
            if s["student_id"] not in present_ids
        ]

        csv_path = self._save_attendance_csv(today_str, present_records + absent_records)
        current_loc = self.ctx.cloud._last_location_val or config.ROBOT_DEFAULT_LOCATION
        self.ctx.cloud.upload_attendance(
            today_str, present_records, absent=absent_records, location=current_loc
        )

        if present_records:
            names_spoken = ", ".join(r["name"] for r in present_records[:10])
            self.ctx.audio.speak(
                f"Attendance complete. {len(present_records)} present: {names_spoken}. "
                f"{len(absent_records)} absent.",
                blocking=True,
            )
        else:
            self.ctx.audio.speak(
                "Attendance scan complete. No enrolled student faces were matched. "
                "You can enroll students using enroll_student.py.",
                blocking=True,
            )

        self.logger.info(
            "Attendance saved to %s (%d present, %d absent).",
            csv_path,
            len(present_records),
            len(absent_records),
        )
        self.ctx.cloud.upload_log(
            "INFO",
            self.NAME,
            f"Attendance complete: {len(present_records)} present, {len(absent_records)} absent.",
        )

    @staticmethod
    def _save_attendance_csv(date_str: str, records: List[Dict[str, Any]]) -> Path:
        csv_path = config.LOGS_DIR / f"attendance_{date_str}.csv"
        fieldnames = [
            "student_id",
            "name",
            "status",
            "confidence",
            "pan_angle_deg",
            "timestamp",
        ]
        with csv_path.open("w", newline="", encoding="utf-8") as f:
            writer = csv.DictWriter(f, fieldnames=fieldnames)
            writer.writeheader()
            writer.writerows(records)
        return csv_path
