"""
"Hacker test" for the live Firebase Realtime Database Security Rules.

Simulates real attackers against https://<project>-default-rtdb.firebaseio.com using only the public
REST API (exactly what a malicious person with a modified app or curl could do):

  - unauthenticated access
  - self-registered account with no role (privilege escalation attempts)
  - Staff trying admin-only actions (power control, config, staff accounts)
  - Staff trying to forge robot telemetry or impersonate other staff
  - Robot account trying to send commands
  - Malformed / oversized / unknown-field payload injection

Credentials come from `.secrets/accounts.json` (gitignored). Exit code 0 only if EVERY check passes.

Usage (from repo root):  python firebase/security_tests.py
"""

from __future__ import annotations

import json
import secrets
import string
import sys
import time
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import requests

ROOT = Path(__file__).resolve().parent.parent
DB_URL = "https://classroom-ai-robot-saj01-default-rtdb.firebaseio.com"
AUTH_URL = "https://identitytoolkit.googleapis.com/v1"

results: List[Tuple[bool, str]] = []


def sign_in(api_key: str, email: str, password: str) -> Dict[str, str]:
    r = requests.post(
        f"{AUTH_URL}/accounts:signInWithPassword?key={api_key}",
        json={"email": email, "password": password, "returnSecureToken": True},
        timeout=20,
    )
    r.raise_for_status()
    d = r.json()
    return {"token": d["idToken"], "uid": d["localId"]}


def call(method: str, path: str, token: Optional[str] = None, body: Any = None) -> requests.Response:
    params = {"auth": token} if token else {}
    return requests.request(
        method, f"{DB_URL}/{path.strip('/')}.json", params=params,
        data=json.dumps(body) if body is not None else None, timeout=20,
    )


def expect_allowed(name: str, resp: requests.Response) -> None:
    ok = resp.status_code == 200
    results.append((ok, f"ALLOW  {name}  -> HTTP {resp.status_code}"))


def expect_denied(name: str, resp: requests.Response) -> None:
    ok = resp.status_code in (400, 401, 403)
    results.append((ok, f"DENY   {name}  -> HTTP {resp.status_code}"))


def rand_pw() -> str:
    pool = string.ascii_letters + string.digits
    return "Aa1!" + "".join(secrets.choice(pool) for _ in range(16))


