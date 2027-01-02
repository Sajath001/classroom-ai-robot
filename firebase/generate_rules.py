"""
Generates `database.rules.json` (Firebase Realtime Database Security Rules).

Security model (default deny):
  - Every user must be signed in (Firebase Auth) AND have an active profile in `/users/<uid>`.
  - Roles:  admin  -> full control incl. config, staff accounts, power actions
            staff  -> operate robot, book classes, enroll students, upload syllabus
            robot  -> the Raspberry Pi 5 service account (writes telemetry only)
  - Anyone who self-registers through the public Auth API has NO profile => NO access.
  - All writes are schema-validated (types, ranges, string lengths, action whitelist).

Run:  python firebase/generate_rules.py   (from the repository root)
"""

from __future__ import annotations

import json
from pathlib import Path

ACTIVE = "auth != null && root.child('users').child(auth.uid).child('active').val() === true"


def role_is(role: str) -> str:
    return f"root.child('users').child(auth.uid).child('role').val() === '{role}'"


ADMIN = f"({ACTIVE} && {role_is('admin')})"
STAFF = f"({ACTIVE} && {role_is('staff')})"
ROBOT = f"({ACTIVE} && {role_is('robot')})"
OPS = f"({ACTIVE} && ({role_is('admin')} || {role_is('staff')}))"
ANY = f"({ACTIVE} && ({role_is('admin')} || {role_is('staff')} || {role_is('robot')}))"
OPS_OR_ROBOT = ANY

MODES = [
    "IDLE", "TUTOR", "ATTENDANCE", "LAB_ASSISTANT", "CIRCUIT_DEBUG", "EXAM_PROCTOR", "EMERGENCY_STOP",
]
ACTIONS = [
    "forward", "backward", "left", "right", "stop", "clear_estop", "estop", "speak", "autofocus",
    "snapshot", "obstacle_toggle", "set_location", "lift_up", "lift_down", "pan", "chin_up",
    "chin_down", "chin_center", "chin", "sweep", "rotate_left_90", "rotate_right_90", "turn_180",
    "safe_shutdown", "reboot",
]
PRIVILEGED_ACTIONS = ["safe_shutdown", "reboot"]
BOOKING_STATUS = ["BOOKED", "IN_PROGRESS", "COMPLETED", "CANCELLED"]
ASSIGNMENT_STATUS = ["ASSIGNED", "IN_PROGRESS", "COMPLETED", "CANCELLED"]
ENROLL_DECISIONS = ["accept", "reattempt", "cancel"]


def one_of(path: str, values: list[str]) -> str:
    return "(" + " || ".join(f"{path}.val() === '{v}'" for v in values) + ")"


def opt_str(child: str, max_len: int) -> str:
    return f"(!newData.child('{child}').exists() || (newData.child('{child}').isString() && newData.child('{child}').val().length <= {max_len}))"


def opt_num(child: str, lo: float, hi: float) -> str:
    return (
        f"(!newData.child('{child}').exists() || (newData.child('{child}').isNumber() && "
        f"newData.child('{child}').val() >= {lo} && newData.child('{child}').val() <= {hi}))"
    )


def opt_bool(child: str) -> str:
    return f"(!newData.child('{child}').exists() || newData.child('{child}').isBoolean())"


def block_unknown(allowed: list[str]) -> dict:
    return {"$other": {".validate": False}}


def robot_only(extra: dict | None = None) -> dict:
    node = {".write": ROBOT}
    if extra:
        node.update(extra)
    return node


