"""
Firebase Authentication for the Raspberry Pi 5 robot (REST, no extra SDK).

The robot signs in with its own dedicated Firebase Auth account (role = `robot` in `/users/<uid>`),
so Realtime Database Security Rules can allow it to publish telemetry while rejecting everyone else.

Tokens are short-lived (1 hour). `FirebaseRestAuth.get_token()` transparently refreshes them.
"""

from __future__ import annotations

import logging
import threading
import time
from typing import Optional

import requests

logger = logging.getLogger("robot.auth")

_SIGN_IN_URL = "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword"
_REFRESH_URL = "https://securetoken.googleapis.com/v1/token"


class FirebaseRestAuth:
    """Thread-safe Firebase email/password session with automatic refresh."""

    REFRESH_MARGIN_SEC = 300.0

    def __init__(self, api_key: str, email: str, password: str, timeout_sec: float = 10.0) -> None:
        self._api_key = api_key.strip()
        self._email = email.strip()
        self._password = password
        self._timeout = timeout_sec
        self._lock = threading.Lock()
        self._id_token: str = ""
        self._refresh_token: str = ""
        self._expires_at: float = 0.0
        self._next_retry_at: float = 0.0
        self.uid: str = ""

    @property
    def configured(self) -> bool:
        return bool(self._api_key and self._email and self._password)

    def _sign_in(self) -> bool:
        resp = requests.post(
            _SIGN_IN_URL,
            params={"key": self._api_key},
            json={"email": self._email, "password": self._password, "returnSecureToken": True},
            timeout=self._timeout,
        )
        if resp.status_code != 200:
            logger.error("Firebase robot sign-in failed (HTTP %s).", resp.status_code)
            return False
        data = resp.json()
        self._store(data["idToken"], data["refreshToken"], int(data.get("expiresIn", "3600")))
        self.uid = str(data.get("localId", ""))
        logger.info("Firebase robot account signed in (uid=%s).", self.uid)
        return True

    def _refresh(self) -> bool:
        resp = requests.post(
            _REFRESH_URL,
            params={"key": self._api_key},
            data={"grant_type": "refresh_token", "refresh_token": self._refresh_token},
            timeout=self._timeout,
        )
        if resp.status_code != 200:
            return False
        data = resp.json()
        self._store(data["id_token"], data["refresh_token"], int(data.get("expires_in", "3600")))
        return True

    def _store(self, id_token: str, refresh_token: str, expires_in: int) -> None:
        self._id_token = id_token
        self._refresh_token = refresh_token
        self._expires_at = time.monotonic() + max(60, expires_in)

    def get_token(self) -> str:
        """Return a valid ID token, or '' if sign-in is currently impossible."""
        if not self.configured:
            return ""
        with self._lock:
            now = time.monotonic()
            if self._id_token and now < self._expires_at - self.REFRESH_MARGIN_SEC:
                return self._id_token
            if now < self._next_retry_at:
                return self._id_token if now < self._expires_at else ""
            try:
                ok = bool(self._refresh_token) and self._refresh()
                if not ok:
                    ok = self._sign_in()
            except requests.RequestException as exc:
                logger.warning("Firebase auth network error: %s", exc)
                ok = False
            if not ok:
                self._next_retry_at = now + 15.0
                return self._id_token if now < self._expires_at else ""
            return self._id_token

    def invalidate(self) -> None:
        """Force a fresh sign-in on the next call (e.g. after HTTP 401)."""
        with self._lock:
            self._expires_at = 0.0
            self._next_retry_at = 0.0
