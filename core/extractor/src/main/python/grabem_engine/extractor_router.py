"""Platform-aware URL routing and specialized resolvers (ATProto Bluesky, Discord CDN, OpenGraph)."""

from __future__ import annotations

import html
import re
import time
from typing import Any
from urllib.parse import parse_qs, urlencode, urlparse, urlunparse

from grabem_engine import GrabExtractorError

_BSKY_POST_RE = re.compile(r"^/profile/([^/]+)/post/([^/?#]+)")
_OG_TAG_RE = re.compile(
    r"""<meta\s+[^>]*?(?:property|name)=["'](og:(?:title|image|video(?::secure_url|:url)?))["'][^>]*?content=["']([^"']+)["']""",
    re.IGNORECASE,
)
_OG_TAG_REV_RE = re.compile(
    r"""<meta\s+[^>]*?content=["']([^"']+)["'][^>]*?(?:property|name)=["'](og:(?:title|image|video(?::secure_url|:url)?))["']""",
    re.IGNORECASE,
)


def _matches_domain(host: str, domain: str) -> bool:
    clean_host = host.strip().lower().rstrip(".")
    clean_domain = domain.strip().lower().rstrip(".")
    if not clean_host or not clean_domain:
        return False
    return clean_host == clean_domain or clean_host.endswith("." + clean_domain)


def detect_platform(url: str) -> str:
    host = (urlparse(url).hostname or "").lower()
    if _matches_domain(host, "youtube.com") or _matches_domain(host, "youtube-nocookie.com") or _matches_domain(host, "youtu.be"):
        return "YOUTUBE"
    if _matches_domain(host, "instagram.com") or _matches_domain(host, "instagr.am"):
        return "INSTAGRAM"
    if _matches_domain(host, "threads.net") or _matches_domain(host, "threads.com"):
        return "THREADS"
    if _matches_domain(host, "x.com") or _matches_domain(host, "twitter.com") or _matches_domain(host, "fxtwitter.com") or _matches_domain(host, "vxtwitter.com") or _matches_domain(host, "t.co"):
        return "X"
    if _matches_domain(host, "tiktok.com"):
        return "TIKTOK"
    if _matches_domain(host, "reddit.com") or _matches_domain(host, "redd.it"):
        return "REDDIT"
    if _matches_domain(host, "bsky.app") or _matches_domain(host, "bsky.social") or _matches_domain(host, "bsky.dev"):
        return "BLUESKY"
    if _matches_domain(host, "discordapp.com") or _matches_domain(host, "discordapp.net") or _matches_domain(host, "discord.com"):
        return "DISCORD"
    if _matches_domain(host, "line.me") or _matches_domain(host, "lin.ee"):
        return "LINE"
    return "GENERIC"


def choose_primary_engine(url: str, platform: str, engine_hint: str = "AUTO") -> str:
    """Select primary extraction engine based on platform and URL shape."""
    if engine_hint in ("YT_DLP", "GALLERY_DL", "DIRECT", "OPENGRAPH"):
        return engine_hint

    parsed = urlparse(url)
    path = parsed.path.lower()

    if platform == "DISCORD" and ("cdn.discordapp.com" in (parsed.hostname or "").lower() or "media.discordapp.net" in (parsed.hostname or "").lower()):
        return "DIRECT"
    if platform == "LINE":
        return "OPENGRAPH"
    if platform == "BLUESKY":
        return "ATPROTO"
    if platform == "INSTAGRAM":
        if "/p/" in path or "/stories/" in path:
            return "GALLERY_DL"
        return "YT_DLP"
    if platform == "TIKTOK":
        if "/photo/" in path:
            return "GALLERY_DL"
        return "YT_DLP"
    if platform == "REDDIT":
        if "i.redd.it" in (parsed.hostname or "").lower() or "/gallery/" in path:
            return "GALLERY_DL"
        return "YT_DLP"
    if platform == "X":
        if "/photo/" in path:
            return "GALLERY_DL"
        return "YT_DLP"
    if platform == "THREADS":
        return "YT_DLP"
    return "YT_DLP"


def check_discord_expiry(url: str) -> int | None:
    """
    Validate Discord signed CDN `ex=` hex timestamp.
    Returns expiration epoch ms if present, or raises EXPIRED_CDN if already elapsed.
    """
    parsed = urlparse(url)
    qs = parse_qs(parsed.query)
    ex_values = qs.get("ex")
    if not ex_values:
        return None
    try:
        exp_seconds = int(ex_values[0], 16)
    except ValueError:
        return None
    if time.time() >= exp_seconds:
        raise GrabExtractorError(
            code="EXPIRED_CDN",
            message="Discord CDN signature (ex=) has expired. Re-share the attachment from Discord.",
            platform="DISCORD",
            retryable=False,
            http_status=410,
        )
    return exp_seconds * 1000


def upgrade_x_image_orig(url: str) -> str:
    """Rewrite X/Twitter pbs.twimg.com media URLs to request ?name=orig."""
    parsed = urlparse(url)
    host = (parsed.hostname or "").lower()
    if "pbs.twimg.com" not in host:
        return url
    qs = parse_qs(parsed.query, keep_blank_values=True)
    qs["name"] = ["orig"]
    flat = {k: v[0] if isinstance(v, list) and v else v for k, v in qs.items()}
    return urlunparse(parsed._replace(query=urlencode(flat)))