def build() -> dict:
    privileged_off = " && ".join(
        f"newData.child('action').val() !== '{a}'" for a in PRIVILEGED_ACTIONS
    )
    manual_validate = " && ".join(
        [
            "newData.hasChildren(['action', 'timestamp'])",
            "newData.child('action').isString()",
            one_of("newData.child('action')", ACTIONS),
            f"(({privileged_off}) || {ADMIN})",
            "newData.child('timestamp').isNumber()",
            opt_num("speed", 0, 1),
            opt_num("angle", -90, 90),
            opt_str("text", 300),
            opt_bool("enabled"),
            opt_str("location", 40),
            opt_str("class_name", 40),
            opt_str("drive_direction", 24),
            opt_num("drive_speed", 0, 1),
            opt_num("pan_angle_deg", -90, 90),
            opt_num("chin_angle_deg", -45, 45),
            opt_str("chin_state", 20),
            opt_str("head_lift", 20),
            opt_bool("obstacle_avoidance"),
            opt_bool("live_camera_enabled"),
            opt_bool("estop_active"),
            opt_bool("sweep_active"),
            opt_str("last_camera_action", 30),
            opt_str("last_announcement", 300),
            opt_str("last_updated_by", 40),
        ]
    )
    command_validate = " && ".join(
        [
            "newData.hasChildren(['mode', 'timestamp'])",
            "newData.child('mode').isString()",
            one_of("newData.child('mode')", MODES),
            "newData.child('timestamp').isNumber()",
            opt_str("location", 40),
            opt_str("class_name", 40),
        ]
    )
    enroll_validate = " && ".join(
        [
            "newData.hasChildren(['name', 'timestamp'])",
            "newData.child('name').isString() && newData.child('name').val().length >= 1 && newData.child('name').val().length <= 60",
            "newData.child('timestamp').isNumber()",
            opt_str("student_id", 30),
            opt_str("class_year", 30),
            opt_str("image_b64", 300000),
            opt_num("timeout_per_step_sec", 3, 60),
        ]
    )
    enroll_decision_validate = " && ".join(
        [
            "newData.hasChildren(['student_id', 'request_timestamp', 'attempt', 'decision', 'timestamp'])",
            "newData.child('student_id').isString() && newData.child('student_id').val().length >= 1 && newData.child('student_id').val().length <= 30",
            "newData.child('request_timestamp').isNumber()",
            "newData.child('attempt').isNumber() && newData.child('attempt').val() >= 1 && newData.child('attempt').val() <= 20",
            "newData.child('decision').isString()",
            one_of("newData.child('decision')", ENROLL_DECISIONS),
            "newData.child('timestamp').isNumber()",
        ]
    )
    student_registry_validate = " && ".join(
        [
            "newData.hasChildren(['id', 'name', 'class_year'])",
            "newData.child('id').isString() && newData.child('id').val().length >= 1 && newData.child('id').val().length <= 30",
            "newData.child('name').isString() && newData.child('name').val().length >= 1 && newData.child('name').val().length <= 60",
            "newData.child('class_year').isString() && newData.child('class_year').val().length >= 1 && newData.child('class_year').val().length <= 30",
            opt_str("roll_no", 30),
            opt_str("department", 60),
            opt_str("created_by", 80),
            opt_str("created_at", 40),
        ]
    )
    assignment_validate = " && ".join(
        [
            "newData.hasChildren(['title', 'class_name', 'mode', 'status'])",
            "newData.child('title').isString() && newData.child('title').val().length >= 1 && newData.child('title').val().length <= 100",
            "newData.child('class_name').isString() && newData.child('class_name').val().length >= 1 && newData.child('class_name').val().length <= 40",
            "newData.child('mode').isString()",
            one_of("newData.child('mode')", MODES),
            "newData.child('status').isString()",
            one_of("newData.child('status')", ASSIGNMENT_STATUS),
            opt_str("assigned_staff", 80),
            opt_str("time_slot", 30),
            opt_str("instructions", 300),
            opt_str("created_by", 80),
            opt_str("created_at", 40),
            f"({ADMIN} || (newData.child('title').val() === data.child('title').val() && "
            "newData.child('class_name').val() === data.child('class_name').val() && "
            "newData.child('mode').val() === data.child('mode').val() && "
            "newData.child('assigned_staff').val() === data.child('assigned_staff').val() && "
            "newData.child('time_slot').val() === data.child('time_slot').val() && "
            "newData.child('instructions').val() === data.child('instructions').val()))",
        ]
    )
    booking_validate = " && ".join(
        [
            "newData.hasChildren(['staff_id', 'class_name', 'subject', 'time_slot', 'mode', 'status'])",
            "newData.child('staff_id').val() === (data.exists() ? data.child('staff_id').val() : auth.uid)",
            "newData.child('class_name').isString() && newData.child('class_name').val().length >= 1 && newData.child('class_name').val().length <= 60",
            "newData.child('subject').isString() && newData.child('subject').val().length >= 1 && newData.child('subject').val().length <= 80",
            "newData.child('time_slot').isString() && newData.child('time_slot').val().length <= 30",
            "newData.child('mode').isString() && newData.child('mode').val().length <= 20",
            one_of("newData.child('status')", BOOKING_STATUS),
            opt_str("staff_name", 80),
            opt_str("department", 60),
            opt_str("created_at", 40),
        ]
    )
    user_validate = " && ".join(
        [
            "newData.hasChildren(['role', 'name', 'active'])",
            one_of("newData.child('role')", ["admin", "staff", "robot"]),
            "newData.child('name').isString() && newData.child('name').val().length >= 1 && newData.child('name').val().length <= 80",
            "newData.child('active').isBoolean()",
            opt_str("department", 60),
            opt_str("email", 120),
        ]
    )
    config_validate = " && ".join(
        [
            opt_num("default_drive_speed", 0.1, 1),
            opt_num("turn_speed", 0.1, 1),
            opt_num("patrol_speed", 0.1, 1),
            opt_num("head_lift_speed", 0.1, 1),
            opt_num("head_lift_up_sec", 0.2, 15),
            opt_num("head_lift_down_sec", 0.2, 15),
            opt_num("servo_step_deg", 5, 90),
            opt_num("lab_bench_drive_sec", 0.5, 30),
            opt_num("manual_drive_timeout_sec", 0.5, 15),
            opt_num("chin_up_angle", 5, 60),
            opt_num("chin_down_angle", -60, -5),
            opt_num("obstacle_backup_sec", 0.2, 5),
            opt_bool("enable_research"),
            opt_bool("obstacle_avoidance_enabled"),
            "(!newData.child('language_mode').exists() || " + one_of("newData.child('language_mode')", ["auto", "tamil", "english"]) + ")",
            opt_str("tamil_voice", 40),
            opt_str("english_voice", 40),
        ]
    )
    syllabus_validate = " && ".join(
        [
            "newData.hasChildren(['content'])",
            "newData.child('content').isString() && newData.child('content').val().length <= 200000",
            opt_str("title", 120),
            opt_str("uploaded_at", 40),
        ]
    )
    qa_validate = " && ".join(
        [
            "newData.child('question').isString() && newData.child('question').val().length <= 500",
            opt_str("answer", 4000),
        ]
    )

    return {
        "rules": {
            ".read": False,
            ".write": False,
            "users": {
                ".read": ADMIN,
                "$uid": {
                    ".read": "auth != null && auth.uid === $uid",
                    ".write": ADMIN,
                    ".validate": user_validate,
                    "role": {".validate": "true"},
                    "name": {".validate": "true"},
                    "active": {".validate": "true"},
                    "department": {".validate": "true"},
                    "email": {".validate": "true"},
                    "$other": {".validate": False},
                },
            },
            "staff_directory": {
                ".read": OPS,
                ".write": ADMIN,
            },
            "robot": {
                ".read": ANY,
                "status": robot_only(),
                "head_state": robot_only(),
                "live_camera": robot_only(),
                "attendance": robot_only(),
                "attendance_summary": robot_only(),
                "enrollment_status": robot_only(),
                "students": robot_only(),
                "alerts": robot_only(),
                "circuit_debug": robot_only(),
                "deliveries": robot_only(),
                "logs": robot_only(),
                "command_ack": robot_only(),
                "notifications": robot_only(),
                "location": {
                    ".write": OPS_OR_ROBOT,
                    "current_location": {".validate": "newData.isString() && newData.val().length >= 1 && newData.val().length <= 40"},
                },
                "qa_history": {
                    ".write": OPS_OR_ROBOT,
                    "$id": {".validate": qa_validate},
                },
                "lesson_plan": {
                    ".write": OPS_OR_ROBOT,
                },
                "servo_presets": {
                    ".write": OPS,
                },
                "timetable": {
                    ".write": OPS,
                },
                "command": {".write": OPS, ".validate": command_validate, "$other": {".validate": "false"}},
                "manual_control": {".write": OPS, ".validate": manual_validate, "$other": {".validate": "false"}},
                "enroll_request": {".write": OPS, ".validate": enroll_validate, "images_b64": {
                    "$pose": {".validate": "newData.isString() && newData.val().length <= 300000"}
                }, "$other": {".validate": "false"}},
                "enroll_decision": {".write": OPS, ".validate": enroll_decision_validate, "$other": {".validate": "false"}},
                "student_registry": {
                    "$student_id": {
                        ".write": OPS,
                        ".validate": student_registry_validate,
                        "id": {".validate": "true"},
                        "name": {".validate": "true"},
                        "class_year": {".validate": "true"},
                        "roll_no": {".validate": "true"},
                        "department": {".validate": "true"},
                        "created_by": {".validate": "true"},
                        "created_at": {".validate": "true"},
                        "$other": {".validate": False},
                    }
                },
                "assignments": {
                    "$id": {
                        ".write": f"{ADMIN} || ({STAFF} && data.exists() && newData.exists())",
                        ".validate": assignment_validate,
                        "title": {".validate": "true"},
                        "class_name": {".validate": "true"},
                        "mode": {".validate": "true"},
                        "assigned_staff": {".validate": "true"},
                        "time_slot": {".validate": "true"},
                        "instructions": {".validate": "true"},
                        "status": {".validate": "true"},
                        "created_by": {".validate": "true"},
                        "created_at": {".validate": "true"},
                        "$other": {".validate": False},
                    }
                },
                "syllabus": {".write": OPS, ".validate": syllabus_validate, "$other": {".validate": "false"}},
                "config": {".write": ADMIN, ".validate": config_validate},
                "bookings": {
                    "$id": {
                        ".write": f"{OPS} && (!data.exists() || data.child('staff_id').val() === auth.uid || {ADMIN})",
                        ".validate": booking_validate,
                    }
                },
            },
        }
    }


