"""
In-memory frame store for Wi-Fi integration.

Stores metadata about recently uploaded camera frames from Android devices.
Optionally stores image bytes (base64-encoded) so the dashboard can display
recent frames without re-uploading them.

Images are NOT stored permanently - they live only in memory and are lost
when the backend restarts. The number of stored frames is capped to limit
memory usage.
"""

import base64
import threading
from datetime import datetime, timezone
from typing import Optional


class FrameStore:
    """Thread-safe in-memory store for recent camera frames."""

    def __init__(self, max_frames: int = 10, store_images: bool = True):
        self._frames = []
        self._max_frames = max(1, max_frames)
        self._store_images = store_images
        self._lock = threading.Lock()
        self._next_id = 1

    def add_frame(
        self,
        filename: str,
        image_size: int,
        image_format: str,
        analysis_result: dict,
        image_bytes: Optional[bytes] = None,
        timestamp: Optional[float] = None,
    ) -> dict:
        """Add a new frame to the store. Returns the stored frame dict."""
        with self._lock:
            image_data = None
            if image_bytes is not None and self._store_images:
                image_data = base64.b64encode(image_bytes).decode("utf-8")

            frame = {
                "id": self._next_id,
                "filename": filename,
                "image_size": image_size,
                "image_format": image_format,
                "analysis": analysis_result,
                "timestamp": timestamp or datetime.now(timezone.utc).isoformat(),
            }
            if image_data is not None:
                frame["image_data"] = image_data

            self._next_id += 1
            self._frames.insert(0, frame)
            if len(self._frames) > self._max_frames:
                self._frames = self._frames[: self._max_frames]
            return frame

    def get_recent(self, limit: int = 20) -> list:
        """Return the most recent frames (with image data)."""
        with self._lock:
            return self._frames[:limit]

    def get_recent_meta(self, limit: int = 20) -> list:
        """Return the most recent frames WITHOUT image data (lighter payload)."""
        with self._lock:
            return [
                {k: v for k, v in f.items() if k != "image_data"}
                for f in self._frames[:limit]
            ]

    def get_latest(self) -> Optional[dict]:
        """Return the most recent frame, or None if empty."""
        with self._lock:
            return self._frames[0] if self._frames else None

    def get_latest_meta(self) -> Optional[dict]:
        """Return the most recent frame without image data."""
        with self._lock:
            if not self._frames:
                return None
            return {k: v for k, v in self._frames[0].items() if k != "image_data"}

    def clear(self) -> None:
        """Clear all stored frames."""
        with self._lock:
            self._frames = []
            self._next_id = 1

    def get_count(self) -> int:
        """Return the number of stored frames."""
        with self._lock:
            return len(self._frames)
