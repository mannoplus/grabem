"""Metadata prober returning the standardized v1.0 Grab'em JSON schema."""

from __future__ import annotations

import json
import mimetypes
from typing import Any
from urllib.parse import urlparse

from grabem_engine import GrabExtractorError, SCHEMA_VERSION
from grabem_engine.bootstrap import prepare_ota_path
from grabem_engine.error_mapper import map_exception
from grabem_engine.extractor_router import (
    check_discord_expiry,
    choose_primary_engine,
    detect_platform,
    resolve_bluesky_atproto,
    resolve_opengraph_fallback,
    upgrade_x_image_orig,
)


def probe_url(request_json: str) -> str:
    """
    Entrypoint called from Kotlin ChaquopyBridge.
    Accepts v1.0 ProbeRequest JSON and returns normalized ProbeResponse JSON.
    """
    platform = "GENERIC"
    try:
        req = json.loads(request_json)
        prepare_ota_path(req.get("ota_dir"))

        url: str = req["url"]
        cookies_path: str | None = req.get("cookies_path")
        sleep_min = float(req.get("sleep_min_sec", 1.0))
        sleep_max = float(req.get("sleep_max_sec", 3.0))
        timeout_sec = int(req.get("timeout_sec", 20))
        engine_hint = str(req.get("engine_hint", "AUTO"))

        platform = detect_platform(url)
        engine = choose_primary_engine(url, platform, engine_hint)

        payload = _dispatch_probe(
            url=url,
            platform=platform,
            engine=engine,
            cookies_path=cookies_path,
            sleep_min=sleep_min,
            sleep_max=sleep_max,
            timeout_sec=timeout_sec,
        )
        payload["schema_version"] = SCHEMA_VERSION
        payload["ok"] = True
        return json.dumps(payload)
    except Exception as exc:
        return json.dumps(map_exception(exc, platform=platform))


def _dispatch_probe(
    url: str,
    platform: str,
    engine: str,
    cookies_path: str | None,
    sleep_min: float,
    sleep_max: float,
    timeout_sec: int,
) -> dict[str, Any]:
    if engine == "DIRECT":
        return _probe_direct_cdn(url, platform, timeout_sec)

    if engine == "ATPROTO":
        bsky = resolve_bluesky_atproto(url, timeout_sec=timeout_sec)
        if bsky:
            return bsky
        # Fall back to yt-dlp if ATProto post thread lookup misses
        return _probe_with_yt_dlp(url, platform, cookies_path, sleep_min, sleep_max, timeout_sec)

    if engine == "OPENGRAPH":
        try:
            return _probe_with_yt_dlp(url, platform, cookies_path, sleep_min, sleep_max, timeout_sec)
        except Exception:
            og = resolve_opengraph_fallback(url, platform, timeout_sec=timeout_sec)
            if og:
                return og
            raise

    if engine == "GALLERY_DL":
        try:
            result = _probe_with_gallery_dl(url, platform, cookies_path, sleep_min, sleep_max, timeout_sec)
            if result["items"]:
                return result
        except GrabExtractorError:
            raise
        except Exception:
            # Fallback to yt-dlp for mixed video posts (e.g. IG reel shared via /p/)
            pass
        return _probe_with_yt_dlp(url, platform, cookies_path, sleep_min, sleep_max, timeout_sec)

    # Default: YT_DLP with gallery-dl / OpenGraph secondary fallback for photo-only posts
    try:
        return _probe_with_yt_dlp(url, platform, cookies_path, sleep_min, sleep_max, timeout_sec)
    except Exception as primary_exc:
        if platform in ("INSTAGRAM", "X", "TIKTOK", "REDDIT", "THREADS"):
            try:
                gdl = _probe_with_gallery_dl(url, platform, cookies_path, sleep_min, sleep_max, timeout_sec)
                if gdl["items"]:
                    return gdl
            except Exception:
                pass
        if platform in ("THREADS", "LINE"):
            og = resolve_opengraph_fallback(url, platform, timeout_sec=timeout_sec)
            if og:
                return og
        raise primary_exc


