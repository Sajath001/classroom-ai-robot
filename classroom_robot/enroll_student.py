"""
Student Face ID Enrollment Utility for Mode 2 (Attendance).

Supports 3 modes:
  1. Guided 3-Step Live Camera Enrollment (Blink Straight -> Turn Left -> Turn Right):
       python enroll_student.py --id STU005 --name "Owshik" --class "1st Year"

  2. Enroll from 1 or 3 existing student photo files:
       python enroll_student.py --id STU005 --name "Owshik" --image straight.jpg --left left.jpg --right right.jpg

  3. Bulk-enroll an entire folder of student photos in one command:
       python enroll_student.py --folder path/to/student_photos --class "1st Year"
"""

from __future__ import annotations

import argparse
import sys

import config
from core.audio import AudioManager
from core.camera import CameraManager
from core.cloud_sync import CloudSyncManager
from core.face_enrollment import FaceEnrollmentManager, safe_student_id


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Enroll student Face ID (3-step guided blink/left/right or image/folder upload)."
    )
    parser.add_argument("--id", dest="student_id", default=None, help="Unique student ID (e.g. STU005)")
    parser.add_argument("--name", default=None, help="Student full name (e.g. Owshik)")
    parser.add_argument("--class", dest="class_year", default="", help="Class / Year (e.g. 1st Year)")
    parser.add_argument("--image", default=None, help="Path to straight/front student photo")
    parser.add_argument("--left", default=None, help="Optional path to left-side student photo")
    parser.add_argument("--right", default=None, help="Optional path to right-side student photo")
    parser.add_argument("--folder", default=None, help="Bulk-enroll all student photos from a folder")
    parser.add_argument(
        "--timeout",
        type=float,
        default=18.0,
        help="Seconds to wait per pose step during live 3-step guided scan",
    )
    args = parser.parse_args()

    cloud = CloudSyncManager()

    # Mode 3: Bulk folder enrollment
    if args.folder:
        enroller = FaceEnrollmentManager(cloud=cloud)
        try:
            records = enroller.enroll_from_folder(args.folder, class_year=args.class_year)
            print(f"[SUCCESS] Bulk-enrolled {len(records)} student(s) from {args.folder}")
            for rec in records:
                print(f"  - {rec['id']} | {rec['name']} | angles={list(rec['images'].keys())}")
        finally:
            enroller.close()
            cloud.stop()
        return

    if not args.name:
        print("[ERROR] Provide --name (e.g. --name \"Owshik\") or --folder <dir>.")
        sys.exit(1)

    student_id = args.student_id or safe_student_id(args.name).upper()

    # Mode 2: Existing photo file(s)
    if args.image:
        enroller = FaceEnrollmentManager(cloud=cloud)
        try:
            rec = enroller.enroll_from_image_paths(
                student_id=student_id,
                name=args.name,
                straight_path=args.image,
                left_path=args.left,
                right_path=args.right,
                class_year=args.class_year,
            )
            print(
                f"[SUCCESS] Enrolled {rec['name']} ({rec['id']}) with angles={list(rec['images'].keys())}"
            )
        finally:
            enroller.close()
            cloud.stop()
        return

    # Mode 1: Guided 3-Step Live Camera Enrollment (Blink Straight -> Left -> Right)
    cam = CameraManager()
    audio = AudioManager()
    enroller = FaceEnrollmentManager(camera=cam, audio=audio, cloud=cloud)
    cam.start()
    try:
        print("\n=== 3-Step Guided Face ID Enrollment ===")
        print(f"Student: {args.name} ({student_id})")
        print("  Step 1: Look straight at camera & BLINK eyes")
        print("  Step 2: Turn head LEFT")
        print("  Step 3: Turn head RIGHT\n")
        rec = enroller.enroll_student_guided_3step(
            student_id=student_id,
            name=args.name,
            class_year=args.class_year or config.ROBOT_DEFAULT_LOCATION,
            timeout_per_step_sec=args.timeout,
        )
        print(
            f"[SUCCESS] Enrolled {rec['name']} ({rec['id']}) -> angles={list(rec['images'].keys())}"
        )
    finally:
        enroller.close()
        cam.close()
        audio.close()
        cloud.stop()


if __name__ == "__main__":
    main()
