"""
Interactive Laptop Webcam Verification Tool for the Classroom Robot.

Uses the robot's actual CameraManager and computer-vision pipelines:
  [1] Obstacle Avoidance (VisionObstacleDetector L/C/R ROI & clearances)
  [2] Exam Proctor (HeadPoseAnalyzer Yaw/Pitch/Roll & anomaly detection)
  [3] Attendance Face Recognition (FaceRecognizerBackend + Haar face boxes)
  [S] Save snapshot to data/logs/
  [Q] or [ESC] Quit

Examples:
  python test_camera_live.py
  python test_camera_live.py --mode proctor
  python test_camera_live.py --headless --frames 5 --save-preview data/logs/camera_test_preview.jpg
"""

from __future__ import annotations

import argparse
import os
import sys
import time
from datetime import datetime
from pathlib import Path

os.environ.setdefault("SIMULATION_MODE", "true")

import cv2
import numpy as np

import config
from core.camera import CameraManager
from core.obstacle_avoidance import VisionObstacleDetector
from modes.mode2_attendance import FaceRecognizerBackend
from modes.mode5_exam_proctor import HeadPoseAnalyzer

MODES = {
    "1": "obstacle",
    "2": "proctor",
    "3": "attendance",
}


def _draw_top_hud(
    canvas: np.ndarray,
    active_mode: str,
    fps: float,
    sharpness: float,
    using_synthetic: bool,
) -> None:
    h, w = canvas.shape[:2]
    overlay = canvas.copy()
    cv2.rectangle(overlay, (0, 0), (w, 68), (18, 22, 30), -1)
    cv2.addWeighted(overlay, 0.78, canvas, 0.22, 0, canvas)

    src_tag = "SYNTHETIC" if using_synthetic else f"WEBCAM #{config.CAMERA.camera_index}"
    header = (
        f"MODE: {active_mode.upper()} | {src_tag} ({w}x{h}) | "
        f"FPS: {fps:.1f} | Sharpness: {sharpness:.0f}"
    )
    cv2.putText(
        canvas,
        header,
        (14, 26),
        cv2.FONT_HERSHEY_SIMPLEX,
        0.65,
        (100, 235, 255),
        2,
        cv2.LINE_AA,
    )
    cv2.putText(
        canvas,
        "[1] Obstacle  [2] Proctor  [3] Attendance  [S] Snapshot  [Q] Quit",
        (14, 54),
        cv2.FONT_HERSHEY_SIMPLEX,
        0.55,
        (220, 225, 235),
        1,
        cv2.LINE_AA,
    )


def _draw_obstacle_overlay(
    canvas: np.ndarray, detector: VisionObstacleDetector
) -> str:
    scan = detector.analyze_frame(canvas)
    h, w = canvas.shape[:2]
    y0 = int(h * config.OBSTACLE.roi_top_frac)
    y1 = int(h * config.OBSTACLE.roi_bottom_frac)
    band_w = w // 3

    bands = [
        ("LEFT", 0, band_w, scan.left_clearance, scan.left_clearance < config.OBSTACLE.clear_score_threshold),
        ("CENTER", band_w, 2 * band_w, scan.center_clearance, scan.blocked),
        ("RIGHT", 2 * band_w, w, scan.right_clearance, scan.right_clearance < config.OBSTACLE.clear_score_threshold),
    ]
    for label, x0, x1, score, is_bad in bands:
        color = (0, 0, 245) if is_bad else (0, 210, 90)
        cv2.rectangle(canvas, (x0 + 2, y0), (x1 - 2, y1), color, 2)
        cv2.putText(
            canvas,
            f"{label}: {score:.2f}",
            (x0 + 12, y0 + 28),
            cv2.FONT_HERSHEY_SIMPLEX,
            0.65,
            color,
            2,
            cv2.LINE_AA,
        )

    status_color = (0, 0, 255) if scan.blocked else (0, 220, 100)
    status_txt = (
        f"BLOCKED ({scan.reason}) -> Suggested Detour: {scan.suggested_direction.upper()}"
        if scan.blocked
        else f"PATH CLEAR (L:{scan.left_clearance:.2f} C:{scan.center_clearance:.2f} R:{scan.right_clearance:.2f})"
    )
    cv2.putText(
        canvas,
        status_txt,
        (14, h - 18),
        cv2.FONT_HERSHEY_SIMPLEX,
        0.65,
        status_color,
        2,
        cv2.LINE_AA,
    )
    return status_txt


def _draw_proctor_overlay(
    canvas: np.ndarray, analyzer: HeadPoseAnalyzer
) -> str:
    detections = analyzer.analyze(canvas)
    h = canvas.shape[0]
    for det in detections:
        x1, y1, x2, y2 = det["bbox"]
        reason = det.get("suspicious_reason")
        color = (0, 0, 255) if reason else (0, 210, 90)
        cv2.rectangle(canvas, (x1, y1), (x2, y2), color, 2)
        pose_lbl = f"Y:{det['yaw']:+.1f} P:{det['pitch']:+.1f} R:{det['roll']:+.1f}"
        cv2.putText(
            canvas,
            pose_lbl,
            (x1, max(85, y1 - 10)),
            cv2.FONT_HERSHEY_SIMPLEX,
            0.6,
            color,
            2,
            cv2.LINE_AA,
        )
        if reason:
            cv2.putText(
                canvas,
                reason,
                (x1, min(h - 36, y2 + 22)),
                cv2.FONT_HERSHEY_SIMPLEX,
                0.55,
                (0, 0, 255),
                2,
                cv2.LINE_AA,
            )

    summary = f"Proctor ({analyzer.backend_name}): {len(detections)} face(s) detected"
    cv2.putText(
        canvas,
        summary,
        (14, h - 18),
        cv2.FONT_HERSHEY_SIMPLEX,
        0.65,
        (100, 235, 255),
        2,
        cv2.LINE_AA,
    )
    return summary


