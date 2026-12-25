"""
Raspberry Pi 5 System Health Telemetry (CPU Temperature, CPU/RAM/Disk Usage, Wi-Fi Signal).

Works cleanly on:
  - Raspberry Pi 5 Linux (`/sys/class/thermal/thermal_zone0/temp`, `/proc/net/wireless`, `/proc/meminfo`)
  - Windows / PC `SIMULATION_MODE` (returns realistic simulated values without extra dependencies)
"""

from __future__ import annotations

import shutil
from pathlib import Path
from typing import Any, Dict, Optional

import config


def _read_pi_cpu_temp_c() -> Optional[float]:
    thermal = Path("/sys/class/thermal/thermal_zone0/temp")
    if thermal.exists():
        try:
            raw = thermal.read_text(encoding="utf-8").strip()
            return round(float(raw) / 1000.0, 1)
        except Exception:
            return None
    return None


def _read_pi_wifi_rssi() -> Optional[int]:
    wireless = Path("/proc/net/wireless")
    if wireless.exists():
        try:
            lines = wireless.read_text(encoding="utf-8").splitlines()
            for line in lines[2:]:
                parts = line.split()
                if len(parts) >= 4:
                    # Column 4 is signal level in dBm (e.g. "-52.")
                    return int(float(parts[3].rstrip(".")))
        except Exception:
            return None
    return None


def _rssi_to_pct(rssi_dbm: int) -> int:
    # Map [-90 dBm .. -40 dBm] -> [0% .. 100%]
    clamped = max(-90, min(-40, rssi_dbm))
    return int(round(((clamped + 90) / 50.0) * 100.0))


def _read_ram_pct() -> float:
    try:
        import psutil  # type: ignore[import-not-found]

        return round(float(psutil.virtual_memory().percent), 1)
    except Exception:
        pass

    meminfo = Path("/proc/meminfo")
    if meminfo.exists():
        try:
            vals: Dict[str, int] = {}
            for line in meminfo.read_text(encoding="utf-8").splitlines():
                if ":" in line:
                    k, v = line.split(":", 1)
                    vals[k.strip()] = int(v.strip().split()[0])
            total = vals.get("MemTotal", 0)
            avail = vals.get("MemAvailable", vals.get("MemFree", 0))
            if total > 0:
                return round(((total - avail) / total) * 100.0, 1)
        except Exception:
            pass
    return 35.0


def _read_cpu_pct() -> float:
    try:
        import psutil  # type: ignore[import-not-found]

        return round(float(psutil.cpu_percent(interval=None)), 1)
    except Exception:
        return 18.0


def get_system_health() -> Dict[str, Any]:
    """Return a JSON-serializable Pi 5 / host system health snapshot."""
    cpu_temp = _read_pi_cpu_temp_c()
    if cpu_temp is None:
        cpu_temp = 44.5 if config.SIMULATION_MODE else 0.0

    rssi = _read_pi_wifi_rssi()
    if rssi is None and config.SIMULATION_MODE:
        rssi = -48

    disk_pct = 0.0
    try:
        usage = shutil.disk_usage(str(config.BASE_DIR))
        if usage.total > 0:
            disk_pct = round((usage.used / usage.total) * 100.0, 1)
    except Exception:
        pass

    return {
        "cpu_temp_c": cpu_temp,
        "overheating": cpu_temp >= config.CPU_OVERHEAT_TEMP_C,
        "cpu_pct": _read_cpu_pct(),
        "ram_pct": _read_ram_pct(),
        "disk_pct": disk_pct,
        "wifi_rssi_dbm": rssi,
        "wifi_signal_pct": _rssi_to_pct(rssi) if rssi is not None else None,
    }
