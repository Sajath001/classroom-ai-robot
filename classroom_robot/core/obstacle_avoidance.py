"""
Camera-Based Obstacle Detection & Detour Path-Finding Navigation.

Uses the forward camera (`CameraManager`) and 180° pan servo (`MotorController`)
to detect obstacles or people blocking the robot's path, back up safely, scan
left and right for a clear route, detour around the obstacle, and resume toward
the target.
"""

from __future__ import annotations

import logging
import threading
import time
from dataclasses import dataclass
from typing import Optional

import cv2
import numpy as np

import config
from core.audio import AudioManager
from core.camera import CameraManager
from core.cloud_sync import CloudSyncManager
from core.motors import MotorController

logger = logging.getLogger("robot.obstacle")


@dataclass(frozen=True)
class ObstacleScanResult:
    """Clearance analysis of a single camera frame across left/center/right bands."""

    blocked: bool
    reason: str
    left_clearance: float
    center_clearance: float
    right_clearance: float
    suggested_direction: str


class VisionObstacleDetector:
    """Lightweight OpenCV obstacle & person detector for Raspberry Pi 5 and PC sim."""

    _ANALYSIS_W = 320
    _ANALYSIS_H = 180

    def __init__(self) -> None:
        self._face_cascade = cv2.CascadeClassifier(
            cv2.data.haarcascades + "haarcascade_frontalface_default.xml"
        )

    def _score_band(self, edge_band: np.ndarray) -> tuple[float, float, float]:
        """Return `(edge_density, max_contour_frac, clearance_0_to_1)` for a ROI band."""
        h, w = edge_band.shape[:2]
        area = float(max(1, h * w))
        edge_density = float(cv2.countNonZero(edge_band)) / area

        contours, _ = cv2.findContours(
            edge_band, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE
        )
        max_contour_frac = 0.0
        for cnt in contours:
            _, _, cw, ch = cv2.boundingRect(cnt)
            frac = float(cw * ch) / area
            if frac > max_contour_frac:
                max_contour_frac = frac

        edge_score = 1.0 - min(
            1.0, edge_density / max(config.OBSTACLE.edge_density_threshold * 1.5, 1e-6)
        )
        contour_score = 1.0 - min(
            1.0,
            max_contour_frac / max(config.OBSTACLE.large_contour_area_frac * 1.5, 1e-6),
        )
        clearance = round(max(0.0, min(1.0, min(edge_score, contour_score))), 3)
        return edge_density, max_contour_frac, clearance

    def analyze_frame(self, frame_bgr: np.ndarray) -> ObstacleScanResult:
        """Analyze a BGR frame and return per-sector clearances and block status."""
        small = cv2.resize(frame_bgr, (self._ANALYSIS_W, self._ANALYSIS_H))
        gray = cv2.cvtColor(small, cv2.COLOR_BGR2GRAY)
        blurred = cv2.GaussianBlur(gray, (5, 5), 0)
        edges = cv2.Canny(blurred, 60, 150)

        y0 = max(0, min(self._ANALYSIS_H - 1, int(self._ANALYSIS_H * config.OBSTACLE.roi_top_frac)))
        y1 = max(y0 + 1, min(self._ANALYSIS_H, int(self._ANALYSIS_H * config.OBSTACLE.roi_bottom_frac)))
        roi_edges = edges[y0:y1, :]

        band_w = self._ANALYSIS_W // 3
        _, _, left_clr = self._score_band(roi_edges[:, :band_w])
        c_edge, c_cont, center_clr = self._score_band(roi_edges[:, band_w : 2 * band_w])
        _, _, right_clr = self._score_band(roi_edges[:, 2 * band_w :])

        blocked = False
        reason = "clear"

        # Check for a nearby person standing in the center path
        faces = self._face_cascade.detectMultiScale(
            gray, scaleFactor=1.15, minNeighbors=4, minSize=(28, 28)
        )
        for (fx, _fy, fw, _fh) in faces:
            cx = fx + fw / 2.0
            if (band_w * 0.75) <= cx <= (band_w * 2.25) and (
                fw / float(self._ANALYSIS_W)
            ) >= config.OBSTACLE.person_face_width_frac:
                blocked = True
                reason = "person_blocking_ahead"
                center_clr = min(center_clr, 0.2)
                break

        if not blocked:
            if c_edge >= config.OBSTACLE.edge_density_threshold:
                blocked = True
                reason = "obstacle_edges_ahead"
            elif c_cont >= config.OBSTACLE.large_contour_area_frac:
                blocked = True
                reason = "obstacle_object_ahead"

        suggested = "left" if left_clr >= right_clr else "right"
        return ObstacleScanResult(
            blocked=blocked,
            reason=reason,
            left_clearance=left_clr,
            center_clearance=center_clr,
            right_clearance=right_clr,
            suggested_direction=suggested,
        )


