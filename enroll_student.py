"""
Student Face Enrollment Utility for Mode 2 (Attendance).

Usage:
  # Enroll from live camera (PC webcam in SIMULATION_MODE or Pi Camera Module 3 on Pi 5)
  python enroll_student.py --id STU001 --name "Alice Sharma"

  # Enroll from an existing photo file
  python enroll_student.py --id STU002 --name "Bob Verma" --image path/to/bob.jpg
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import cv2
import numpy as np

import config
from core.camera import CameraManager

STUDENTS_META_PATH = config.STUDENT_FACES_DIR / "students.json"


def enroll_student(student_id: str, name: str, image_path: str | None = None) -> None:
    if image_path:
        src = Path(image_path)
        if not src.exists():
            print(f"[ERROR] Image not found: {src}")
            sys.exit(1)
        frame = cv2.imread(str(src))
        if frame is None:
            print(f"[ERROR] Could not decode image: {src}")
            sys.exit(1)
    else:
        cam = CameraManager()
        cam.start()
        try:
            print("Capturing student face from camera...")
            cam.trigger_autofocus()
            frame = cam.capture_frame()
        finally:
            cam.close()

    safe_id = "".join(c if c.isalnum() or c in "-_" else "_" for c in student_id)
    saved_img_name = f"{safe_id}.jpg"
    saved_img_path = config.STUDENT_FACES_DIR / saved_img_name
    cv2.imwrite(str(saved_img_path), frame)

    encoding_file = None
    try:
        import face_recognition

        rgb = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
        encs = face_recognition.face_encodings(rgb)
        if encs:
            encoding_file = f"{safe_id}.npy"
            np.save(config.STUDENT_FACES_DIR / encoding_file, encs[0])
            print(f"[OK] Saved 128-d face encoding -> {encoding_file}")
        else:
            print("[WARN] face_recognition found no face in frame; saved raw image for OpenCV fallback.")
    except ImportError:
        print("[INFO] `face_recognition` not installed; enrolled image for OpenCV fallback.")

    if STUDENTS_META_PATH.exists():
        meta = json.loads(STUDENTS_META_PATH.read_text(encoding="utf-8"))
    else:
        meta = {"students": []}

    students = [s for s in meta.get("students", []) if s.get("id") != student_id]
    students.append(
        {
            "id": student_id,
            "name": name,
            "image_file": saved_img_name,
            "encoding_file": encoding_file,
        }
    )
    meta["students"] = students
    STUDENTS_META_PATH.write_text(json.dumps(meta, indent=2), encoding="utf-8")
    print(f"[SUCCESS] Enrolled student '{name}' (ID: {student_id}) -> {STUDENTS_META_PATH}")


def main() -> None:
    parser = argparse.ArgumentParser(description="Enroll a student face for Mode 2 Attendance.")
    parser.add_argument("--id", required=True, help="Unique student ID (e.g. STU001)")
    parser.add_argument("--name", required=True, help="Student full name")
    parser.add_argument("--image", default=None, help="Optional path to student photo")
    args = parser.parse_args()
    enroll_student(args.id, args.name, args.image)


if __name__ == "__main__":
    main()