def main() -> int:
    secrets_file = ROOT / ".secrets" / "accounts.json"
    cfg = json.loads(secrets_file.read_text(encoding="utf-8"))
    api_key = cfg["api_key"]
    by_role = {a["role"]: a for a in cfg["accounts"]}
    admin = sign_in(api_key, by_role["admin"]["email"], by_role["admin"]["password"])
    staff = sign_in(api_key, by_role["staff"]["email"], by_role["staff"]["password"])
    robot = sign_in(api_key, by_role["robot"]["email"], by_role["robot"]["password"])

    # Attacker: anyone can self-register through the public Auth API -> must have ZERO access.
    atk_email = f"attacker-{secrets.token_hex(4)}@example.com"
    atk_pw = rand_pw()
    su = requests.post(
        f"{AUTH_URL}/accounts:signUp?key={api_key}",
        json={"email": atk_email, "password": atk_pw, "returnSecureToken": True}, timeout=20,
    ).json()
    attacker = {"token": su["idToken"], "uid": su["localId"]}
    now = int(time.time() * 1000)

    try:
        print("== 1. Unauthenticated internet attacker ==")
        for method, path in [("GET", "robot"), ("GET", "users"), ("GET", "robot/live_camera"), ("GET", "")]:
            expect_denied(f"anon {method} /{path}", call(method, path))
        expect_denied("anon PUT /robot/command", call("PUT", "robot/command", None, {"mode": "IDLE", "timestamp": now}))
        expect_denied("anon PUT /users/evil", call("PUT", "users/evil", None, {"role": "admin", "name": "x", "active": True}))

        print("== 2. Self-registered account WITHOUT a role (privilege escalation) ==")
        expect_denied("noRole GET /robot/status", call("GET", "robot/status", attacker["token"]))
        expect_denied("noRole GET /robot/live_camera", call("GET", "robot/live_camera", attacker["token"]))
        expect_denied("noRole GET /robot/students (student faces)", call("GET", "robot/students", attacker["token"]))
        expect_denied("noRole GET /users (list all accounts)", call("GET", "users", attacker["token"]))
        expect_denied("noRole PUT /robot/command", call("PUT", "robot/command", attacker["token"], {"mode": "TUTOR", "timestamp": now}))
        expect_denied("noRole PUT /robot/manual_control", call("PUT", "robot/manual_control", attacker["token"], {"action": "forward", "timestamp": now}))
        expect_denied("noRole make self admin /users/<own uid>", call("PUT", f"users/{attacker['uid']}", attacker["token"], {"role": "admin", "name": "evil", "active": True}))
        expect_denied("noRole make self staff", call("PUT", f"users/{attacker['uid']}/role", attacker["token"], "staff"))
        expect_denied("noRole wipe attendance", call("DELETE", "robot/attendance", attacker["token"]))

        print("== 3. Staff (legit user) trying to exceed permissions ==")
        expect_allowed("staff GET /robot/status", call("GET", "robot/status", staff["token"]))
        expect_allowed("staff PUT valid /robot/command", call("PUT", "robot/command", staff["token"], {"mode": "IDLE", "timestamp": now}))
        expect_allowed("staff PUT valid manual_control stop", call("PUT", "robot/manual_control", staff["token"], {"action": "stop", "timestamp": now}))
        expect_allowed("staff read OWN profile", call("GET", f"users/{staff['uid']}", staff["token"]))
        expect_denied("staff GET /users (all accounts)", call("GET", "users", staff["token"]))
        expect_denied("staff promote self to admin", call("PUT", f"users/{staff['uid']}/role", staff["token"], "admin"))
        expect_denied("staff create new admin account", call("PUT", "users/evilAdmin", staff["token"], {"role": "admin", "name": "x", "active": True}))
        expect_denied("staff safe_shutdown robot (admin only)", call("PUT", "robot/manual_control", staff["token"], {"action": "safe_shutdown", "timestamp": now}))
        expect_denied("staff reboot robot (admin only)", call("PUT", "robot/manual_control", staff["token"], {"action": "reboot", "timestamp": now}))
        expect_denied("staff change /robot/config (admin only)", call("PUT", "robot/config", staff["token"], {"default_drive_speed": 0.5}))
        expect_denied("staff forge robot status", call("PUT", "robot/status", staff["token"], {"state": "HACKED"}))
        expect_denied("staff forge attendance", call("PUT", "robot/attendance/2026-01-01", staff["token"], {"present": []}))
        expect_denied("staff delete student faces", call("DELETE", "robot/students", staff["token"]))
        expect_denied("staff invalid mode 'FORMAT_DISK'", call("PUT", "robot/command", staff["token"], {"mode": "FORMAT_DISK", "timestamp": now}))
        expect_denied("staff unknown action 'rm_rf'", call("PUT", "robot/manual_control", staff["token"], {"action": "rm_rf", "timestamp": now}))
        expect_denied("staff speed out of range (99)", call("PUT", "robot/manual_control", staff["token"], {"action": "forward", "speed": 99, "timestamp": now}))
        expect_denied("staff injected unknown field", call("PUT", "robot/manual_control", staff["token"], {"action": "stop", "timestamp": now, "cmd": "$(reboot)"}))
        expect_denied("staff oversized speak text (5000 chars)", call("PUT", "robot/manual_control", staff["token"], {"action": "speak", "text": "A" * 5000, "timestamp": now}))
        expect_denied("staff oversized syllabus DoS (300k)", call("PUT", "robot/syllabus", staff["token"], {"content": "A" * 300000}))
        expect_denied("staff action as number type confusion", call("PUT", "robot/manual_control", staff["token"], {"action": 7, "timestamp": now}))
        bk = {"staff_id": staff["uid"], "class_name": "1st Year", "subject": "Test", "time_slot": "10:00", "mode": "TUTOR", "status": "BOOKED"}
        expect_allowed("staff create OWN booking", call("PUT", "robot/bookings/test_own", staff["token"], bk))
        expect_denied("staff create booking as someone else", call("PUT", "robot/bookings/test_forged", staff["token"], {**bk, "staff_id": "someone_else"}))
        expect_denied("staff booking with invalid status", call("PUT", "robot/bookings/test_own", staff["token"], {**bk, "status": "HACKED"}))
        stu = {"id": "STU_TEST_1", "name": "Owshik", "class_year": "2nd Year", "roll_no": "22EC05", "department": "ECE"}
        expect_allowed("staff create student details (no login)", call("PUT", "robot/student_registry/STU_TEST_1", staff["token"], stu))
        expect_denied("staff student details with unknown field", call("PUT", "robot/student_registry/STU_TEST_1", staff["token"], {**stu, "password": "secret"}))
        dec = {"student_id": "STU_TEST_1", "request_timestamp": now, "attempt": 1, "decision": "reattempt", "timestamp": now}
        expect_allowed("staff send enroll_decision reattempt", call("PUT", "robot/enroll_decision", staff["token"], dec))
        expect_denied("staff send invalid enroll_decision", call("PUT", "robot/enroll_decision", staff["token"], {**dec, "decision": "delete_all"}))
        asgn = {"title": "Morning Attendance", "class_name": "2nd Year", "mode": "ATTENDANCE", "assigned_staff": "Prof. Arun", "time_slot": "09:00", "instructions": "Run 180 scan", "status": "ASSIGNED"}
        expect_denied("staff cannot create admin assignment", call("PUT", "robot/assignments/test_asgn_staff", staff["token"], asgn))

        print("== 4. Robot service account ==")
        expect_allowed("robot PUT /robot/status", call("PUT", "robot/status", robot["token"], {"state": "IDLE", "updated_at": "now"}))
        expect_allowed("robot GET /robot/command", call("GET", "robot/command", robot["token"]))
        expect_denied("robot PUT /robot/command (cannot self-command)", call("PUT", "robot/command", robot["token"], {"mode": "TUTOR", "timestamp": now}))
        expect_denied("robot PUT /robot/config", call("PUT", "robot/config", robot["token"], {"default_drive_speed": 1}))
        expect_denied("robot GET /users", call("GET", "users", robot["token"]))

        print("== 5. Admin (full control, but still validated) ==")
        expect_allowed("admin GET /users", call("GET", "users", admin["token"]))
        expect_allowed("admin PUT valid /robot/config", call("PUT", "robot/config", admin["token"], {"default_drive_speed": 0.65, "head_lift_up_sec": 2.5}))
        expect_denied("admin PUT invalid config (speed=5)", call("PUT", "robot/config", admin["token"], {"default_drive_speed": 5}))
        expect_denied("admin create user with bogus role", call("PUT", "users/test_bogus", admin["token"], {"role": "superuser", "name": "x", "active": True}))
        expect_allowed("admin create staff profile", call("PUT", "users/test_tmp_staff", admin["token"], {"role": "staff", "name": "Tmp", "active": True}))
        expect_allowed("admin override staff booking", call("PUT", "robot/bookings/test_own", admin["token"], {**bk, "status": "CANCELLED"}))
        expect_allowed("admin create robot work assignment", call("PUT", "robot/assignments/test_asgn_1", admin["token"], asgn))
        expect_allowed("staff update assignment status only", call("PATCH", "robot/assignments/test_asgn_1", staff["token"], {"status": "IN_PROGRESS"}))
        expect_denied("staff cannot tamper assignment title", call("PATCH", "robot/assignments/test_asgn_1", staff["token"], {"title": "Hacked"}))
        expect_allowed("admin safe_shutdown allowed by rules (then neutralised)", call("PUT", "robot/manual_control", admin["token"], {"action": "safe_shutdown", "timestamp": now}))
    finally:
        # Cleanup: neutralise commands & temp data, delete attacker account
        call("PUT", "robot/manual_control", admin["token"], {"action": "stop", "timestamp": int(time.time() * 1000) - 10 * 60 * 1000})
        call("PUT", "robot/command", admin["token"], {"mode": "IDLE", "timestamp": int(time.time() * 1000) - 10 * 60 * 1000})
        call("DELETE", "users/test_tmp_staff", admin["token"])
        call("DELETE", "robot/bookings/test_own", admin["token"])
        call("DELETE", "robot/student_registry/STU_TEST_1", admin["token"])
        call("DELETE", "robot/assignments/test_asgn_1", admin["token"])
        # Restore full /robot/status schema instead of leaving a minimal stub
        from seed_database import build_robot_status_payload
        call("PUT", "robot/status", robot["token"], build_robot_status_payload())
        requests.post(f"{AUTH_URL}/accounts:delete?key={api_key}", json={"idToken": attacker["token"]}, timeout=20)

    passed = sum(1 for ok, _ in results if ok)
    for ok, line in results:
        print(("[PASS] " if ok else "[FAIL] ") + line)
    print(f"\nSECURITY TEST RESULT: {passed}/{len(results)} passed")
    return 0 if passed == len(results) else 1


if __name__ == "__main__":
    sys.exit(main())
