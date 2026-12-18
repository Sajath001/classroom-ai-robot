"""Autonomous operational modes for the 5-in-1 Classroom & Lab AI Robot."""

from __future__ import annotations

import logging
import threading
from abc import ABC, abstractmethod
from dataclasses import dataclass

from core.audio import AudioManager
from core.camera import CameraManager
from core.cloud_sync import CloudSyncManager
from core.gemini_client import GeminiClient
from core.motors import MotorController
from core.obstacle_avoidance import ObstacleAvoider


@dataclass
class RobotContext:
    """Shared subsystem container injected into every robot mode."""

    motors: MotorController
    camera: CameraManager
    audio: AudioManager
    cloud: CloudSyncManager
    gemini: GeminiClient
    navigator: ObstacleAvoider


class BaseMode(ABC):
    """Abstract base class for all autonomous robot modes."""

    NAME: str = "BASE"

    def __init__(self, ctx: RobotContext) -> None:
        self.ctx = ctx
        self.stop_event = threading.Event()
        self.logger = logging.getLogger(f"robot.mode.{self.NAME.lower()}")

    def stop(self) -> None:
        """Signal this mode to exit cleanly as soon as possible."""
        self.stop_event.set()
        self.ctx.motors.stop_drive()

    def reset(self) -> None:
        self.stop_event.clear()

    @abstractmethod
    def run(self) -> None:
        """Execute the mode's autonomous workflow until completion or stop_event."""
        raise NotImplementedError
