"""
Hardware Abstraction Layer (HAL) for Raspberry Pi 5 & PC Simulation.

- When `config.SIMULATION_MODE` is True:
    Returns mock motor & servo objects that log timestamped hardware actions
    and expose live pin/state telemetry without requiring GPIO hardware.
- When `config.SIMULATION_MODE` is False:
    Configures `gpiozero` with the `LGPIOFactory` pin factory (required for
    Raspberry Pi 5's RP1 I/O controller; NEVER uses legacy `RPi.GPIO`).
"""

from __future__ import annotations

import logging
from datetime import datetime
from typing import Any, Dict, Optional, Protocol

import config

logger = logging.getLogger("robot.hal")


class MotorDevice(Protocol):
    """Unified interface satisfied by both SimulatedMotor and gpiozero.Motor."""

    def forward(self, speed: float = 1.0) -> None: ...
    def backward(self, speed: float = 1.0) -> None: ...
    def stop(self) -> None: ...
    def close(self) -> None: ...


class ServoDevice(Protocol):
    """Unified interface satisfied by both SimulatedAngularServo and gpiozero.AngularServo."""

    @property
    def angle(self) -> Optional[float]: ...
    @angle.setter
    def angle(self, value: Optional[float]) -> None: ...
    def detach(self) -> None: ...
    def close(self) -> None: ...


class SimulatedMotor:
    """Mock DC Motor with software PWM speed tracking & polarity inversion support."""

    def __init__(
        self,
        name: str,
        forward_pin: int,
        backward_pin: int,
        enable_pin: Optional[int] = None,
        inverted: bool = False,
    ) -> None:
        self.name = name
        self.forward_pin = forward_pin
        self.backward_pin = backward_pin
        self.enable_pin = enable_pin
        self.inverted = inverted
        self.value: float = 0.0
        self._closed = False
        self._log(
            f"Initialized (FWD=GPIO{forward_pin}, BWD=GPIO{backward_pin}, "
            f"EN={enable_pin}, inverted={inverted})"
        )

    def _log(self, msg: str) -> None:
        ts = datetime.now().strftime("%H:%M:%S.%f")[:-3]
        logger.info("[SIM-HAL %s] Motor<%s>: %s", ts, self.name, msg)

    def forward(self, speed: float = 1.0) -> None:
        speed = max(0.0, min(1.0, float(speed)))
        effective = -speed if self.inverted else speed
        if abs(self.value - effective) > 0.01:
            self.value = effective
            direction = "BACKWARD(inv)" if self.inverted else "FORWARD"
            self._log(f"{direction} at PWM duty={speed:.2f}")

    def backward(self, speed: float = 1.0) -> None:
        speed = max(0.0, min(1.0, float(speed)))
        effective = speed if self.inverted else -speed
        if abs(self.value - effective) > 0.01:
            self.value = effective
            direction = "FORWARD(inv)" if self.inverted else "BACKWARD"
            self._log(f"{direction} at PWM duty={speed:.2f}")

    def stop(self) -> None:
        if self.value != 0.0:
            self.value = 0.0
            self._log("STOP (PWM=0.00)")

    def close(self) -> None:
        if not self._closed:
            self.stop()
            self._closed = True
            self._log("CLOSED")


class SimulatedAngularServo:
    """Mock 180-degree Angular Servo for PC development."""

    def __init__(
        self,
        name: str,
        pin: int,
        min_angle: float = -90.0,
        max_angle: float = 90.0,
        initial_angle: float = 0.0,
    ) -> None:
        self.name = name
        self.pin = pin
        self.min_angle = min_angle
        self.max_angle = max_angle
        self._angle: Optional[float] = initial_angle
        self._closed = False
        self._log(
            f"Initialized (PIN=GPIO{pin}, range=[{min_angle}°, {max_angle}°], angle={initial_angle}°)"
        )

    def _log(self, msg: str) -> None:
        ts = datetime.now().strftime("%H:%M:%S.%f")[:-3]
        logger.debug("[SIM-HAL %s] Servo<%s>: %s", ts, self.name, msg)

    @property
    def angle(self) -> Optional[float]:
        return self._angle

    @angle.setter
    def angle(self, value: Optional[float]) -> None:
        if value is None:
            self._angle = None
            self._log("DETACHED (PWM signal off)")
            return
        clamped = max(self.min_angle, min(self.max_angle, float(value)))
        self._angle = clamped
        self._log(f"MOVE -> {clamped:+.1f}°")

    def detach(self) -> None:
        self.angle = None

    def close(self) -> None:
        if not self._closed:
            self.detach()
            self._closed = True
            self._log("CLOSED")


