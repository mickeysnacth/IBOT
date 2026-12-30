from __future__ import annotations

from datetime import datetime, timezone


def utc_now() -> str:
    """Return the current UTC time with millisecond precision, ISO-8601, Z suffix."""
    now = datetime.now(timezone.utc)
    return now.strftime("%Y-%m-%dT%H:%M:%S.") + f"{now.microsecond // 1000:03d}Z"
