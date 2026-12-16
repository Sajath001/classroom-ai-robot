# Autonomous 5-in-1 Classroom & Lab AI Robot (Raspberry Pi 5 + Android + 3D MuJoCo)

Complete full-stack robotics project featuring Raspberry Pi 5 autonomous software, a Kotlin + Jetpack Compose Android controller app, and articulated, PBR-textured 3D MuJoCo robot models.

---

## Repository Structure

| Folder | Description |
|---|---|
| `classroom_robot/` | **Raspberry Pi 5 & PC Simulation Python Software** — 5 autonomous modes (Bilingual Tamil/English Tutor with Gemini 2.5 Flash + Search research, 180° Face-Recognition Attendance, Lab Assistant Delivery, Vision Circuit Debugger, Exam Hall Proctor), Pi 5 `gpiozero` + `lgpio` HAL, `picamera2`, `edge-tts`, and Firebase RTDB cloud sync. |
| `robot_android_app/` | **Android Companion App (Kotlin + Jetpack Compose)** — Teacher/Student roles, Offline Demo Mode, live Firebase RTDB sync, hold-to-drive D-pad (with 3s safety watchdog), head-lift & 180° pan controls, Tamil/English language & voice selector, attendance CSV export, and exam/circuit snapshot viewer. |
| `classroom_robot_3d/classroom_robot_v2/` | **Primary 3.5 ft (105 cm) 3D MuJoCo Robot Model** — Articulated 3-tier white PVC & dark charcoal robot matching the chassis blueprint (`model.xml`, `.obj` meshes, `1024×1024` Cycles PBR maps, verified across all 10 MuJoCo physics audit scenarios). |
| `classroom_robot_3d/classroom_robot/` | **Alternate Dark Slate 3D MuJoCo Robot Model** — Differential-drive concept with open top lab delivery tray. |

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

### 3. 3D MuJoCo Model (`classroom_robot_3d/classroom_robot_v2/`)
Load `classroom_robot_3d/classroom_robot_v2/model.xml` in MuJoCo (`>= 4.0.1`) or MuJoCo Studio (`python -m mujoco.studio`) to drive the wheels, slide the telescoping neck mast (`head_lift_act`), and pan the head (`head_pan_act`).
