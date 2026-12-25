# Autonomous 5-in-1 Classroom & Lab AI Robot (Raspberry Pi 5 + Android)

Production-ready full-stack robotics system featuring **Raspberry Pi 5** autonomous Python software, a **Play Store–hardened Kotlin + Jetpack Compose Android Controller App** (Light & Dark WCAG AA Material 3 UI, Admin & Staff only), and **RBAC-secured Firebase Realtime Database**.

---

## Repository Structure

| Path | Description |
|---|---|
| `classroom_robot/` | **Raspberry Pi 5 & PC Simulation Python Software** — 5 autonomous modes (Bilingual Tamil/English Tutor + Search research, Class-Wise 180° Attendance with 3-step Blink/Left/Right Face ID & rolling 1-month retention + monthly % summary, Lab Assistant Delivery, Vision Circuit Debugger, Exam Proctor), Pi 5 `gpiozero` + `lgpio` HAL, Pan + Chin servos, Pi 5 health/battery/ultrasonic sensors, Firebase Auth (`robot` role), replay protection, and one-click `install_autostart.sh`. |
| `robot_android_app/` | **Admin & Staff Android App (Kotlin + Jetpack Compose)** — WCAG AA Light & Dark Mode UI, Firebase Auth (Admin/Staff only), Keystore AES-256-GCM session encryption, live Pi 5 health/battery/camera HUD, D-pad/Head-Lift/Pan/Chin controls, 3-Step Face ID enrollment, monthly attendance % & CSV export, Admin Staff management & safe Pi 5 shutdown/reboot, R8-minified Play Store `.aab` build, and automated page + hacker tests. |
| `firebase/` & `database.rules.json` | **Firebase Security Rules Generator & 50-Check Live Penetration Test Suite** (`generate_rules.py`, `security_tests.py`). |

---

## Quickstart

### 1. Raspberry Pi 5 Robot (`classroom_robot/`)
```bash
git clone https://github.com/Sajath001/classroom-ai-robot.git ~/classroom-ai-robot
cd ~/classroom-ai-robot/classroom_robot
chmod +x setup_pi5.sh install_autostart.sh
./setup_pi5.sh
cp .env.example .env
# Edit .env: set SIMULATION_MODE=false, GEMINI_API_KEY, ROBOT_AUTH_EMAIL, ROBOT_AUTH_PASSWORD
./install_autostart.sh
```

### 2. Android App (`robot_android_app/`)
Open `robot_android_app/` in Android Studio or build with Gradle (`testDebugUnitTest assembleDebug assembleRelease bundleRelease`). See [PLAY_STORE_SECURITY_CHECKLIST.md](file:///d:/Robot/robot_android_app/PLAY_STORE_SECURITY_CHECKLIST.md) for Play Store signing and Data Safety steps.