def _draw_attendance_overlay(
    canvas: np.ndarray, recognizer: FaceRecognizerBackend
) -> str:
    h = canvas.shape[0]
    gray = cv2.cvtColor(canvas, cv2.COLOR_BGR2GRAY)
    faces = recognizer._cascade.detectMultiScale(
        gray, scaleFactor=1.15, minNeighbors=5, minSize=(60, 60)
    )
    for (x, y, fw, fh) in faces:
        cv2.rectangle(canvas, (x, y), (x + fw, y + fh), (255, 190, 50), 2)

    matches = recognizer.recognize_frame(canvas)
    y_cursor = 96
    for sid, name, conf in matches:
        color = (0, 220, 100) if sid != "UNENROLLED" else (0, 190, 255)
        cv2.putText(
            canvas,
            f"{sid}: {name} ({conf:.2f})",
            (14, y_cursor),
            cv2.FONT_HERSHEY_SIMPLEX,
            0.65,
            color,
            2,
            cv2.LINE_AA,
        )
        y_cursor += 28

    summary = (
        f"Attendance ({recognizer.backend}): enrolled={len(recognizer.enrolled_roster)}, "
        f"faces={len(faces)}, matches={len(matches)}"
    )
    cv2.putText(
        canvas,
        summary,
        (14, h - 18),
        cv2.FONT_HERSHEY_SIMPLEX,
        0.62,
        (100, 235, 255),
        2,
        cv2.LINE_AA,
    )
    return summary


def run_camera_test(
    initial_mode: str = "obstacle",
    headless: bool = False,
    max_frames: int = 0,
    save_preview: str | None = None,
) -> int:
    active_mode = initial_mode.lower()
    if active_mode not in MODES.values():
        raise ValueError(f"Unsupported mode: {initial_mode}")

    camera = CameraManager(simulation_mode=True)
    detector = VisionObstacleDetector()
    proctor = HeadPoseAnalyzer()
    attendance = FaceRecognizerBackend()

    camera.start()
    print(
        f"[CAMERA TEST] Started | mode={active_mode} | "
        f"using_synthetic={camera._using_synthetic} | "
        f"proctor={proctor.backend_name} | attendance={attendance.backend}"
    )

    frame_count = 0
    last_t = time.monotonic()
    fps = 0.0
    last_annotated: np.ndarray | None = None

    try:
        while True:
            frame = camera.capture_frame()
            now = time.monotonic()
            dt = max(1e-3, now - last_t)
            fps = 0.85 * fps + 0.15 * (1.0 / dt) if frame_count > 0 else (1.0 / dt)
            last_t = now
            frame_count += 1

            annotated = frame.copy()
            sharpness = camera.sharpness_score(frame)

            if active_mode == "obstacle":
                summary = _draw_obstacle_overlay(annotated, detector)
            elif active_mode == "proctor":
                summary = _draw_proctor_overlay(annotated, proctor)
            else:
                summary = _draw_attendance_overlay(annotated, attendance)

            _draw_top_hud(
                annotated,
                active_mode=active_mode,
                fps=fps,
                sharpness=sharpness,
                using_synthetic=camera._using_synthetic,
            )
            last_annotated = annotated

            if headless:
                print(
                    f"[FRAME {frame_count}] sharp={sharpness:.1f} | {summary}"
                )
            else:
                cv2.imshow("Classroom Robot - Laptop Camera Test", annotated)
                key = cv2.waitKey(1) & 0xFF
                if key in (ord("q"), 27):
                    break
                if chr(key) in MODES:
                    active_mode = MODES[chr(key)]
                    print(f"[CAMERA TEST] Switched mode -> {active_mode}")
                elif key == ord("s"):
                    ts = datetime.now().strftime("%Y%m%d_%H%M%S")
                    out_p = camera.save_snapshot(
                        config.LOGS_DIR / f"webcam_snapshot_{ts}.jpg", annotated
                    )
                    print(f"[CAMERA TEST] Saved snapshot -> {out_p}")

            if max_frames > 0 and frame_count >= max_frames:
                break
    finally:
        if save_preview and last_annotated is not None:
            saved = camera.save_snapshot(Path(save_preview), last_annotated)
            print(f"[CAMERA TEST] Saved preview -> {saved}")
        proctor.close()
        camera.close()
        if not headless:
            cv2.destroyAllWindows()

    return 0


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Test the Classroom Robot camera and vision pipelines using your laptop webcam."
    )
    parser.add_argument(
        "--mode",
        choices=["obstacle", "proctor", "attendance"],
        default="obstacle",
        help="Initial CV overlay mode",
    )
    parser.add_argument(
        "--headless",
        action="store_true",
        help="Run without opening a GUI window (prints per-frame CV metrics).",
    )
    parser.add_argument(
        "--frames",
        type=int,
        default=0,
        help="Stop automatically after N frames (0 = run until Q/ESC).",
    )
    parser.add_argument(
        "--save-preview",
        type=str,
        default=None,
        help="Optional path to save the last annotated frame.",
    )
    args = parser.parse_args()
    sys.exit(
        run_camera_test(
            initial_mode=args.mode,
            headless=args.headless,
            max_frames=args.frames,
            save_preview=args.save_preview,
        )
    )


if __name__ == "__main__":
    main()
