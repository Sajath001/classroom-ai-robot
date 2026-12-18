# Autonomous 5-in-1 Classroom & Lab AI Robot (Raspberry Pi 5)

Modular Python robotics project for an autonomous wheeled classroom & lab assistant robot running on **Raspberry Pi 5** (with PC `SIMULATION_MODE` testing) and synced via **Firebase Realtime Database**.

---

## Repository Structure

| Path | Description |
|---|---|
| `classroom_robot/` | **Raspberry Pi 5 & PC Simulation Python Software** — 5 autonomous modes (Bilingual Tamil/English Tutor with Gemini 2.5 Flash + Search research, 180° Face-Recognition Attendance, Lab Assistant Delivery, Vision Circuit Debugger, Exam Hall Proctor), Pi 5 `gpiozero` + `lgpio` HAL, `picamera2`, `edge-tts`, camera-based obstacle avoidance, and Firebase RTDB cloud sync. |
| `firebase.json`, `.firebaserc`, `database.rules.json` | **Firebase Realtime Database Configuration & Rules** — RTDB rules for `/robot` telemetry, commands, bookings, and live camera frames (`classroom-ai-robot-saj01`). |

---

## Quickstart (Raspberry Pi 5)

```bash
git clone https://github.com/Sajath001/classroom-ai-robot.git ~/classroom-ai-robot
cd ~/classroom-ai-robot/classroom_robot
chmod +x setup_pi5.sh
./setup_pi5.sh
cp .env.example .env
# Edit .env: set SIMULATION_MODE=false, GEMINI_API_KEY, and FIREBASE_URL
source .venv/bin/activate
python3 main.py --self-test
```
