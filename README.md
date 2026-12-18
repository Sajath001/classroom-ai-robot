# Autonomous 5-in-1 Classroom & Lab AI Robot (Raspberry Pi 5 + Android)

Complete full-stack robotics project featuring Raspberry Pi 5 autonomous software and a Kotlin + Jetpack Compose Android controller app.

---

## Repository Structure

| Folder | Description |
|---|---|
| `classroom_robot/` | **Raspberry Pi 5 & PC Simulation Python Software** — 5 autonomous modes (Bilingual Tamil/English Tutor with Gemini 2.5 Flash + Search research, 180° Face-Recognition Attendance, Lab Assistant Delivery, Vision Circuit Debugger, Exam Hall Proctor), Pi 5 `gpiozero` + `lgpio` HAL, `picamera2`, `edge-tts`, and Firebase RTDB cloud sync. |
| `robot_android_app/` | **Android Companion App (Kotlin + Jetpack Compose)** — Teacher/Student roles, Offline Demo Mode, live Firebase RTDB sync, hold-to-drive D-pad (with 3s safety watchdog), head-lift & 180° pan controls, Tamil/English language & voice selector, attendance CSV export, and exam/circuit snapshot viewer. |

---

## Quickstart

### 1. Raspberry Pi 5 Robot (`classroom_robot/`)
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

### 2. Android App (`robot_android_app/`)
Open `robot_android_app/` in **Android Studio** and click **Run** (or build via Gradle `assembleDebug`). Choose **Launch in Demo Mode** to test immediately without Firebase.
