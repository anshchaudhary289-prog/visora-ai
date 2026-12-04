"""
Pairing and device token store for Visora AI.

Manages pairing tokens (short-lived, one-time use) and device tokens
(long-lived, revocable) for secure Android-to-laptop communication.

All data is in-memory and lost on backend restart.
"""

import secrets
import threading
from datetime import datetime, timezone, timedelta
from typing import List, Optional, Dict


class PairingStore:
    """Thread-safe store for pairing tokens and device tokens."""

    def __init__(self, pairing_token_ttl_minutes: int = 10):
        self._pairing_tokens: Dict[str, Dict] = {}  # token -> {created_at, expires_at, used, device_id}
        self._device_tokens: Dict[str, Dict] = {}  # device_token -> {created_at, revoked, device_name}
        self._lock = threading.Lock()
        self._pairing_token_ttl = timedelta(minutes=pairing_token_ttl_minutes)
        self._next_device_id = 1

    # ---------------------------------------------------------------
    # Pairing token management
    # ---------------------------------------------------------------
    def generate_pairing_token(self, ttl_minutes: Optional[int] = None) -> str:
        """Generate a new pairing token. Returns the plaintext token."""
        ttl = timedelta(minutes=ttl_minutes or self._pairing_token_ttl.total_seconds() / 60)
        token = secrets.token_urlsafe(32)
        now = datetime.now(timezone.utc)
        with self._lock:
            self._pairing_tokens[token] = {
                "token": token,
                "created_at": now.isoformat(),
                "expires_at": (now + ttl).isoformat(),
                "used": False,
                "device_id": None,
            }
        return token

    def validate_pairing_token(self, token: str) -> Optional[Dict]:
        """Validate a pairing token. Returns token data if valid, None otherwise."""
        with self._lock:
            entry = self._pairing_tokens.get(token)
            if entry is None:
                return None
            if entry["used"]:
                return None
            expires_at = datetime.fromisoformat(entry["expires_at"])
            if datetime.now(timezone.utc) > expires_at:
                return None
            return entry

    def consume_pairing_token(self, token: str, device_id: int) -> bool:
        """Mark a pairing token as used and associate it with a device."""
        with self._lock:
            entry = self._pairing_tokens.get(token)
            if entry is None or entry["used"]:
                return False
            expires_at = datetime.fromisoformat(entry["expires_at"])
            if datetime.now(timezone.utc) > expires_at:
                return False
            entry["used"] = True
            entry["device_id"] = device_id
            return True

    def revoke_pairing_token(self, token: str) -> bool:
        """Revoke (mark used) a pairing token without associating a device."""
        with self._lock:
            entry = self._pairing_tokens.get(token)
            if entry is None or entry["used"]:
                return False
            entry["used"] = True
            return True

    def cleanup_expired_pairing_tokens(self) -> int:
        """Remove expired pairing tokens. Returns count removed."""
        now = datetime.now(timezone.utc)
        with self._lock:
            expired = [
                t for t, e in self._pairing_tokens.items()
                if datetime.fromisoformat(e["expires_at"]) <= now or e["used"]
            ]
            for t in expired:
                del self._pairing_tokens[t]
            return len(expired)

    # ---------------------------------------------------------------
    # Device token management
    # ---------------------------------------------------------------
    def generate_device_token(self, device_name: str = "Android Device") -> str:
        """Generate a new device token. Returns the plaintext token."""
        token = secrets.token_urlsafe(32)
        now = datetime.now(timezone.utc)
        device_id = self._next_device_id
        self._next_device_id += 1
        with self._lock:
            self._device_tokens[token] = {
                "token": token,
                "device_id": device_id,
                "device_name": device_name,
                "created_at": now.isoformat(),
                "revoked": False,
            }
        return token

    def validate_device_token(self, token: str) -> Optional[Dict]:
        """Validate a device token. Returns device info if valid."""
        with self._lock:
            entry = self._device_tokens.get(token)
            if entry is None or entry["revoked"]:
                return None
            return {
                "device_id": entry["device_id"],
                "device_name": entry["device_name"],
                "created_at": entry["created_at"],
            }

    def revoke_device_token(self, token: str) -> bool:
        """Revoke a device token."""
        with self._lock:
            entry = self._device_tokens.get(token)
            if entry is None or entry["revoked"]:
                return False
            entry["revoked"] = True
            entry["revoked_at"] = datetime.now(timezone.utc).isoformat()
            return True

    def get_device_count(self) -> int:
        """Return the number of active (non-revoked) devices."""
        with self._lock:
            return sum(1 for e in self._device_tokens.values() if not e["revoked"])

    def get_device_list(self) -> List[Dict]:
        """Return list of all devices with their status."""
        with self._lock:
            return [
                {
                    "device_id": e["device_id"],
                    "device_name": e["device_name"],
                    "created_at": e["created_at"],
                    "revoked": e["revoked"],
                }
                for e in self._device_tokens.values()
            ]
