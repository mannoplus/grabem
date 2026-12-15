"""Just-in-time CDN URL resolver and progress-reporting downloader."""

from __future__ import annotations

import json
import os
import time
from typing import Any, Callable

from grabem_engine import GrabCancelledError, GrabExtractorError, SCHEMA_VERSION
from grabem_engine.bootstrap import prepare_ota_path
from grabem_engine.error_mapper import map_exception
from grabem_engine.extractor_router import detect_platform
from grabem_engine.prober import _dispatch_probe


def resolve_direct_urls(request_json: str) -> str:
    """
    Re-resolve fresh signed CDN URLs immediately inside WorkManager before downloading.
    """
    platform = "GENERIC"
    try:
        req = json.loads(request_json)
        prepare_ota_path(req.get("ota_dir"))

        canonical_url: str = req["canonical_url"]
        engine_used: str = req.get("engine_used", "YT_DLP")
        item_index: int = int(req.get("item_index", 0))
        format_id: str | None = req.get("format_id")
        cookies_path: str | None = req.get("cookies_path")
        platform = detect_platform(canonical_url)

        if engine_used == "YT_DLP":
            streams, requires_muxing, target_ext = _resolve_yt_dlp_streams(
                canonical_url, format_id, cookies_path, platform
            )
        else:
            probe = _dispatch_probe(
                url=canonical_url,
                platform=platform,
                engine="ATPROTO" if platform == "BLUESKY" else engine_used,
                cookies_path=cookies_path,
                sleep_min=0.8,
                sleep_max=1.5,
                timeout_sec=20,
            )
            items = probe.get("items", [])
            chosen = items[item_index] if item_index < len(items) else (items[0] if items else None)
            if not chosen:
                raise GrabExtractorError("UNSUPPORTED_URL", "Target item not found on re-resolve.", platform=platform)

            fmt = next(
                (f for f in chosen.get("formats", []) if f.get("format_id") == format_id),
                chosen["formats"][0],
            )
            direct_url = fmt.get("direct_url")
            if not direct_url:
                raise GrabExtractorError("EXPIRED_CDN", "Unable to resolve fresh direct CDN URL.", platform=platform)

            role = "HLS_PLAYLIST" if ".m3u8" in direct_url.lower() else "SINGLE"
            streams = [{
                "role": role,
                "url": direct_url,
                "mime_type": fmt.get("mime_type", "application/octet-stream"),
                "headers": {"User-Agent": "Grabem-Android/1.0"},
                "expires_at_epoch_ms": fmt.get("expires_at_epoch_ms"),
            }]
            requires_muxing = bool(fmt.get("requires_muxing", False))
            target_ext = fmt.get("ext", "mp4")

        return json.dumps({
            "schema_version": SCHEMA_VERSION,
            "ok": True,
            "streams": streams,
            "requires_muxing": requires_muxing,
            "target_ext": target_ext,
        })
    except Exception as exc:
        return json.dumps(map_exception(exc, platform=platform))


def download_media(
    request_json: str,
    progress_callback: Callable[[str], None] | None = None,
    cancel_check: Callable[[str], bool] | None = None,
) -> str:
    """
    Download media via yt-dlp or requests with --sleep-interval, --cookies,
    >=250ms throttled Kotlin progress callbacks, and cooperative cancellation.
    """
    platform = "GENERIC"
    try:
        req = json.loads(request_json)
        prepare_ota_path(req.get("ota_dir"))

        job_id: str = req["job_id"]
        canonical_url: str = req["canonical_url"]
        format_id: str | None = req.get("format_id")
        output_part_path: str = req["output_part_path"]
        cookies_path: str | None = req.get("cookies_path")
        http_headers: dict[str, str] = {
            str(k): str(v)
            for k, v in (req.get("http_headers") or {}).items()
            if str(k).strip() and str(v).strip()
        }
        sleep_min = float(req.get("sleep_min_sec", 1.0))
        sleep_max = float(req.get("sleep_max_sec", 3.0))
        platform = detect_platform(canonical_url)

        os.makedirs(os.path.dirname(output_part_path), exist_ok=True)

        import yt_dlp

        last_emit = 0.0

        def _hook(status_dict: dict[str, Any]) -> None:
            nonlocal last_emit
            if cancel_check and cancel_check(job_id):
                raise GrabCancelledError()
            now = time.monotonic()
            status = status_dict.get("status", "downloading").upper()
            if status == "DOWNLOADING" and (now - last_emit) < 0.25:
                return
            last_emit = now
            if progress_callback:
                payload = {
                    "schema_version": SCHEMA_VERSION,
                    "job_id": job_id,
                    "status": "DOWNLOADING" if status == "DOWNLOADING" else "MUXING",
                    "downloaded_bytes": int(status_dict.get("downloaded_bytes") or 0),
                    "total_bytes": int(status_dict.get("total_bytes") or status_dict.get("total_bytes_estimate") or 0),
                    "speed_bytes_per_sec": float(status_dict.get("speed") or 0.0),
                    "eta_seconds": int(status_dict.get("eta") or 0),
                }
                progress_callback(json.dumps(payload))

        opts: dict[str, Any] = {
            "quiet": True,
            "no_warnings": True,
            "outtmpl": output_part_path,
            "nopart": True,
            "overwrites": True,
            "sleep_interval": sleep_min,
            "max_sleep_interval": sleep_max,
            "progress_hooks": [_hook],
        }
        if format_id:
            opts["format"] = format_id
        if cookies_path:
            opts["cookiefile"] = cookies_path
        if http_headers:
            # Sniffed browser replay headers keep Referer/Cookie-gated HLS manifests playable.
            opts["http_headers"] = http_headers

        with yt_dlp.YoutubeDL(opts) as ydl:
            ydl.download([canonical_url])

        return json.dumps({
            "schema_version": SCHEMA_VERSION,
            "ok": True,
            "output_path": output_part_path,
        })
    except Exception as exc:
        return json.dumps(map_exception(exc, platform=platform))


def _resolve_yt_dlp_streams(
    url: str,
    format_id: str | None,
    cookies_path: str | None,
    platform: str,
) -> tuple[list[dict[str, Any]], bool, str]:
    import yt_dlp

    opts: dict[str, Any] = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
    }
    if format_id:
        opts["format"] = format_id
    if cookies_path:
        opts["cookiefile"] = cookies_path

    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=False)

    if not info:
        raise GrabExtractorError("UNSUPPORTED_URL", "yt-dlp returned empty stream info.", platform=platform)

    requested = info.get("requested_formats")
    streams: list[dict[str, Any]] = []
    if requested:
        for rf in requested:
            role = "VIDEO" if rf.get("vcodec") not in (None, "none") else "AUDIO"
            streams.append({
                "role": role,
                "url": rf["url"],
                "mime_type": "video/mp4" if role == "VIDEO" else "audio/mp4",
                "headers": rf.get("http_headers") or {},
                "expires_at_epoch_ms": None,
            })
        return streams, len(streams) > 1, info.get("ext") or "mp4"

    direct_url = info.get("url")
    if not direct_url:
        raise GrabExtractorError("UNSUPPORTED_URL", "No direct stream URL resolved.", platform=platform)

    role = "HLS_PLAYLIST" if ".m3u8" in direct_url.lower() else "SINGLE"
    return [{
        "role": role,
        "url": direct_url,
        "mime_type": "video/mp4",
        "headers": info.get("http_headers") or {},
        "expires_at_epoch_ms": None,
    }], False, info.get("ext") or "mp4"
