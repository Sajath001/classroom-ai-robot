"""
Optional Hardware Sensors for Raspberry Pi 5 (with clean SIMULATION_MODE support):
  1. BatteryMonitor: Reads 12V battery voltage via I2C INA219 (0x40) on Pi 5,
     computes battery percentage, and flags low battery (<= 20%).
  2. UltrasonicSensor: Reads front HC-SR04 distance via `gpiozero.DistanceSensor`
     + `lgpio` pin factory on Pi 5 to back up camera obstacle avoidance in dark rooms.
"""

from __future__ import annotations

import logging
from typing import Any, Dict, Optional

import config

logger = logging.getLogger("robot.sensors")


class BatteryMonitor:
    """12V battery voltage & percentage monitor (INA219 I2C on Pi 5 or mock in simulation)."""

    def __init__(self, simulation_mode: Optional[bool] = None) -> None:
        self.simulation_mode = (
            config.SIMULATION_MODE if simulation_mode is None else simulation_mode
        )
        self._bus: Any = None
        self._address: int = 0x40
        self._sim_voltage: float = 12.4

        if not self.simulation_mode and config.BATTERY_MONITOR_ENABLED:
            try:
                import smbus2  # type: ignore[import-not-found]

                self._bus = smbus2.SMBus(1)
                # Probe INA219 bus voltage register (0x02)
                self._bus.read_word_data(self._address, 0x02)
                logger.info("BatteryMonitor: INA219 detected on I2C bus 1 (0x40).")
            except Exception as exc:
                self._bus = None
                logger.info(
                    "BatteryMonitor: INA219 not attached (%s); battery telemetry disabled.",
                    exc,
                )

    @staticmethod
    def voltage_to_pct(voltage: float) -> float:
        lo = config.BATTERY_MIN_VOLTAGE
        hi = config.BATTERY_MAX_VOLTAGE
        if hi <= lo:
            return 100.0
        pct = ((voltage - lo) / (hi - lo)) * 100.0
        return round(max(0.0, min(100.0, pct)), 1)

    def read(self) -> Dict[str, Any]:
        if self.simulation_mode:
            v = round(self._sim_voltage, 2)
            pct = self.voltage_to_pct(v)
            return {
                "available": True,
                "voltage": v,
                "battery_pct": pct,
                "low_battery": pct <= config.BATTERY_LOW_PCT,
            }

        if self._bus is None:
            return {
                "available": False,
                "voltage": None,
                "battery_pct": None,
                "low_battery": False,
            }

        try:
            raw = self._bus.read_word_data(self._address, 0x02)
            # INA219 returns big-endian word; bits [15:3] * 4mV = bus voltage
            swapped = ((raw & 0xFF) << 8) | (raw >> 8)
            voltage = round(((swapped >> 3) * 4.0) / 1000.0, 2)
            pct = self.voltage_to_pct(voltage)
            return {
                "available": True,
                "voltage": voltage,
                "battery_pct": pct,
                "low_battery": pct <= config.BATTERY_LOW_PCT,
            }
        except Exception as exc:
            logger.debug("BatteryMonitor read error: %s", exc)
            return {
                "available": False,
                "voltage": None,
                "battery_pct": None,
                "low_battery": False,
            }

    def close(self) -> None:
        if self._bus is not None:
            try:
                self._bus.close()
            except Exception:
                pass
            self._bus = None


class UltrasonicSensor:
    """Front HC-SR04 ultrasonic distance sensor (Pi 5 gpiozero + lgpio compatible)."""

    def __init__(self, simulation_mode: Optional[bool] = None) -> None:
        self.simulation_mode = (
            config.SIMULATION_MODE if simulation_mode is None else simulation_mode
        )
        self._sensor: Any = None
        self._sim_distance_cm: Optional[float] = None

        if not self.simulation_mode and config.ULTRASONIC_ENABLED:
            try:
                from gpiozero import DistanceSensor
                from gpiozero.pins.lgpio import LGPIOFactory

                self._sensor = DistanceSensor(
                    echo=config.PINS.ULTRASONIC_ECHO,
                    trigger=config.PINS.ULTRASONIC_TRIG,
                    max_distance=3.0,
                    pin_factory=LGPIOFactory(),
                )
                logger.info(
                    "UltrasonicSensor: HC-SR04 active (TRIG=GPIO%d, ECHO=GPIO%d).",
                    config.PINS.ULTRASONIC_TRIG,
                    config.PINS.ULTRASONIC_ECHO,
                )
            except Exception as exc:
                self._sensor = None
                logger.warning("UltrasonicSensor init skipped: %s", exc)

    def read_distance_cm(self) -> Optional[float]:
        """Return distance in centimeters, or None if unavailable."""
        if self.simulation_mode:
            return self._sim_distance_cm
        if self._sensor is None:
            return None
        try:
            return round(float(self._sensor.distance) * 100.0, 1)
        except Exception:
            return None

    def is_obstacle_close(self, threshold_cm: Optional[float] = None) -> bool:
        dist = self.read_distance_cm()
        if dist is None:
            return False
        limit = config.ULTRASONIC_STOP_CM if threshold_cm is None else threshold_cm
        return dist <= limit

    def close(self) -> None:
        if self._sensor is not None:
            try:
                self._sensor.close()
            except Exception:
                pass
            self._sensor = None