def _probe_direct_cdn(url: str, platform: str, timeout_sec: int) -> dict[str, Any]:
    import requests

    expires_ms = check_discord_expiry(url) if platform == "DISCORD" else None
    resp = requests.head(url, allow_redirects=True, timeout=timeout_sec)
    if resp.status_code in (403, 404, 410):
        raise GrabExtractorError(
            code="EXPIRED_CDN",
            message="Direct CDN attachment is unavailable or expired.",
            platform=platform,
            http_status=resp.status_code,
        )
    resp.raise_for_status()

    mime = (resp.headers.get("Content-Type") or "").split(";")[0].strip().lower()
    path = urlparse(url).path
    if not mime:
        mime = mimetypes.guess_type(path)[0] or "application/octet-stream"

    size_header = resp.headers.get("Content-Length")
    size_bytes = int(size_header) if size_header and size_header.isdigit() else None
    media_type = "VIDEO" if mime.startswith("video/") else ("AUDIO" if mime.startswith("audio/") else "IMAGE")
    ext = (mimetypes.guess_extension(mime) or ".bin").lstrip(".")
    filename = path.rsplit("/", 1)[-1] or f"attachment.{ext}"

    return {
        "platform": platform,
        "engine_used": "DIRECT",
        "canonical_url": url,
        "title": filename,
        "author": None,
        "thumbnail_url": url if media_type == "IMAGE" else None,
        "is_carousel": False,
        "items": [{
            "item_index": 0,
            "media_type": media_type,
            "thumbnail_url": url if media_type == "IMAGE" else None,
            "duration_ms": None,
            "formats": [{
                "format_id": "direct",
                "quality_label": f"Direct ({ext.upper()})",
                "ext": ext,
                "mime_type": mime,
                "width": None,
                "height": None,
                "estimated_bytes": size_bytes,
                "requires_muxing": False,
                "direct_url": url,
                "expires_at_epoch_ms": expires_ms,
            }],
        }],
        "slideshow_audio": None,
    }


def _probe_with_yt_dlp(
    url: str,
    platform: str,
    cookies_path: str | None,
    sleep_min: float,
    sleep_max: float,
    timeout_sec: int,
) -> dict[str, Any]:
    import yt_dlp

    opts: dict[str, Any] = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "socket_timeout": timeout_sec,
        "sleep_interval": sleep_min,
        "max_sleep_interval": sleep_max,
        "extract_flat": False,
    }
    if cookies_path:
        opts["cookiefile"] = cookies_path

    with yt_dlp.YoutubeDL(opts) as ydl:
        info = ydl.extract_info(url, download=False)

    if not info:
        raise GrabExtractorError("UNSUPPORTED_URL", "Empty metadata returned by yt-dlp.", platform=platform)

    # Check DRM protection markers
    for fmt in info.get("formats") or []:
        if fmt.get("has_drm"):
            raise GrabExtractorError(
                "DRM_PROTECTED",
                "DRM-protected stream cannot be grabbed.",
                platform=platform,
            )

    entries = info.get("entries")
    if entries:
        entry_list = [e for e in entries if e]
    else:
        entry_list = [info]

    items: list[dict[str, Any]] = []
    for idx, entry in enumerate(entry_list):
        formats = _build_yt_dlp_formats(entry)
        if not formats:
            continue
        duration_sec = entry.get("duration")
        items.append({
            "item_index": idx,
            "media_type": "AUDIO" if all(f["mime_type"].startswith("audio/") for f in formats) else "VIDEO",
            "thumbnail_url": entry.get("thumbnail"),
            "duration_ms": int(duration_sec * 1000) if duration_sec else None,
            "formats": formats,
        })

    if not items:
        raise GrabExtractorError("UNSUPPORTED_URL", "No downloadable streams found.", platform=platform)

    return {
        "platform": platform,
        "engine_used": "YT_DLP",
        "canonical_url": info.get("webpage_url") or url,
        "title": info.get("title") or f"{platform.title()} Media",
        "author": info.get("uploader") or info.get("channel"),
        "thumbnail_url": info.get("thumbnail") or items[0].get("thumbnail_url"),
        "is_carousel": len(items) > 1,
        "items": items,
        "slideshow_audio": None,
    }


def _build_yt_dlp_formats(entry: dict[str, Any]) -> list[dict[str, Any]]:
    raw_formats = entry.get("formats") or []
    options: list[dict[str, Any]] = []
    seen_heights: set[int] = set()

    # Best progressive / adaptive video options grouped by height
    video_candidates = [
        f for f in raw_formats
        if f.get("vcodec") not in (None, "none") and not f.get("has_drm")
    ]
    video_candidates.sort(
        key=lambda f: (
            int(f.get("height") or 0),
            1 if "watermark" not in str(f.get("format_note", "")).lower() else 0,
            float(f.get("tbr") or 0.0),
        ),
        reverse=True,
    )

    best_audio = next(
        (
            f for f in sorted(raw_formats, key=lambda x: float(x.get("abr") or 0.0), reverse=True)
            if f.get("vcodec") in (None, "none") and f.get("acodec") not in (None, "none")
        ),
        None,
    )

    for f in video_candidates:
        height = int(f.get("height") or 0)
        if height > 0 and height in seen_heights:
            continue
        if height > 0:
            seen_heights.add(height)

        has_audio = f.get("acodec") not in (None, "none")
        fmt_id = f["format_id"] if (has_audio or not best_audio) else f"{f['format_id']}+{best_audio['format_id']}"
        size_est = f.get("filesize") or f.get("filesize_approx")
        if not has_audio and best_audio and size_est:
            size_est += (best_audio.get("filesize") or best_audio.get("filesize_approx") or 0)

        label = f"{height}p MP4" if height > 0 else (f.get("format_note") or "Best Video")
        options.append({
            "format_id": fmt_id,
            "quality_label": label,
            "ext": "mp4",
            "mime_type": "video/mp4",
            "width": f.get("width"),
            "height": height or None,
            "estimated_bytes": int(size_est) if size_est else None,
            "requires_muxing": not has_audio and best_audio is not None,
        })
        if len(options) >= 4:
            break

    # Fallback when extractor only supplies direct URL without formats array
    if not options and entry.get("url"):
        options.append({
            "format_id": entry.get("format_id") or "best",
            "quality_label": "Best Video",
            "ext": entry.get("ext") or "mp4",
            "mime_type": "video/mp4",
            "width": entry.get("width"),
            "height": entry.get("height"),
            "estimated_bytes": entry.get("filesize") or entry.get("filesize_approx"),
            "requires_muxing": False,
        })

    # Always offer Audio-Only option when audio stream is present
    if best_audio:
        audio_size = best_audio.get("filesize") or best_audio.get("filesize_approx")
        options.append({
            "format_id": best_audio["format_id"],
            "quality_label": "Audio Only (M4A)",
            "ext": "m4a",
            "mime_type": "audio/mp4",
            "width": None,
            "height": None,
            "estimated_bytes": int(audio_size) if audio_size else None,
            "requires_muxing": False,
        })

    return options


