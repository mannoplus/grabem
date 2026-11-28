"""OTA sys.path bootstrapper, hot-reload rollback, and extractor version diagnostics."""

from __future__ import annotations

import importlib
import os
import sys
from typing import Any

_active_ota_dir: str | None = None


def prepare_ota_path(ota_dir: str | None = None) -> str | None:
    """
    Prepend an OTA update directory (e.g. context.filesDir/py_updates/active)
    ahead of bundled APK packages before importing yt_dlp or gallery_dl.
    If ota_dir is None or missing while a previous OTA path was active, roll back
    to the bundled APK packages cleanly.
    """
    global _active_ota_dir
    if not ota_dir or not os.path.isdir(ota_dir):
        if _active_ota_dir is not None:
            clear_ota_path()
        return None

    normalized = os.path.abspath(ota_dir)
    if _active_ota_dir and _active_ota_dir != normalized and _active_ota_dir in sys.path:
        sys.path.remove(_active_ota_dir)

    if normalized in sys.path:
        sys.path.remove(normalized)
    sys.path.insert(0, normalized)

    if _active_ota_dir != normalized:
        _purge_cached_extractors()
        _active_ota_dir = normalized

    return _active_ota_dir


def clear_ota_path() -> None:
    """Remove any promoted OTA path from sys.path and unload cached extractors."""
    global _active_ota_dir
    if _active_ota_dir and _active_ota_dir in sys.path:
        sys.path.remove(_active_ota_dir)
    if _active_ota_dir is not None:
        _active_ota_dir = None
        _purge_cached_extractors()


def _purge_cached_extractors() -> None:
    """Unload cached extractor modules so newly promoted or rolled-back packages take effect."""
    prefixes = ("yt_dlp", "gallery_dl")
    to_delete = [
        name for name in list(sys.modules.keys())
        if name == "yt_dlp" or name == "gallery_dl" or name.startswith(tuple(f"{p}." for p in prefixes))
    ]
    for name in to_delete:
        sys.modules.pop(name, None)
    importlib.invalidate_caches()


def get_runtime_versions(ota_dir: str | None = None) -> dict[str, Any]:
    """Return active extractor versions and whether an OTA path is active."""
    active = prepare_ota_path(ota_dir)
    import yt_dlp
    import gallery_dl
    import requests

    return {
        "yt_dlp": getattr(getattr(yt_dlp, "version", None), "__version__", "unknown"),
        "gallery_dl": getattr(getattr(gallery_dl, "version", None), "__version__", "unknown"),
        "requests": getattr(requests, "__version__", "unknown"),
        "ota_active_dir": active,
    }


def verify_imports(ota_dir: str | None = None) -> bool:
    """Smoke-check that yt_dlp and gallery_dl import cleanly."""
    prepare_ota_path(ota_dir)
    _purge_cached_extractors()
    importlib.import_module("yt_dlp")
    importlib.import_module("gallery_dl")
    return True
