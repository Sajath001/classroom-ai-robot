# Classroom AI Robot — Android App (Kotlin + Jetpack Compose)

Companion Android controller for the **Autonomous 5-in-1 Classroom & Lab AI Robot (Raspberry Pi 5)**.

## Features
- **Offline Demo Mode:** Test all screens, Tamil/English Q&A, hold-to-drive D-pad, attendance, circuit debugging, and exam alerts immediately without Firebase.
- **Live Firebase RTDB Mode:** Paste your `FIREBASE_URL` inside the app to control your Raspberry Pi 5 robot in real time.
- **Role-Based UI:** Switch between **Teacher / Lab Admin** (full control) and **Student Quick View** (syllabus & bilingual Q&A only).
- **Hold-to-Drive Safety Watchdog:** Sends 1s control heartbeats while pressed and stops immediately on release.
- **Bilingual Tamil + English Controls:** Switch between `Auto (தமிழ் + EN)`, `தமிழ் Only`, and `English Only`, select from all 8 Tamil neural voices, and toggle Gemini Web Research Grounding.
- **Attendance CSV Export & Base64 Snapshot Viewer:** Export daily attendance via Share sheet and inspect Circuit Debugger & Exam Proctor camera snapshots.

## How to Open & Run
1. Open `d:\Robot\robot_android_app` in **Android Studio**.
2. Wait for Gradle Sync, then click **Run (▶)** on an Emulator or physical Android phone.
3. Choose **Launch in Demo Mode** to test right away, or uncheck Demo Mode and enter your Firebase Realtime Database URL.
