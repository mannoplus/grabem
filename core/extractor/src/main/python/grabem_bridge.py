"""Grab'em Python runtime bridge entrypoints invoked by Chaquopy."""

from __future__ import annotations

import json
from typing import Any

from grabem_engine.bootstrap import get_runtime_versions as _get_runtime_versions
from grabem_engine.bootstrap import prepare_ota_path, verify_imports
from grabem_engine.downloader import download_media as _download_media
from grabem_engine.downloader import resolve_direct_urls as _resolve_direct_urls
from grabem_engine.prober import probe_url as _probe_url


def get_runtime_versions(ota_dir: str | None = None) -> str:
    return json.dumps(_get_runtime_versions(ota_dir))


def verify_ota_engine(ota_dir: str | None = None) -> bool:
    return verify_imports(ota_dir)


def probe_url(request_json: str) -> str:
    return _probe_url(request_json)


def resolve_direct_urls(request_json: str) -> str:
    return _resolve_direct_urls(request_json)


def download_media(request_json: str, callback_obj: Any = None) -> str:
    def _on_progress(payload_json: str) -> None:
        if callback_obj is not None:
            callback_obj.onProgress(payload_json)

    def _is_cancelled(job_id: str) -> bool:
        if callback_obj is not None:
            return bool(callback_obj.isCancelled(job_id))
        return False

    return _download_media(
        request_json=request_json,
        progress_callback=_on_progress if callback_obj is not None else None,
        cancel_check=_is_cancelled if callback_obj is not None else None,
    )