class ObstacleAvoider:
    """Closed-loop vision navigation: detect obstacle -> back up -> scan -> detour -> resume."""

    def __init__(
        self,
        motors: MotorController,
        camera: CameraManager,
        audio: AudioManager,
        cloud: CloudSyncManager,
        detector: Optional[VisionObstacleDetector] = None,
        ultrasonic: Any = None,
    ) -> None:
        self.motors = motors
        self.camera = camera
        self.audio = audio
        self.cloud = cloud
        self.detector = detector or VisionObstacleDetector()
        self.ultrasonic = ultrasonic

    def _is_interrupted(self, stop_event: Optional[threading.Event]) -> bool:
        return self.motors.is_estop_active or (
            stop_event is not None and stop_event.is_set()
        )

    def _sleep_slice(
        self, duration_sec: float, stop_event: Optional[threading.Event]
    ) -> bool:
        deadline = time.monotonic() + max(0.0, duration_sec)
        while time.monotonic() < deadline:
            if self._is_interrupted(stop_event):
                return False
            time.sleep(min(0.03, max(0.0, deadline - time.monotonic())))
        return True

    def _sidestep_forward(
        self,
        max_duration_sec: float,
        speed: float,
        stop_event: Optional[threading.Event],
    ) -> float:
        """Drive forward during a lateral detour while watching for new obstacles."""
        moved_sec = 0.0
        driving = False
        try:
            while moved_sec < max_duration_sec - 0.01:
                if self._is_interrupted(stop_event):
                    break
                scan = self.detector.analyze_frame(self.camera.capture_frame())
                if scan.blocked:
                    logger.info("Detour sidestep halted early (%s).", scan.reason)
                    break
                if not driving:
                    self.motors.forward(speed)
                    driving = True
                step = min(config.OBSTACLE.check_interval_sec, max_duration_sec - moved_sec)
                if not self._sleep_slice(step, stop_event):
                    break
                moved_sec += step
        finally:
            self.motors.stop_drive()
        return moved_sec

    def _scan_side_clearance(
        self, pan_angle_deg: float, stop_event: Optional[threading.Event]
    ) -> float:
        if not self.motors.pan_to(
            pan_angle_deg, settle_sec=0.35, smooth=True, stop_event=stop_event
        ):
            return 0.0
        scan = self.detector.analyze_frame(self.camera.capture_frame())
        return scan.center_clearance

    def _announce_obstacle(self) -> None:
        if config.AUDIO.language_mode.lower() == "tamil":
            self.audio.speak(
                "வழியில் தடை உள்ளது. பின்னால் நகர்ந்து மாற்று வழி தேடுகிறேன்.",
                language="ta",
            )
        else:
            self.audio.speak(
                "Obstacle detected ahead. Moving back to find a clear path.",
                language="en",
            )

    def navigate_to_target(
        self,
        target_duration_sec: float,
        speed: Optional[float] = None,
        stop_event: Optional[threading.Event] = None,
    ) -> bool:
        """Drive forward toward target for `target_duration_sec`, detouring around obstacles."""
        if target_duration_sec <= 0:
            return True
        drive_speed = (
            config.MOTION.default_drive_speed if speed is None else float(speed)
        )
        if not config.OBSTACLE.enabled:
            return self.motors.drive_for_duration(
                "forward", target_duration_sec, speed=drive_speed, stop_event=stop_event
            )

        if not self.motors.center_head(stop_event=stop_event):
            return False

        remaining_sec = float(target_duration_sec)
        detours_done = 0
        lateral_offset_sec = 0.0
        clear_streak_sec = 0.0
        driving_forward = False

        try:
            while remaining_sec > 0.01:
                if self._is_interrupted(stop_event):
                    return False

                scan = self.detector.analyze_frame(self.camera.capture_frame())

                if (
                    not scan.blocked
                    and self.ultrasonic is not None
                    and self.ultrasonic.is_obstacle_close()
                ):
                    dist_cm = self.ultrasonic.read_distance_cm() or 0.0
                    scan = ObstacleScanResult(
                        blocked=True,
                        reason=f"ultrasonic_obstacle_{dist_cm:.0f}cm",
                        left_clearance=scan.left_clearance,
                        center_clearance=0.1,
                        right_clearance=scan.right_clearance,
                        suggested_direction=scan.suggested_direction,
                    )

                if not scan.blocked:
                    if not driving_forward:
                        self.motors.forward(drive_speed)
                        driving_forward = True
                    step = min(config.OBSTACLE.check_interval_sec, remaining_sec)
                    if not self._sleep_slice(step, stop_event):
                        return False
                    remaining_sec -= step
                    clear_streak_sec += step

                    if (
                        config.OBSTACLE.recenter_after_pass
                        and abs(lateral_offset_sec) > 0.1
                        and clear_streak_sec >= 0.4
                    ):
                        self.motors.stop_drive()
                        driving_forward = False
                        recenter_dir = "left" if lateral_offset_sec > 0 else "right"
                        return_dir = "right" if recenter_dir == "left" else "left"
                        if not self.motors.drive_for_duration(
                            recenter_dir,
                            config.OBSTACLE.detour_turn_sec,
                            stop_event=stop_event,
                        ):
                            return False
                        moved = self._sidestep_forward(
                            abs(lateral_offset_sec), drive_speed, stop_event
                        )
                        if lateral_offset_sec > 0:
                            lateral_offset_sec = max(0.0, lateral_offset_sec - moved)
                        else:
                            lateral_offset_sec = min(0.0, lateral_offset_sec + moved)
                        if not self.motors.drive_for_duration(
                            return_dir,
                            config.OBSTACLE.detour_turn_sec,
                            stop_event=stop_event,
                        ):
                            return False
                    continue

                # Obstacle detected: stop immediately and execute backup + scan + detour
                self.motors.stop_drive()
                driving_forward = False
                clear_streak_sec = 0.0
                detours_done += 1

                if detours_done > config.OBSTACLE.max_detour_attempts:
                    msg = (
                        "Navigation blocked after max detour attempts "
                        f"({config.OBSTACLE.max_detour_attempts}); stopping safely."
                    )
                    logger.warning(msg)
                    self.cloud.upload_log("WARNING", "NAV", msg)
                    self.audio.speak(
                        "Path is completely blocked. Stopping safely.", priority=True
                    )
                    return False

                logger.warning(
                    "Obstacle detected (%s, center_clr=%.2f); detour attempt %d/%d.",
                    scan.reason,
                    scan.center_clearance,
                    detours_done,
                    config.OBSTACLE.max_detour_attempts,
                )
                self.cloud.upload_log(
                    "WARNING",
                    "NAV",
                    f"Obstacle '{scan.reason}' -> backing up & scanning (attempt {detours_done}).",
                )
                self._announce_obstacle()

                # 1. Move back safely and compensate remaining target travel time
                if not self.motors.drive_for_duration(
                    "backward",
                    config.OBSTACLE.backup_sec,
                    speed=config.OBSTACLE.backup_speed,
                    stop_event=stop_event,
                ):
                    return False
                remaining_sec += config.OBSTACLE.backup_sec * (
                    config.OBSTACLE.backup_speed / max(drive_speed, 0.1)
                )

                # 2. Scan left & right using the 180° pan servo
                left_score = self._scan_side_clearance(
                    -config.OBSTACLE.scan_pan_angle_deg, stop_event
                )
                right_score = self._scan_side_clearance(
                    config.OBSTACLE.scan_pan_angle_deg, stop_event
                )
                if not self.motors.center_head(stop_event=stop_event):
                    return False

                if max(left_score, right_score) < config.OBSTACLE.clear_score_threshold:
                    logger.warning(
                        "Both sides blocked (L=%.2f, R=%.2f); retrying backup/scan.",
                        left_score,
                        right_score,
                    )
                    continue

                # 3. Turn toward the clearer side, sidestep, then re-align toward target
                chosen_dir = "left" if left_score >= right_score else "right"
                opposite_dir = "right" if chosen_dir == "left" else "left"
                logger.info(
                    "Selected %s detour (L=%.2f, R=%.2f).",
                    chosen_dir,
                    left_score,
                    right_score,
                )

                if not self.motors.drive_for_duration(
                    chosen_dir, config.OBSTACLE.detour_turn_sec, stop_event=stop_event
                ):
                    return False
                moved = self._sidestep_forward(
                    config.OBSTACLE.detour_sidestep_sec, drive_speed, stop_event
                )
                lateral_offset_sec += moved if chosen_dir == "right" else -moved
                if not self.motors.drive_for_duration(
                    opposite_dir, config.OBSTACLE.detour_turn_sec, stop_event=stop_event
                ):
                    return False
        finally:
            self.motors.stop_drive()

        return remaining_sec <= 0.01