def _probe_with_gallery_dl(
    url: str,
    platform: str,
    cookies_path: str | None,
    sleep_min: float,
    sleep_max: float,
    timeout_sec: int,
) -> dict[str, Any]:
    from gallery_dl import config as gdl_config, job as gdl_job

    gdl_config.clear()
    gdl_config.set(("extractor",), "timeout", timeout_sec)
    gdl_config.set(("extractor",), "sleep-request", [sleep_min, sleep_max])
    if cookies_path:
        gdl_config.set(("extractor",), "cookies", cookies_path)

    data_job = gdl_job.DataJob(url, file=None)
    # Collect extracted metadata items cleanly in-memory without writing files
    collected: list[tuple[int, Any]] = []

    class _CollectorJob(gdl_job.DataJob):
        def run(self_inner) -> int:  # type: ignore[override]
            for msg in self_inner.extractor:
                collected.append(msg)
            return 0

    collector = _CollectorJob(url)
    collector.run()

    items: list[dict[str, Any]] = []
    slideshow_audio: dict[str, Any] | None = None
    title: str | None = None
    author: str | None = None

    for tag, payload in collected:
        # gallery_dl Message.Directory = 2, Message.Url = 3
        if tag == 2 and isinstance(payload, dict):
            title = title or payload.get("description") or payload.get("title") or payload.get("content")
            author = author or payload.get("username") or payload.get("author") or payload.get("uploader")
        elif tag == 3:
            media_url, meta = payload if isinstance(payload, tuple) else (payload, {})
            if not isinstance(media_url, str):
                continue
            if isinstance(meta, dict):
                title = title or meta.get("description") or meta.get("title") or meta.get("content")
                author = author or meta.get("username") or meta.get("author")

            ext = (meta.get("extension") if isinstance(meta, dict) else None) or _guess_ext(media_url)
            if ext in ("mp3", "m4a", "aac") and platform == "TIKTOK":
                slideshow_audio = {
                    "format_id": "slideshow_audio",
                    "quality_label": f"Slideshow Audio ({ext.upper()})",
                    "ext": ext,
                    "mime_type": "audio/mpeg" if ext == "mp3" else "audio/mp4",
                    "width": None,
                    "height": None,
                    "estimated_bytes": None,
                    "requires_muxing": False,
                    "direct_url": media_url,
                }
                continue

            if platform == "X":
                media_url = upgrade_x_image_orig(media_url)

            is_video = ext in ("mp4", "mov", "webm", "m4v")
            media_type = "VIDEO" if is_video else "IMAGE"
            mime = "video/mp4" if is_video else (mimetypes.guess_type(f"x.{ext}")[0] or "image/jpeg")

            idx = len(items)
            items.append({
                "item_index": idx,
                "media_type": media_type,
                "thumbnail_url": media_url if not is_video else None,
                "duration_ms": None,
                "formats": [{
                    "format_id": f"gdl_{idx}",
                    "quality_label": "Original" if not is_video else "Original Video",
                    "ext": ext,
                    "mime_type": mime,
                    "width": meta.get("width") if isinstance(meta, dict) else None,
                    "height": meta.get("height") if isinstance(meta, dict) else None,
                    "estimated_bytes": None,
                    "requires_muxing": False,
                    "direct_url": media_url,
                }],
            })

    return {
        "platform": platform,
        "engine_used": "GALLERY_DL",
        "canonical_url": url,
        "title": (title or f"{platform.title()} Collection").strip()[:140],
        "author": author,
        "thumbnail_url": items[0].get("thumbnail_url") if items else None,
        "is_carousel": len(items) > 1 or slideshow_audio is not None,
        "items": items,
        "slideshow_audio": slideshow_audio,
    }


def _guess_ext(url: str) -> str:
    path = urlparse(url).path.lower()
    if "." in path.rsplit("/", 1)[-1]:
        return path.rsplit(".", 1)[-1].split("?")[0][:6]
    return "jpg"
