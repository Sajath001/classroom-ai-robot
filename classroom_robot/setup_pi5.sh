#!/usr/bin/env bash
# =============================================================================
# Raspberry Pi 5 (64-bit Bookworm / Trixie) Deployment Setup Script
# Installs RP1-compatible GPIO (lgpio + gpiozero), Pi Camera Module 3
# (picamera2 + libcamera), audio drivers, and Python dependencies.
# =============================================================================
set -euo pipefail

echo "============================================================"
echo " Autonomous 5-in-1 Classroom Robot - Raspberry Pi 5 Setup"
echo "============================================================"

if [[ "$(uname -m)" != "aarch64" ]]; then
    echo "[WARN] This script is intended for 64-bit Raspberry Pi OS (aarch64)."
fi

echo "[1/5] Updating apt package index..."
sudo apt-get update

echo "[2/5] Installing Pi 5 GPIO (lgpio/gpiozero), Camera Module 3 (picamera2), and Audio OS packages..."
sudo apt-get install -y \
    python3-pip \
    python3-venv \
    python3-dev \
    python3-lgpio \
    python3-gpiozero \
    python3-picamera2 \
    python3-libcamera \
    python3-opencv \
    libcap-dev \
    portaudio19-dev \
    python3-pyaudio \
    espeak-ng \
    flac \
    ffmpeg \
    libopenblas-dev \
    libatlas-base-dev \
    swig

echo "[3/5] Creating Python virtual environment with --system-site-packages..."
# --system-site-packages is REQUIRED on Pi 5 so picamera2, libcamera, and lgpio work inside venv
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

if [[ ! -d ".venv" ]]; then
    python3 -m venv --system-site-packages .venv
fi

source .venv/bin/activate
pip install --upgrade pip wheel setuptools

echo "[4/5] Installing Python dependencies..."
pip install -r requirements.txt
pip install gpiozero lgpio

echo "[5/5] Verifying Pi 5 hardware bindings..."
python3 - <<'PY'
try:
    from gpiozero.pins.lgpio import LGPIOFactory
    print("[OK] gpiozero + lgpio pin factory available (Pi 5 RP1 compatible)")
except Exception as e:
    print(f"[FAIL] lgpio check failed: {e}")

try:
    from picamera2 import Picamera2
    print("[OK] picamera2 available (Camera Module 3 compatible)")
except Exception as e:
    print(f"[FAIL] picamera2 check failed: {e}")
PY

echo ""
echo "Setup complete!"
echo "Next steps:"
echo "  1. Copy .env.example to .env and set SIMULATION_MODE=false and GEMINI_API_KEY."
echo "  2. Test once: source .venv/bin/activate && python3 main.py --self-test"
echo "  3. Enable auto-start on boot (one-time): chmod +x install_autostart.sh && ./install_autostart.sh"