def resolve_bluesky_atproto(url: str, timeout_sec: int = 15) -> dict[str, Any] | None:
    """
    Query public Bluesky AppView (`app.bsky.feed.getPostThread`) for HLS .m3u8 videos and full-res images.
    """
    import requests

    parsed = urlparse(url)
    match = _BSKY_POST_RE.match(parsed.path)
    if not match:
        return None

    actor, rkey = match.group(1), match.group(2)
    at_uri = f"at://{actor}/app.bsky.feed.post/{rkey}"
    resp = requests.get(
        "https://public.api.bsky.app/xrpc/app.bsky.feed.getPostThread",
        params={"uri": at_uri, "depth": 0, "parentHeight": 0},
        timeout=timeout_sec,
        headers={"Accept": "application/json", "User-Agent": "Grabem-Android/1.0"},
    )
    if resp.status_code == 404:
        return None
    resp.raise_for_status()
    data = resp.json()
    post = data.get("thread", {}).get("post", {})
    record = post.get("record", {})
    embed = post.get("embed", {})
    author = post.get("author", {})

    handle = author.get("handle")
    title = (record.get("text") or "Bluesky Post").strip()[:140]
    items: list[dict[str, Any]] = []

    embed_type = embed.get("$type", "")
    # Unwrap recordWithMedia if present
    if embed_type.startswith("app.bsky.embed.recordWithMedia"):
        embed = embed.get("media", {})
        embed_type = embed.get("$type", "")

    if embed_type.startswith("app.bsky.embed.video") and embed.get("playlist"):
        playlist_url = embed["playlist"]
        thumb = embed.get("thumbnail")
        items.append({
            "item_index": 0,
            "media_type": "VIDEO",
            "thumbnail_url": thumb,
            "duration_ms": None,
            "formats": [{
                "format_id": "hls_best",
                "quality_label": "HLS Video (MP4)",
                "ext": "mp4",
                "mime_type": "video/mp4",
                "width": (embed.get("aspectRatio") or {}).get("width"),
                "height": (embed.get("aspectRatio") or {}).get("height"),
                "estimated_bytes": None,
                "requires_muxing": True,
                "direct_url": playlist_url,
            }],
        })
    elif embed_type.startswith("app.bsky.embed.images"):
        for idx, img in enumerate(embed.get("images", [])):
            fullsize = img.get("fullsize")
            if not fullsize:
                continue
            items.append({
                "item_index": idx,
                "media_type": "IMAGE",
                "thumbnail_url": img.get("thumb") or fullsize,
                "duration_ms": None,
                "formats": [{
                    "format_id": f"orig_{idx}",
                    "quality_label": "Original Image",
                    "ext": "jpg",
                    "mime_type": "image/jpeg",
                    "width": (img.get("aspectRatio") or {}).get("width"),
                    "height": (img.get("aspectRatio") or {}).get("height"),
                    "estimated_bytes": None,
                    "requires_muxing": False,
                    "direct_url": fullsize,
                }],
            })

    if not items:
        return None

    return {
        "platform": "BLUESKY",
        "engine_used": "DIRECT",
        "canonical_url": url,
        "title": title,
        "author": f"@{handle}" if handle else None,
        "thumbnail_url": items[0].get("thumbnail_url"),
        "is_carousel": len(items) > 1,
        "items": items,
        "slideshow_audio": None,
    }


def resolve_opengraph_fallback(url: str, platform: str, timeout_sec: int = 15) -> dict[str, Any] | None:
    """Extract og:video / og:image / JSON-LD metadata for public pages, following HTTP redirects."""
    import requests

    try:
        resp = requests.get(
            url,
            timeout=timeout_sec,
            allow_redirects=True,
            headers={
                "User-Agent": "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
                "Accept": "text/html,application/xhtml+xml",
            },
        )
    except requests.RequestException:
        return None
    if resp.status_code in (401, 403):
        raise GrabExtractorError("AUTH_REQUIRED", f"{platform} requires login.", platform=platform, http_status=resp.status_code)
    if resp.status_code >= 400:
        return None

    tags: dict[str, str] = {}
    body = (resp.text or "")[:250_000]
    for k, v in _OG_TAG_RE.findall(body):
        tags.setdefault(k.lower(), html.unescape(v))
    for v, k in _OG_TAG_REV_RE.findall(body):
        tags.setdefault(k.lower(), html.unescape(v))

    video_url = (
        tags.get("og:video:secure_url")
        or tags.get("og:video:url")
        or tags.get("og:video")
    )
    if not video_url:
        m_vid = re.search(r'"contentUrl"\s*:\s*"(https?://[^"]+\.(?:mp4|m3u8)[^"]*)"', body, re.IGNORECASE)
        if m_vid:
            video_url = html.unescape(m_vid.group(1).replace("\\/", "/"))
    image_url = tags.get("og:image")
    title = (tags.get("og:title") or f"{platform.title()} Post").strip()

    items: list[dict[str, Any]] = []
    if video_url:
        items.append({
            "item_index": 0,
            "media_type": "VIDEO",
            "thumbnail_url": image_url,
            "duration_ms": None,
            "formats": [{
                "format_id": "og_video",
                "quality_label": "Video (MP4)",
                "ext": "mp4",
                "mime_type": "video/mp4",
                "width": None,
                "height": None,
                "estimated_bytes": None,
                "requires_muxing": False,
                "direct_url": video_url,
            }],
        })
    elif image_url:
        items.append({
            "item_index": 0,
            "media_type": "IMAGE",
            "thumbnail_url": image_url,
            "duration_ms": None,
            "formats": [{
                "format_id": "og_image",
                "quality_label": "Image",
                "ext": "jpg",
                "mime_type": "image/jpeg",
                "width": None,
                "height": None,
                "estimated_bytes": None,
                "requires_muxing": False,
                "direct_url": image_url,
            }],
        })

    if not items:
        return None

    return {
        "platform": platform,
        "engine_used": "DIRECT",
        "canonical_url": url,
        "title": title,
        "author": None,
        "thumbnail_url": image_url,
        "is_carousel": False,
        "items": items,
        "slideshow_audio": None,
    }
