#!/usr/bin/env python3
"""Checks that a fixture server implements the fault catalog (docs/stream-resilience.md).

    python3 tools/iffy-stream/conformance.py http://127.0.0.1:8095

Each check uses short parameters so the whole run takes well under a minute.
Exit code 1 and a FAIL line per unmet expectation. Stdlib only.
"""

from __future__ import annotations

import http.client
import select
import sys
import time
from urllib.parse import urlsplit

TS_SYNC = 0x47


class Client:
    def __init__(self, base: str) -> None:
        parts = urlsplit(base)
        self.host, self.port = parts.hostname or "127.0.0.1", parts.port or 80
        self.scheme = parts.scheme

    def open(self, path: str, timeout: float = 10) -> http.client.HTTPResponse:
        conn = http.client.HTTPConnection(self.host, self.port, timeout=timeout)
        conn.request("GET", path, headers={"User-Agent": "iffy-conformance"})
        return conn.getresponse()

    def read_for(self, resp: http.client.HTTPResponse, seconds: float) -> list[tuple[float, int]]:
        """(elapsed, cumulative bytes) samples every ~100 ms; -1 = reset, -2 = clean EOF."""
        sock = resp.fp.raw._sock  # type: ignore[union-attr]
        start = time.monotonic()
        total, samples = 0, [(0.0, 0)]
        while time.monotonic() - start < seconds:
            ready, _, _ = select.select([sock], [], [], 0.1)
            if not ready:
                samples.append((time.monotonic() - start, total))
                continue
            try:
                chunk = sock.recv(65536)
            except (ConnectionResetError, OSError):
                samples.append((time.monotonic() - start, -1))
                break
            if chunk == b"":
                samples.append((time.monotonic() - start, -2))
                break
            total += len(chunk)
            samples.append((time.monotonic() - start, total))
        return samples


def bitrate_of(client: Client) -> float:
    """Bytes/s the server believes the stream runs at, inferred from clean realtime pacing."""
    resp = client.open("/iffy/realtime/stream.ts")
    s = client.read_for(resp, 4.0)
    resp.close()
    return s[-1][1] / s[-1][0]


def check(name: str, ok: bool, detail: str = "") -> bool:
    print(f"{'PASS' if ok else 'FAIL'} {name}{': ' + detail if detail else ''}")
    return ok


def run(base: str) -> int:
    c = Client(base)
    c.open("/reset").read()
    results: list[bool] = []
    rate = bitrate_of(c)
    results.append(check("realtime paces", rate > 0, f"{rate*8/1e6:.2f} Mbps"))

    resp = c.open("/iffy/realtime;preroll=3/stream.ts")
    first = c.read_for(resp, 0.5)[-1][1]
    resp.close()
    results.append(check("preroll bursts", first > rate * 2, f"{first} B in 0.5 s"))

    resp = c.open("/iffy/slow-ramp;ramp=1;fraction=0.1/stream.ts")
    ramp = c.read_for(resp, 1.0)[-1][1]
    resp.close()
    results.append(check("slow-ramp throttles first second", ramp < rate * 0.4, f"{ramp} B in 1 s"))

    resp = c.open("/iffy/stall;at=1;for=2/stream.ts")
    s = c.read_for(resp, 4.0)
    resp.close()
    at_two = max((b for t, b in s if t <= 2.5), default=0)
    at_end = s[-1][1]
    results.append(check("stall pauses then resumes", at_two < rate * 1.6 and at_end > at_two, f"{at_two}->{at_end}"))

    resp = c.open("/iffy/drop;at=1/stream.ts")
    s = c.read_for(resp, 3.0)
    results.append(check("drop closes cleanly", s[-1][1] == -2 and 0.8 < s[-1][0] < 2.0, f"EOF at {s[-1][0]:.1f} s"))

    resp = c.open("/iffy/reset;at=1/stream.ts")
    s = c.read_for(resp, 3.0)
    results.append(check("reset aborts the socket", s[-1][1] in (-1, -2) and s[-1][0] < 2.0, f"end at {s[-1][0]:.1f} s"))

    resp = c.open("/iffy/dead/stream.ts")
    s = c.read_for(resp, 1.5)
    resp.close()
    results.append(check("dead sends no body", resp.status == 200 and s[-1][1] == 0))

    resp = c.open("/iffy/eof/stream.ts")
    body = resp.read()
    results.append(check("eof is an empty 200", resp.status == 200 and body == b""))

    t0 = time.monotonic()
    resp = c.open("/iffy/slow-ttfb;ms=1500/stream.ts")
    results.append(check("slow-ttfb delays headers", time.monotonic() - t0 >= 1.4, f"{time.monotonic()-t0:.1f} s"))
    resp.close()

    a = c.open("/iffy/fail-first;n=1;status=503/stream.ts")
    a.close()
    b = c.open("/iffy/fail-first;n=1;status=503/stream.ts")
    b.close()
    results.append(check("fail-first 503 then 200", (a.status, b.status) == (503, 200), f"{a.status},{b.status}"))

    resp = c.open("/iffy/redirect/stream.ts")
    loc = resp.getheader("Location") or ""
    resp.close()
    results.append(check("redirect 302 to clean path", resp.status == 302 and "/iffy/clean/stream.ts" in loc, loc))

    resp = c.open("/iffy/wrong-type/stream.ts")
    ctype = resp.getheader("Content-Type")
    resp.close()
    results.append(check("wrong-type header", ctype == "video/mp4", str(ctype)))

    resp = c.open("/iffy/unaligned;offset=4/stream.ts")
    head = resp.read(188 * 3)
    resp.close()
    results.append(check("unaligned start", head[0] != TS_SYNC and head[184] == TS_SYNC))

    resp = c.open("/iffy/clean/index.m3u8")
    p1 = resp.read().decode()
    resp.close()
    time.sleep(2.2)
    resp = c.open("/iffy/clean/index.m3u8")
    p2 = resp.read().decode()
    resp.close()
    results.append(check("hls playlist advances", p1 != p2 and "#EXT-X-MEDIA-SEQUENCE" in p2))

    a = c.open("/iffy/hls-404;seq=0/seg-0.ts")
    a.read()
    b = c.open("/iffy/hls-404;seq=0/seg-0.ts")
    b.read()
    results.append(check("hls-404 once", (a.status, b.status) == (404, 200), f"{a.status},{b.status}"))

    resp = c.open("/iffy/hls-stale;at=0;for=30/index.m3u8")
    s1 = resp.read().decode()
    resp.close()
    time.sleep(2.2)
    resp = c.open("/iffy/hls-stale;at=0;for=30/index.m3u8")
    s2 = resp.read().decode()
    resp.close()
    results.append(check("hls-stale freezes", s1 == s2))

    resp = c.open("/iffy/nope/stream.ts")
    results.append(check("unknown profile is 400", resp.status == 400, str(resp.status)))
    resp.close()

    failed = results.count(False)
    print(f"\n{len(results) - failed}/{len(results)} checks passed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(run(sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8095"))
