"""Maps extractor and network exceptions into standardized v1.0 JSON error payloads."""

from __future__ import annotations

import re
from typing import Any

from grabem_engine import GrabCancelledError, GrabExtractorError, SCHEMA_VERSION

_HTTP_STATUS_RE = re.compile(r"\b(401|403|404|410|429|451|500|502|503|504)\b")


def error_envelope(
    code: str,
    message: str,
    platform: str = "GENERIC",
    retryable: bool = False,
    http_status: int | None = None,
) -> dict[str, Any]:
    return {
        "schema_version": SCHEMA_VERSION,
        "ok": False,
        "error": {
            "code": code,
            "message": message,
            "platform": platform,
            "retryable": retryable,
            "http_status": http_status,
        },
    }


def map_exception(exc: BaseException, platform: str = "GENERIC") -> dict[str, Any]:
    """Convert any Python/extractor/network exception into a standardized error dict."""
    if isinstance(exc, GrabCancelledError):
        return error_envelope("CANCELLED", "Task cancelled by user.", platform=platform, retryable=False)

    if isinstance(exc, GrabExtractorError):
        return error_envelope(
            code=exc.code,
            message=exc.message,
            platform=exc.platform or platform,
            retryable=exc.retryable,
            http_status=exc.http_status,
        )

    msg = str(exc) or exc.__class__.__name__
    lower = msg.lower()
    http_status = _extract_http_status(msg)

    if any(tok in lower for tok in ("drm", "widevine", "playready", "clearkey", "sample-aes")):
        return error_envelope(
            "DRM_PROTECTED",
            "DRM-protected stream cannot be grabbed. Grab'em does not bypass copy protection.",
            platform=platform,
            retryable=False,
            http_status=http_status,
        )

    if any(tok in lower for tok in ("429", "too many requests", "rate limit", "please wait a few minutes")):
        return error_envelope(
            "RATE_LIMITED",
            f"Rate limited by {platform}. Requests paused automatically.",
            platform=platform,
            retryable=True,
            http_status=429,
        )

    if any(tok in lower for tok in (
        "login required", "sign in", "authenticate", "cookies", "private account",
        "private post", "age-restricted", "checkpoint_required", "401", "403",
    )):
        return error_envelope(
            "AUTH_REQUIRED",
            f"Authentication required on {platform}. Sign in via Cookie Vault and retry.",
            platform=platform,
            retryable=False,
            http_status=http_status or 401,
        )

    if any(tok in lower for tok in ("expired", "410", "signature", "url has expired")):
        return error_envelope(
            "EXPIRED_CDN",
            "Media link signature expired. Re-share or re-probe the original post.",
            platform=platform,
            retryable=False,
            http_status=http_status or 410,
        )

    if any(tok in lower for tok in ("geo", "not available in your country", "blocked in your country", "451")):
        return error_envelope(
            "GEO_BLOCKED",
            f"Content is region-restricted by {platform}.",
            platform=platform,
            retryable=False,
            http_status=http_status or 451,
        )

    if any(tok in lower for tok in (
        "timed out", "timeout", "connection", "name resolution", "dns", "ssl", "eof", "reset by peer",
    )):
        return error_envelope(
            "NETWORK_ERROR",
            f"Network error while contacting {platform}: {msg[:180]}",
            platform=platform,
            retryable=True,
            http_status=http_status,
        )

    if any(tok in lower for tok in ("unsupported url", "no video formats", "no media", "not found", "404")):
        return error_envelope(
            "UNSUPPORTED_URL",
            f"No downloadable media detected at this URL ({msg[:160]}).",
            platform=platform,
            retryable=False,
            http_status=http_status,
        )

    return error_envelope(
        "UNSUPPORTED_URL",
        msg[:220],
        platform=platform,
        retryable=False,
        http_status=http_status,
    )


def _extract_http_status(msg: str) -> int | None:
    match = _HTTP_STATUS_RE.search(msg)
    return int(match.group(1)) if match else None
