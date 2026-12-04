"""
In-memory store for AI analysis results.

Tracks recent analyses with timestamps, frame IDs, provider, model,
and error/success status. Results live only in memory and are lost
when the backend restarts. The number of stored results is capped
to limit memory usage.
"""

import threading
from datetime import datetime, timezone
from typing import List, Optional, Dict


class AnalysisHistoryStore:
    """Thread-safe in-memory store for AI vision analysis results."""

    def __init__(self, max_results: int = 20):
        self._results: List[Dict] = []
        self._max_results = max(1, max_results)
        self._lock = threading.Lock()
        self._next_id = 1

    def add_result(
        self,
        frame_id: int,
        frame_filename: str,
        provider: str,
        model: Optional[str],
        analysis: Optional[str],
        error: Optional[str],
        timestamp: Optional[str] = None,
    ) -> Dict:
        """Add a new analysis result. Returns the stored result dict."""
        with self._lock:
            result = {
                "id": self._next_id,
                "frame_id": frame_id,
                "frame_filename": frame_filename,
                "provider": provider,
                "model": model,
                "analysis": analysis,
                "error": error,
                "success": error is None,
                "timestamp": timestamp or datetime.now(timezone.utc).isoformat(),
            }
            self._next_id += 1
            self._results.insert(0, result)
            if len(self._results) > self._max_results:
                self._results = self._results[: self._max_results]
            return result

    def get_recent(self, limit: int = 20) -> List[Dict]:
        """Return the most recent analysis results."""
        with self._lock:
            return self._results[:limit]

    def get_latest(self) -> Optional[Dict]:
        """Return the most recent analysis result, or None if empty."""
        with self._lock:
            return self._results[0] if self._results else None

    def clear(self) -> None:
        """Clear all stored analysis results."""
        with self._lock:
            self._results = []
            self._next_id = 1

    def get_count(self) -> int:
        """Return the number of stored analysis results."""
        with self._lock:
            return len(self._results)
