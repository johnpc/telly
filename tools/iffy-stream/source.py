"""The MPEG-TS bytes the iffy server serves, and how fast they are meant to play.

Loads a TS file (default: the repo's 60 s news-one fixture) or synthesises a
long test-pattern stream with ffmpeg so scenarios can run for minutes. The
bitrate comes from ffprobe when available, else size / duration.
"""

from __future__ import annotations

import json
import shutil
import subprocess
from dataclasses import dataclass
from pathlib import Path

TS_PACKET = 188
DEFAULT_FIXTURE = Path(__file__).resolve().parents[2] / "e2e/fixtures/streams/news-one.ts"
CACHE = Path.home() / ".cache/iffy-stream"


@dataclass(frozen=True)
class Source:
    data: bytes
    bits_per_second: float
    segment_s: float = 2.0

    @property
    def duration_s(self) -> float:
        return len(self.data) * 8 / self.bits_per_second

    @property
    def segment_bytes(self) -> int:
        raw = int(self.bits_per_second / 8 * self.segment_s)
        return max(TS_PACKET, raw - raw % TS_PACKET)

    @property
    def segment_count(self) -> int:
        return max(1, len(self.data) // self.segment_bytes)

    def segment(self, index: int) -> bytes:
        start = (index % self.segment_count) * self.segment_bytes
        return self.data[start : start + self.segment_bytes]

    def bytes_for(self, seconds: float, rate: float = 1.0) -> int:
        return int(self.bits_per_second / 8 * seconds * rate)


def load(path: Path, duration_hint_s: float | None = None) -> Source:
    data = path.read_bytes()
    if data[:1] != b"\x47":
        raise SystemExit(f"{path} does not start with a TS sync byte")
    bitrate = _probe_bitrate(path) or (len(data) * 8 / (duration_hint_s or 60.0))
    return Source(data, bitrate)


def generate(seconds: int, bitrate_kbps: int = 1500) -> Path:
    """Synthesise a test-pattern TS (testsrc2 carries its own running clock, 440 Hz tone) via ffmpeg."""
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("--generate needs ffmpeg on PATH")
    CACHE.mkdir(parents=True, exist_ok=True)
    out = CACHE / f"pattern-{seconds}s-{bitrate_kbps}k.ts"
    if out.exists():
        return out
    cmd = [
        ffmpeg, "-v", "error", "-y",
        "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30",
        "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000",
        "-t", str(seconds), "-c:v", "libx264", "-preset", "veryfast", "-tune", "zerolatency",
        "-b:v", f"{bitrate_kbps}k", "-maxrate", f"{bitrate_kbps}k", "-bufsize", f"{bitrate_kbps}k",
        "-g", "60", "-c:a", "aac", "-b:a", "128k", "-f", "mpegts", "-muxrate", f"{bitrate_kbps + 300}k", str(out),
    ]
    subprocess.run(cmd, check=True)
    return out


def _probe_bitrate(path: Path) -> float | None:
    ffprobe = shutil.which("ffprobe")
    if not ffprobe:
        return None
    cmd = [ffprobe, "-v", "error", "-show_entries", "format=bit_rate", "-of", "json", str(path)]
    try:
        info = json.loads(subprocess.run(cmd, check=True, capture_output=True, text=True).stdout)
        return float(info["format"]["bit_rate"])
    except (subprocess.CalledProcessError, KeyError, ValueError):
        return None
