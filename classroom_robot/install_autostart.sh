#!/usr/bin/env bash
# =============================================================================
# One-Click Raspberry Pi 5 Auto-Start Installer (systemd)
# Makes the Classroom AI Robot start automatically every time Pi 5 powers ON.
# =============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RUN_USER="${SUDO_USER:-$USER}"
SERVICE_NAME="classroom-robot.service"
SERVICE_PATH="/etc/systemd/system/${SERVICE_NAME}"
PYTHON_BIN="${SCRIPT_DIR}/.venv/bin/python3"

if [[ ! -x "$PYTHON_BIN" ]]; then
    echo "[ERROR] Virtual environment not found at ${PYTHON_BIN}."
    echo "        Please run ./setup_pi5.sh first."
    exit 1
fi

echo "Installing ${SERVICE_NAME} for user '${RUN_USER}' in '${SCRIPT_DIR}'..."

sudo tee "$SERVICE_PATH" > /dev/null <<EOF
[Unit]
Description=Autonomous 5-in-1 Classroom & Lab AI Robot
After=network-online.target sound.target
Wants=network-online.target

[Service]
Type=simple
User=${RUN_USER}
WorkingDirectory=${SCRIPT_DIR}
Environment=PYTHONUNBUFFERED=1
ExecStart=${PYTHON_BIN} ${SCRIPT_DIR}/main.py --headless
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
EOF

sudo systemctl daemon-reload
sudo systemctl enable "${SERVICE_NAME}"
sudo systemctl restart "${SERVICE_NAME}"

echo ""
echo "============================================================"
echo " Auto-start enabled! The robot will now boot automatically"
echo " whenever you turn ON the Raspberry Pi 5."
echo "============================================================"
echo "Useful commands:"
echo "  Check status : sudo systemctl status ${SERVICE_NAME}"
echo "  Live logs    : journalctl -u ${SERVICE_NAME} -f"
echo "  Restart      : sudo systemctl restart ${SERVICE_NAME}"
echo "  Disable      : sudo systemctl disable --now ${SERVICE_NAME}"
