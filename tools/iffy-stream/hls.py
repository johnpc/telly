"""Playlists the iffy server hands out: the channel list and live HLS media playlists."""

from __future__ import annotations

import source as src

WINDOW = 3

# (channel name, profile text, stream file). One row per catalog scenario so a
# real device can tune through every fault with CH+/CH-.
CHANNELS: list[tuple[str, str, str]] = [
    ("Clean (burst)", "clean", "stream.ts"),
    ("Realtime pacing", "realtime", "stream.ts"),
    ("Realtime + 5 s preroll", "realtime;preroll=5", "stream.ts"),
    ("Slow ramp", "slow-ramp", "stream.ts"),
    ("Stall 5 s at 10 s", "stall;at=10;for=5", "stream.ts"),
    ("Stall 25 s at 10 s", "stall;at=10;for=25", "stream.ts"),
    ("Drop at 10 s", "drop", "stream.ts"),
    ("Reset at 10 s", "reset", "stream.ts"),
    ("Dead connection", "dead", "stream.ts"),
    ("Empty body", "eof", "stream.ts"),
    ("Slow TTFB 5 s", "slow-ttfb", "stream.ts"),
    ("503 once then OK", "fail-first", "stream.ts"),
    ("503 forever", "fail-first;n=1000", "stream.ts"),
    ("Redirect to edge", "redirect+realtime", "stream.ts"),
    ("Wrong content-type", "wrong-type+realtime", "stream.ts"),
    ("Unaligned TS", "unaligned+realtime", "stream.ts"),
    ("Shield provider (all three)", "redirect+wrong-type+unaligned+realtime", "stream.ts"),
    ("Starve 0.7x", "starve", "stream.ts"),
    ("HLS clean", "clean", "index.m3u8"),
    ("HLS segment 404", "hls-404", "index.m3u8"),
    ("HLS stale 15 s", "hls-stale", "index.m3u8"),
    ("HLS stall 25 s", "stall;at=4;for=25", "index.m3u8"),
]


def playlist_m3u(base: str) -> str:
    lines = ["#EXTM3U"]
    for n, (name, profile, stream) in enumerate(CHANNELS, start=1):
        lines.append(f'#EXTINF:-1 tvg-id="iffy{n}" tvg-chno="{n}" group-title="Iffy",{name}')
        lines.append(f"{base}/iffy/{profile}/{stream}")
    return "\n".join(lines) + "\n"


def media_playlist(media: src.Source, elapsed_s: float) -> str:
    """A live playlist that has been running for ``elapsed_s`` seconds.

    The first request already sees a full ``WINDOW`` (a real origin has been
    running before the viewer tunes); a one-segment start made Media3 starve
    2 s into every HLS tune and hid the staged fault behind the fixture's own
    rebuffer.
    """
    newest = int(elapsed_s // media.segment_s) + WINDOW - 1
    first = max(0, newest - WINDOW + 1)
    lines = [
        "#EXTM3U",
        "#EXT-X-VERSION:3",
        f"#EXT-X-TARGETDURATION:{int(media.segment_s)}",
        f"#EXT-X-MEDIA-SEQUENCE:{first}",
    ]
    for seq in range(first, newest + 1):
        lines += [f"#EXTINF:{media.segment_s:.1f},", f"seg-{seq}.ts"]
    return "\n".join(lines) + "\n"
