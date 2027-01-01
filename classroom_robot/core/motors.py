"""
High-level Motion & Actuator Controller:
  1. Differential DC Drive Motors (Software PWM + Soft-Start Ramp + Dead-Man Watchdog)
  2. Timed DC Head-Lift Motor (safe UP / DOWN persistent state tracking)
  3. 180-degree Pan Servo Motor (smooth micro-stepped interpolation & sweeping)
"""

from __future__ import annotations

import json
import logging
import threading
import time
from typing import Callable, Iterator, Optional

import config
from core.hardware_hal import HardwareHAL, MotorDevice, ServoDevice

logger = logging.getLogger("robot.motors")


class MotorController:
    """Thread-safe motion controller for drive base, head lift, and pan servo."""

    def __init__(self, hal: HardwareHAL) -> None:
        self._hal = hal
        self._lock = threading.RLock()
        self._estop_event = threading.Event()
        self._watchdog_timer: Optional[threading.Timer] = None

        self.left_motor: MotorDevice = hal.create_dc_motor(
            name="left_drive",
            forward_pin=config.PINS.LEFT_MOTOR_FORWARD,
            backward_pin=config.PINS.LEFT_MOTOR_BACKWARD,
            enable_pin=config.PINS.LEFT_MOTOR_ENABLE,
            inverted=config.MOTION.invert_left_motor,
        )
        self.right_motor: MotorDevice = hal.create_dc_motor(
            name="right_drive",
            forward_pin=config.PINS.RIGHT_MOTOR_FORWARD,
            backward_pin=config.PINS.RIGHT_MOTOR_BACKWARD,
            enable_pin=config.PINS.RIGHT_MOTOR_ENABLE,
            inverted=config.MOTION.invert_right_motor,
        )
        self.head_lift_motor: MotorDevice = hal.create_dc_motor(
            name="head_lift",
            forward_pin=config.PINS.HEAD_LIFT_UP,
            backward_pin=config.PINS.HEAD_LIFT_DOWN,
            enable_pin=config.PINS.HEAD_LIFT_ENABLE,
            inverted=config.MOTION.invert_head_lift,
        )
        self.pan_servo: ServoDevice = hal.create_angular_servo(
            name="pan_servo",
            pin=config.PINS.PAN_SERVO_PIN,
            min_angle=config.MOTION.servo_min_angle,
            max_angle=config.MOTION.servo_max_angle,
            min_pulse_width=config.MOTION.servo_min_pulse_width,
            max_pulse_width=config.MOTION.servo_max_pulse_width,
            initial_angle=0.0,
        )
        self.chin_servo: ServoDevice = hal.create_angular_servo(
            name="chin_servo",
            pin=config.PINS.CHIN_SERVO_PIN,
            min_angle=config.MOTION.chin_servo_min_angle,
            max_angle=config.MOTION.chin_servo_max_angle,
            min_pulse_width=config.MOTION.chin_servo_min_pulse_width,
            max_pulse_width=config.MOTION.chin_servo_max_pulse_width,
            initial_angle=config.MOTION.chin_center_angle,
        )

        self.head_state: str = self._load_head_state()
        self.current_pan_angle: float = 0.0
        self.current_chin_angle: float = config.MOTION.chin_center_angle
        self.chin_state: str = "CENTER"
        self.drive_direction: str = "STOPPED"
        self.active_drive_speed: float = 0.0
        self.left_pwm: float = 0.0
        self.right_pwm: float = 0.0
        self.is_sweeping: bool = False
        self.on_head_state_change: Optional[Callable[[str], None]] = None

    # -------------------------------------------------------------------------
    # Persistent Head State (survives Pi reboot)
    # -------------------------------------------------------------------------
    @staticmethod
    def _load_head_state() -> str:
        try:
            if config.HEAD_STATE_FILE.exists():
                data = json.loads(config.HEAD_STATE_FILE.read_text(encoding="utf-8"))
                state = str(data.get("head_state", "DOWN"))
                if state in ("UP", "DOWN", "UNKNOWN"):
                    return state
        except Exception:
            pass
        return "DOWN"

    def set_head_state_from_cloud(self, state: str) -> None:
        """Restore persisted head state from Firebase (e.g. if head is already UP)."""
        clean = str(state).strip().upper()
        if clean in ("UP", "DOWN"):
            self._save_head_state(clean, notify_cloud=False)

    def _save_head_state(self, state: str, notify_cloud: bool = True) -> None:
        self.head_state = state
        try:
            config.HEAD_STATE_FILE.write_text(
                json.dumps({"head_state": state, "updated_at": time.time()}, indent=2),
                encoding="utf-8",
            )
        except Exception:
            pass
        if notify_cloud and state in ("UP", "DOWN") and self.on_head_state_change is not None:
            try:
                self.on_head_state_change(state)
            except Exception:
                pass

    # -------------------------------------------------------------------------
    # Safety, Watchdog & Emergency Stop
    # -------------------------------------------------------------------------
    def _arm_watchdog(self, timeout_sec: Optional[float]) -> None:
        """Auto-stop drive motors if a manual command is not refreshed in time."""
        self._cancel_watchdog()
        if timeout_sec is None or timeout_sec <= 0:
            return
        timer = threading.Timer(timeout_sec, self._on_watchdog_timeout)
        timer.daemon = True
        timer.start()
        self._watchdog_timer = timer

    def _cancel_watchdog(self) -> None:
        if self._watchdog_timer is not None:
            self._watchdog_timer.cancel()
            self._watchdog_timer = None

    def _on_watchdog_timeout(self) -> None:
        logger.warning("Drive watchdog timeout reached — auto-stopping DC drive motors.")
        self.stop_drive()

    def emergency_stop(self) -> None:
        """Immediately halt all motors and set the emergency stop latch."""
        self._estop_event.set()
        self._cancel_watchdog()
        with self._lock:
            self.left_motor.stop()
            self.right_motor.stop()
            self.head_lift_motor.stop()
            self.drive_direction = "STOPPED"
            self.active_drive_speed = 0.0
            self.left_pwm = 0.0
            self.right_pwm = 0.0
            self.is_sweeping = False
        logger.warning("EMERGENCY STOP triggered — all motors halted.")

    def clear_emergency_stop(self) -> None:
        self._estop_event.clear()
        logger.info("Emergency stop cleared.")

    @property
    def is_estop_active(self) -> bool:
        return self._estop_event.is_set()

    def _interruptible_sleep(
        self, duration: float, stop_event: Optional[threading.Event] = None
    ) -> bool:
        """Sleep in short slices so emergency stop or mode cancel halts immediately."""
        deadline = time.monotonic() + max(0.0, duration)
        while time.monotonic() < deadline:
            if self._estop_event.is_set() or (stop_event and stop_event.is_set()):
                return False
            time.sleep(min(0.04, max(0.0, deadline - time.monotonic())))
        return True

    # -------------------------------------------------------------------------
    # DC Drive Controls (Software PWM + Soft-Start Acceleration Ramp)
    # -------------------------------------------------------------------------
    @staticmethod
    def _clamp_speed(speed: float) -> float:
        return max(0.0, min(1.0, float(speed)))

    def _apply_drive_ramped(
        self,
        left_dir: int,
        right_dir: int,
        target_speed: float,
        use_ramp: bool = True,
        watchdog_sec: Optional[float] = None,
    ) -> None:
        """Soft-start DC motors to prevent Pi 5 power supply current spikes."""
        if self._estop_event.is_set():
            return
        spd = self._clamp_speed(target_speed)
        steps = max(1, config.MOTION.ramp_steps) if (use_ramp and spd > 0.25) else 1
        step_delay = config.MOTION.ramp_duration_sec / steps if steps > 1 else 0.0

        with self._lock:
            if left_dir > 0 and right_dir > 0:
                self.drive_direction = "FORWARD"
            elif left_dir < 0 and right_dir < 0:
                self.drive_direction = "BACKWARD"
            elif left_dir < 0 and right_dir > 0:
                self.drive_direction = "LEFT"
            elif left_dir > 0 and right_dir < 0:
                self.drive_direction = "RIGHT"
            else:
                self.drive_direction = "STOPPED"
            self.active_drive_speed = spd if self.drive_direction != "STOPPED" else 0.0

            for i in range(1, steps + 1):
                if self._estop_event.is_set():
                    self.left_motor.stop()
                    self.right_motor.stop()
                    self.drive_direction = "STOPPED"
                    self.active_drive_speed = 0.0
                    self.left_pwm = 0.0
                    self.right_pwm = 0.0
                    return
                frac_spd = spd * (i / steps)
                if left_dir > 0:
                    self.left_motor.forward(frac_spd)
                    self.left_pwm = frac_spd
                elif left_dir < 0:
                    self.left_motor.backward(frac_spd)
                    self.left_pwm = -frac_spd
                else:
                    self.left_motor.stop()
                    self.left_pwm = 0.0

                if right_dir > 0:
                    self.right_motor.forward(frac_spd)
                    self.right_pwm = frac_spd
                elif right_dir < 0:
                    self.right_motor.backward(frac_spd)
                    self.right_pwm = -frac_spd
                else:
                    self.right_motor.stop()
                    self.right_pwm = 0.0

                if step_delay > 0 and i < steps:
                    time.sleep(step_delay)

            self._arm_watchdog(watchdog_sec)

    def forward(
        self, speed: Optional[float] = None, watchdog_sec: Optional[float] = None
    ) -> None:
        spd = config.MOTION.default_drive_speed if speed is None else speed
        self._apply_drive_ramped(+1, +1, spd, watchdog_sec=watchdog_sec)

    def backward(
        self, speed: Optional[float] = None, watchdog_sec: Optional[float] = None
    ) -> None:
        spd = config.MOTION.default_drive_speed if speed is None else speed
        self._apply_drive_ramped(-1, -1, spd, watchdog_sec=watchdog_sec)

    def turn_left(
        self, speed: Optional[float] = None, watchdog_sec: Optional[float] = None
    ) -> None:
        spd = config.MOTION.turn_speed if speed is None else speed
        self._apply_drive_ramped(-1, +1, spd, watchdog_sec=watchdog_sec)

    def turn_right(
        self, speed: Optional[float] = None, watchdog_sec: Optional[float] = None
    ) -> None:
        spd = config.MOTION.turn_speed if speed is None else speed
        self._apply_drive_ramped(+1, -1, spd, watchdog_sec=watchdog_sec)

    def stop_drive(self) -> None:
        self._cancel_watchdog()
        with self._lock:
            self.left_motor.stop()
            self.right_motor.stop()
            self.drive_direction = "STOPPED"
            self.active_drive_speed = 0.0
            self.left_pwm = 0.0
            self.right_pwm = 0.0

    def drive_for_duration(
        self,
        direction: str,
        duration_sec: float,
        speed: Optional[float] = None,
        stop_event: Optional[threading.Event] = None,
    ) -> bool:
        """Execute a timed drive maneuver and stop cleanly afterward."""
        direction = direction.lower()
        action_map: dict[str, Callable[..., None]] = {
            "forward": self.forward,
            "backward": self.backward,
            "left": self.turn_left,
            "right": self.turn_right,
        }
        fn = action_map.get(direction)
        if fn is None:
            raise ValueError(f"Unknown drive direction: {direction}")

        fn(speed=speed, watchdog_sec=None)
        completed = self._interruptible_sleep(duration_sec, stop_event=stop_event)
        self.stop_drive()
        return completed

    # -------------------------------------------------------------------------
    # Timed DC Head-Lift Motor
    # -------------------------------------------------------------------------
    def lift_head_up(
        self,
        duration_sec: Optional[float] = None,
        force: bool = False,
        stop_event: Optional[threading.Event] = None,
    ) -> bool:
        """Raise the robot head using the timed DC lift motor."""
        if self._estop_event.is_set():
            return False
        if self.head_state == "UP" and not force:
            logger.info("Head is already UP; skipping lift.")
            return True

        dur = config.MOTION.head_lift_up_sec if duration_sec is None else duration_sec
        logger.info("Lifting head UP for %.2fs (PWM=%.2f)...", dur, config.MOTION.head_lift_speed)
        with self._lock:
            self._save_head_state("MOVING")
            self.head_lift_motor.forward(config.MOTION.head_lift_speed)

        completed = self._interruptible_sleep(dur, stop_event=stop_event)
        with self._lock:
            self.head_lift_motor.stop()
            self._save_head_state("UP" if completed else "UNKNOWN")
        return completed

    def lower_head_down(
        self,
        duration_sec: Optional[float] = None,
        force: bool = False,
        stop_event: Optional[threading.Event] = None,
    ) -> bool:
        """Lower the robot head using the timed DC lift motor."""
        if self._estop_event.is_set():
            return False
        if self.head_state == "DOWN" and not force:
            logger.info("Head is already DOWN; skipping lower.")
            return True

        dur = config.MOTION.head_lift_down_sec if duration_sec is None else duration_sec
        logger.info("Lowering head DOWN for %.2fs (PWM=%.2f)...", dur, config.MOTION.head_lift_speed)
        with self._lock:
            self._save_head_state("MOVING")
            self.head_lift_motor.backward(config.MOTION.head_lift_speed)

        completed = self._interruptible_sleep(dur, stop_event=stop_event)
        with self._lock:
            self.head_lift_motor.stop()
            self._save_head_state("DOWN" if completed else "UNKNOWN")
        return completed

    # -------------------------------------------------------------------------
    # 180-Degree Pan Servo (Smooth Micro-Stepped Interpolation)
    # -------------------------------------------------------------------------
    def pan_to(
        self,
        angle: float,
        settle_sec: Optional[float] = None,
        smooth: bool = True,
        stop_event: Optional[threading.Event] = None,
    ) -> bool:
        """Smoothly move pan servo to target angle in [-90, +90] degrees."""
        if self._estop_event.is_set():
            return False
        target = max(
            config.MOTION.servo_min_angle,
            min(config.MOTION.servo_max_angle, float(angle)),
        )

        with self._lock:
            start = self.current_pan_angle
            delta = target - start
            step_size = max(1.0, config.MOTION.servo_smooth_step_deg)

            if smooth and abs(delta) > step_size:
                num_steps = int(abs(delta) / step_size)
                for i in range(1, num_steps + 1):
                    if self._estop_event.is_set() or (stop_event and stop_event.is_set()):
                        return False
                    inter = start + delta * (i / num_steps)
                    self.pan_servo.angle = inter
                    self.current_pan_angle = inter
                    time.sleep(config.MOTION.servo_smooth_delay_sec)

            self.pan_servo.angle = target
            self.current_pan_angle = target
            logger.info("Pan servo positioned at %+.1f°", target)

        wait = config.MOTION.servo_settle_sec if settle_sec is None else settle_sec
        return self._interruptible_sleep(wait, stop_event=stop_event)

    def center_head(self, stop_event: Optional[threading.Event] = None) -> bool:
        return self.pan_to(0.0, settle_sec=0.35, smooth=True, stop_event=stop_event)

    def sweep_180(
        self,
        step_deg: Optional[int] = None,
        settle_sec: Optional[float] = None,
        return_to_center: bool = True,
        stop_event: Optional[threading.Event] = None,
    ) -> Iterator[float]:
        """Yield each angle across a full 180° sweep (-90° to +90°) after settling."""
        step = max(5, int(config.MOTION.servo_step_deg if step_deg is None else step_deg))
        start = int(config.MOTION.servo_min_angle)
        end = int(config.MOTION.servo_max_angle)
        angles = list(range(start, end + 1, step))
        if angles[-1] != end:
            angles.append(end)

        self.is_sweeping = True
        try:
            for angle in angles:
                if self._estop_event.is_set() or (stop_event and stop_event.is_set()):
                    break
                if self.pan_to(float(angle), settle_sec=settle_sec, smooth=True, stop_event=stop_event):
                    yield float(angle)

            if return_to_center and not self._estop_event.is_set():
                self.center_head(stop_event=stop_event)
        finally:
            self.is_sweeping = False

    # -------------------------------------------------------------------------
    # Chin / Tilt Servo (Chin Up / Chin Down / Center)
    # -------------------------------------------------------------------------
    def chin_to(
        self,
        angle: float,
        settle_sec: Optional[float] = None,
        smooth: bool = True,
        stop_event: Optional[threading.Event] = None,
    ) -> bool:
        """Smoothly tilt the chin servo to `angle` within [chin_min, chin_max] degrees."""
        if self._estop_event.is_set():
            return False
        target = max(
            config.MOTION.chin_servo_min_angle,
            min(config.MOTION.chin_servo_max_angle, float(angle)),
        )

        with self._lock:
            start = self.current_chin_angle
            delta = target - start
            step_size = max(1.0, config.MOTION.servo_smooth_step_deg)

            if smooth and abs(delta) > step_size:
                num_steps = int(abs(delta) / step_size)
                for i in range(1, num_steps + 1):
                    if self._estop_event.is_set() or (stop_event and stop_event.is_set()):
                        return False
                    inter = start + delta * (i / num_steps)
                    self.chin_servo.angle = inter
                    self.current_chin_angle = inter
                    time.sleep(config.MOTION.servo_smooth_delay_sec)

            self.chin_servo.angle = target
            self.current_chin_angle = target
            if target > 5.0:
                self.chin_state = "UP"
            elif target < -5.0:
                self.chin_state = "DOWN"
            else:
                self.chin_state = "CENTER"
            logger.info("Chin servo positioned at %+.1f° (%s)", target, self.chin_state)

        wait = 0.30 if settle_sec is None else settle_sec
        return self._interruptible_sleep(wait, stop_event=stop_event)

    def chin_up(
        self,
        angle: Optional[float] = None,
        stop_event: Optional[threading.Event] = None,
    ) -> bool:
        """Tilt robot chin UP."""
        target = config.MOTION.chin_up_angle if angle is None else abs(float(angle))
        return self.chin_to(target, stop_event=stop_event)

    def chin_down(
        self,
        angle: Optional[float] = None,
        stop_event: Optional[threading.Event] = None,
    ) -> bool:
        """Tilt robot chin DOWN."""
        target = config.MOTION.chin_down_angle if angle is None else -abs(float(angle))
        return self.chin_to(target, stop_event=stop_event)

    def center_chin(self, stop_event: Optional[threading.Event] = None) -> bool:
        """Return robot chin servo to neutral level (0°)."""
        return self.chin_to(config.MOTION.chin_center_angle, stop_event=stop_event)

    # -------------------------------------------------------------------------
    # Telemetry & Cleanup
    # -------------------------------------------------------------------------
    def get_status(self) -> dict[str, object]:
        return {
            "drive_direction": self.drive_direction,
            "active_drive_speed": round(self.active_drive_speed, 2),
            "left_pwm": round(self.left_pwm, 2),
            "right_pwm": round(self.right_pwm, 2),
            "pan_angle_deg": round(self.current_pan_angle, 1),
            "chin_angle_deg": round(self.current_chin_angle, 1),
            "chin_state": self.chin_state,
            "is_sweeping": self.is_sweeping,
            "estop_active": self._estop_event.is_set(),
            "drive_speed": round(config.MOTION.default_drive_speed, 2),
            "devices": self._hal.get_device_states(),
        }

    def close(self) -> None:
        logger.info("Shutting down MotorController and releasing GPIO pins...")
        self._cancel_watchdog()
        with self._lock:
            self.left_motor.close()
            self.right_motor.close()
            self.head_lift_motor.close()
            self.pan_servo.close()
            self.chin_servo.close()
