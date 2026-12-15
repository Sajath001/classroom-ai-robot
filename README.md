# Autonomous 5-in-1 Classroom & Lab AI Robot (Raspberry Pi 5)

A modular, production-ready Python robotics platform designed for **Raspberry Pi 5** (64-bit Bookworm/Trixie) with **Camera Module 3**, differential DC drive motors (software PWM), a timed DC head-lift motor, a 180° pan servo, microphone, and speaker — with a built-in **`SIMULATION_MODE`** Hardware Abstraction Layer for zero-hardware PC testing.

---

## Features (5 Autonomous Modes)

1. **Mode 1 — Autonomous Tutor (`modes/mode1_tutor.py`)**: Ingests a course syllabus (local or uploaded via Firebase), uses **Gemini 2.5 Flash** (`google-genai` SDK) to generate a daily schedule JSON, delivers lessons via non-blocking TTS, pauses for student voice Q&A, and runs an end-of-lesson review quiz.
2. **Mode 2 — Automated Attendance (`modes/mode2_attendance.py`)**: Raises the head via the timed DC head-lift motor, sweeps the 180° pan servo across the room, triggers Camera Module 3 autofocus, recognizes enrolled students (`face_recognition` with automatic OpenCV fallback), saves CSV logs, uploads to Firebase, and lowers the head.
3. **Mode 3 — Lab Assistant (`modes/mode3_lab_assistant.py`)**: Listens for spoken component requests, parses items/quantities/safety notes with Gemini against `data/lab_inventory.json`, autonomously navigates to the storage bench, confirms loading, delivers components to the student, and updates stock.
4. **Mode 4 — Visual Circuit Debugger (`modes/mode4_circuit_debug.py`)**: Guides the student to hold their breadboard in front of the camera, triggers close-up autofocus, sends the image + symptom to Gemini Vision, speaks safety warnings first, and runs an interactive step-by-step fix-and-recheck loop.
5. **Mode 5 — Exam Hall Proctor (`modes/mode5_exam_proctor.py`)**: Patrols the aisle in slow segments, sweeps the 180° servo, estimates 3D head pose (Yaw/Pitch/Roll) via MediaPipe Face Mesh + `cv2.solvePnP` (with OpenCV fallback), verifies sustained anomalies with Gemini Vision, saves annotated snapshots, and pushes alerts to Firebase.

---

## Quickstart: PC Simulation Mode (Zero Hardware Needed)

```bash
cd classroom_robot
python -m venv .venv
# Windows: .venv\Scripts\activate  |  Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env
# Edit .env and add your GEMINI_API_KEY (optional: runs in mock AI mode if omitted)
```

Run the non-interactive self-test:
```bash
python main.py --self-test
```

Run the interactive CLI (all 5 modes):
```bash
python main.py
```

Enroll a student for Mode 2 Attendance:
```bash
python enroll_student.py --id STU001 --name "Alice Sharma"
```

---

## Raspberry Pi 5 Deployment (Bookworm / Trixie 64-bit)

Copy the `classroom_robot/` folder to your Raspberry Pi 5 and run:

```bash
cd classroom_robot
chmod +x setup_pi5.sh
./setup_pi5.sh
cp .env.example .env
```

Edit `.env`:
```env
SIMULATION_MODE=false
GEMINI_API_KEY=your_real_gemini_api_key
FIREBASE_URL=https://your-project-default-rtdb.firebaseio.com
```

Launch (interactive or headless daemon):
```bash
source .venv/bin/activate
python3 main.py --headless
```

> **Pi 5 Compatibility Note:** `core/hardware_hal.py` exclusively uses `gpiozero` with `LGPIOFactory` (`lgpio`) for the Pi 5 RP1 chip and `picamera2` for Camera Module 3 autofocus. Legacy `RPi.GPIO` is never imported.

---

## Default BCM GPIO Pin Mapping (`config.py`)

| Actuator | Signal | BCM GPIO Pin |
|---|---|---|
| Left DC Drive Motor | Forward / Backward / Enable | GPIO 17 / GPIO 27 / GPIO 22 |
| Right DC Drive Motor | Forward / Backward / Enable | GPIO 23 / GPIO 24 / GPIO 25 |
| Timed DC Head-Lift Motor | Up / Down / Enable | GPIO 5 / GPIO 6 / GPIO 13 |
| 180° Pan Servo | PWM Signal | GPIO 18 |

---

## Firebase Realtime Database Schema

| Path | Direction | Purpose |
|---|---|---|
| `/robot/command` | App → Robot | `{"mode": "ATTENDANCE", "timestamp": 1730000000}` |
| `/robot/manual_control` | App → Robot | `{"action": "forward\|stop\|lift_up\|pan", "speed": 0.6, "angle": 30}` |
| `/robot/config` | App → Robot | Runtime motor speed & head-lift timing overrides |
| `/robot/syllabus` | App → Robot | `{"title": "EE301", "content": "..."}` |
| `/robot/status` | Robot → App | Live heartbeat, active state, motor/head/servo state |
| `/robot/attendance/{date}` | Robot → App | Daily attendance JSON records |
| `/robot/alerts` | Robot → App | Exam proctor malpractice alerts & snapshot filenames |
| `/robot/logs` | Robot → App | Timestamped operational logs |