class HardwareHAL:
    """Factory that initializes Pi 5 lgpio pin factory or Simulation mocks."""

    def __init__(self, simulation_mode: Optional[bool] = None) -> None:
        self.simulation_mode = (
            config.SIMULATION_MODE if simulation_mode is None else simulation_mode
        )
        self._pin_factory: Any = None
        self._devices: Dict[str, Any] = {}
        self._setup_pin_factory()

    def _setup_pin_factory(self) -> None:
        if self.simulation_mode:
            logger.info("HardwareHAL active in SIMULATION_MODE (mock GPIO/PWM).")
            return

        try:
            from gpiozero import Device
            from gpiozero.pins.lgpio import LGPIOFactory

            self._pin_factory = LGPIOFactory()
            Device.pin_factory = self._pin_factory
            logger.info(
                "HardwareHAL active on Raspberry Pi 5 using gpiozero + LGPIOFactory (RP1)."
            )
        except Exception as exc:
            raise RuntimeError(
                "Failed to initialize Raspberry Pi 5 LGPIOFactory. "
                "Ensure `python3-lgpio` and `gpiozero` are installed (run setup_pi5.sh), "
                "or set SIMULATION_MODE=True for PC testing."
            ) from exc

    def create_dc_motor(
        self,
        name: str,
        forward_pin: int,
        backward_pin: int,
        enable_pin: Optional[int] = None,
        inverted: bool = False,
    ) -> MotorDevice:
        if self.simulation_mode:
            dev: Any = SimulatedMotor(
                name, forward_pin, backward_pin, enable_pin, inverted=inverted
            )
            self._devices[name] = dev
            return dev

        from gpiozero import Motor

        # Swap forward/backward pins cleanly in software if motor polarity is inverted
        fwd, bwd = (backward_pin, forward_pin) if inverted else (forward_pin, backward_pin)
        kwargs: dict[str, Any] = {
            "forward": fwd,
            "backward": bwd,
            "pwm": True,
            "pin_factory": self._pin_factory,
        }
        if enable_pin is not None:
            kwargs["enable"] = enable_pin

        logger.info(
            "Creating Pi 5 gpiozero.Motor<%s> (FWD=%s, BWD=%s, EN=%s, inverted=%s, pwm=True)",
            name,
            fwd,
            bwd,
            enable_pin,
            inverted,
        )
        dev = Motor(**kwargs)
        self._devices[name] = dev
        return dev

    def create_angular_servo(
        self,
        name: str,
        pin: int,
        min_angle: float = -90.0,
        max_angle: float = 90.0,
        min_pulse_width: float = 0.0005,
        max_pulse_width: float = 0.0025,
        initial_angle: float = 0.0,
    ) -> ServoDevice:
        if self.simulation_mode:
            dev: Any = SimulatedAngularServo(
                name=name,
                pin=pin,
                min_angle=min_angle,
                max_angle=max_angle,
                initial_angle=initial_angle,
            )
            self._devices[name] = dev
            return dev

        from gpiozero import AngularServo

        logger.info(
            "Creating Pi 5 gpiozero.AngularServo<%s> (PIN=%s, range=[%.1f, %.1f])",
            name,
            pin,
            min_angle,
            max_angle,
        )
        dev = AngularServo(
            pin=pin,
            initial_angle=initial_angle,
            min_angle=min_angle,
            max_angle=max_angle,
            min_pulse_width=min_pulse_width,
            max_pulse_width=max_pulse_width,
            pin_factory=self._pin_factory,
        )
        self._devices[name] = dev
        return dev

    def get_device_states(self) -> Dict[str, Any]:
        """Return live state snapshot of all registered actuators for telemetry."""
        states: Dict[str, Any] = {}
        for name, dev in self._devices.items():
            if hasattr(dev, "angle"):
                states[name] = {"type": "servo", "angle": dev.angle}
            elif hasattr(dev, "value"):
                states[name] = {"type": "motor", "pwm": round(float(dev.value), 3)}
        return states
