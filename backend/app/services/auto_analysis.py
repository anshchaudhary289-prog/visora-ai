"""
Automatic AI analysis controller.

Runs controlled, rate-limited analysis of stored camera frames.
All rate limiting is backend-controlled - frontend timers cannot
override the minimum interval or bypass duplicate-frame prevention.
"""

import threading
import time
import asyncio
from datetime import datetime, timezone
from typing import Callable, Optional, Tuple

from app.services.frame_store import FrameStore
from app.services.analysis_history import AnalysisHistoryStore
from app.services.vision_service import get_vision_provider


class AutoAnalysisController:
    """
    Controls automatic AI analysis of stored frames.

    Responsibilities:
      - Enforce configurable analysis interval (default 30s, min 15s)
      - Prevent duplicate analysis of the same frame
      - Prevent concurrent analysis requests
      - Track analysis state (enabled, interval, last analysis time,
        last analyzed frame ID, is_analyzing)
    """

    def __init__(
        self,
        frame_store: FrameStore,
        analysis_store: AnalysisHistoryStore,
        default_interval: int = 30,
        min_interval: int = 15,
    ):
        self._frame_store = frame_store
        self._analysis_store = analysis_store
        self._default_interval = max(min_interval, default_interval)
        self._min_interval = min_interval
        self._lock = threading.Lock()

        # State
        self._enabled = False
        self._interval_seconds = self._default_interval
        self._last_analysis_time = 0.0  # epoch seconds
        self._last_analyzed_frame_id: Optional[int] = None
        self._is_analyzing = False

    # ---------------------------------------------------------------
    # Read-only properties (thread-safe)
    # ---------------------------------------------------------------
    @property
    def enabled(self) -> bool:
        with self._lock:
            return self._enabled

    @property
    def interval_seconds(self) -> int:
        with self._lock:
            return self._interval_seconds

    @property
    def is_analyzing(self) -> bool:
        with self._lock:
            return self._is_analyzing

    @property
    def last_analysis_time(self) -> float:
        with self._lock:
            return self._last_analysis_time

    @property
    def last_analyzed_frame_id(self) -> Optional[int]:
        with self._lock:
            return self._last_analyzed_frame_id

    # ---------------------------------------------------------------
    # Configuration
    # ---------------------------------------------------------------
    def set_enabled(self, enabled: bool) -> None:
        with self._lock:
            self._enabled = enabled

    def set_interval(self, seconds: int) -> None:
        with self._lock:
            self._interval_seconds = max(self._min_interval, seconds)

    def get_status(self) -> dict:
        with self._lock:
            return {
                "enabled": self._enabled,
                "interval_seconds": self._interval_seconds,
                "min_interval_seconds": self._min_interval,
                "is_analyzing": self._is_analyzing,
                "last_analysis_time": self._last_analysis_time,
                "last_analyzed_frame_id": self._last_analyzed_frame_id,
            }

    # ---------------------------------------------------------------
    # Analysis decision
    # ---------------------------------------------------------------
    def should_analyze(self, latest_frame_id: Optional[int]) -> Tuple[bool, str]:
        """
        Determine whether analysis should run right now.

        Returns (should_analyze: bool, reason: str).
        Reasons:
          - "disabled"           : auto-analysis is turned off
          - "already_analyzing"  : an analysis is currently in progress
          - "interval_not_elapsed:X.Y" : minimum interval not yet passed
          - "no_new_frame"       : latest frame already analyzed
          - "no_frame"           : no frames available at all
          - "ok"                 : ready to analyze
        """
        with self._lock:
            if not self._enabled:
                return False, "disabled"
            if self._is_analyzing:
                return False, "already_analyzing"
            if latest_frame_id is None:
                return False, "no_frame"
            if latest_frame_id == self._last_analyzed_frame_id:
                return False, "no_new_frame"
            now = time.time()
            elapsed = now - self._last_analysis_time
            if elapsed < self._interval_seconds:
                remaining = self._interval_seconds - elapsed
                return False, f"interval_not_elapsed:{remaining:.1f}"
            return True, "ok"

    def mark_analyzing(self) -> None:
        """Mark that an analysis has started."""
        with self._lock:
            self._is_analyzing = True
            self._last_analysis_time = time.time()

    def mark_done(self, frame_id: int) -> None:
        """Mark that an analysis completed for the given frame."""
        with self._lock:
            self._is_analyzing = False
            self._last_analyzed_frame_id = frame_id

    # ---------------------------------------------------------------
    # Background loop (run in a separate thread)
    # ---------------------------------------------------------------
    def run_loop(
        self,
        analyze_fn: Callable[[int], dict],
        poll_interval: float = 5.0,
        stop_event: Optional[threading.Event] = None,
    ) -> None:
        """
        Background loop that checks for new frames and triggers analysis.

        Args:
            analyze_fn: callback(frame_id) -> dict result. Runs off the
                controller's lock so analysis can take time without
                blocking state reads.
            poll_interval: how often (seconds) to check for new frames.
            stop_event: threading.Event to signal shutdown.
        """
        if stop_event is None:
            stop_event = threading.Event()

        while not stop_event.is_set():
            # Wait with periodic wake-up so stop_event is responsive
            stop_event.wait(poll_interval)
            if stop_event.is_set():
                break

            try:
                self._tick(analyze_fn)
            except Exception:
                # Never let the background loop crash
                pass

    def _tick(self, analyze_fn: Callable[[int], dict]) -> None:
        """Single iteration of the background loop."""
        # Get the latest frame without holding the controller lock
        latest_frame = self._frame_store.get_latest_meta()
        latest_frame_id = latest_frame.get("id") if latest_frame else None

        should, reason = self.should_analyze(latest_frame_id)
        if not should:
            return

        # Mark as analyzing (blocks duplicate concurrent requests)
        self.mark_analyzing()

        try:
            result = asyncio.run(analyze_fn(latest_frame_id))
        finally:
            # Always clear the analyzing flag
            self.mark_done(latest_frame_id)

        # The result is already stored by analyze_fn via the analysis store