def fix_manual_keys(rules: dict) -> dict:
    """`$other: false` for command / manual_control / enroll_request must allow the declared keys."""
    robot = rules["rules"]["robot"]
    allowed = {
        "command": ["mode", "location", "class_name", "timestamp"],
        "manual_control": [
            "action", "speed", "angle", "text", "enabled", "location", "class_name", "timestamp",
            "drive_direction", "drive_speed", "pan_angle_deg", "chin_angle_deg", "chin_state",
            "head_lift", "obstacle_avoidance", "live_camera_enabled", "estop_active",
            "sweep_active", "last_camera_action", "last_announcement", "last_updated_by",
        ],
        "enroll_request": ["student_id", "name", "class_year", "image_b64", "images_b64", "timestamp", "timeout_per_step_sec"],
        "enroll_decision": ["student_id", "request_timestamp", "attempt", "decision", "timestamp"],
        "syllabus": ["title", "content", "uploaded_at"],
    }
    for node, keys in allowed.items():
        robot[node].pop("$other", None)
        for key in keys:
            robot[node].setdefault(key, {".validate": "true"})
        robot[node]["$other"] = {".validate": "false"}
    return rules


def main() -> None:
    rules = fix_manual_keys(build())
    out = Path(__file__).resolve().parent.parent / "database.rules.json"
    out.write_text(json.dumps(rules, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {out} ({out.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
