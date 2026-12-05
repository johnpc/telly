#!/usr/bin/env python3
"""iffy-stream: a fault-injecting IPTV provider for resilience testing.

    python3 tools/iffy-stream/server.py --port 8095 [--generate 600] [--tls-port 8096]

Routes (profiles: docs/stream-resilience.md):
    /playlist.m3u                      one channel per catalog scenario (add it to a real device)
    /iffy/<profile>/stream.ts          progressive MPEG-TS through the fault profile
    /iffy/<profile>/index.m3u8         live HLS (sliding 3-segment window) through the profile
    /iffy/<profile>/seg-<n>.ts         HLS segments
    /reset                             clears fail-first counters and HLS clocks

Stdlib only. One thread per connection; pacing is wall-clock, 100 ms ticks.
"""

from __future__ import annotations

import argparse
import socket
import ssl
import struct
import sys
import threading
import time
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import hls  # noqa: E402
import profiles as pf  # noqa: E402
import source as src  # noqa: E402

TICK_S = 0.1
TS_TYPE = "video/mp2t"


class State:
    """Cross-connection memory: fail-first counters and HLS playlist clocks."""

    def __init__(self, media: src.Source) -> None:
        self.media = media
        self.lock = threading.Lock()
        self.failed: dict[str, int] = {}
        self.hls_started: dict[str, float] = {}
        self.redirect_port: int | None = None
        self.tls_port: int | None = None

    def reset(self) -> None:
        with self.lock:
            self.failed.clear()
            self.hls_started.clear()

    def should_fail(self, key: str, n: int) -> bool:
        with self.lock:
            seen = self.failed.get(key, 0)
            if seen >= n:
                return False
            self.failed[key] = seen + 1
            return True

    def hls_clock(self, key: str, now: float) -> float:
        with self.lock:
            return now - self.hls_started.setdefault(key, now)


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    state: State

    def log_message(self, fmt: str, *args: object) -> None:  # quieter, one line per request
        sys.stderr.write("%s %s\n" % (time.strftime("%H:%M:%S"), fmt % args))

    def do_GET(self) -> None:  # noqa: N802 (http.server API)
        path = self.path.split("?", 1)[0]
        if path == "/playlist.m3u":
            return self.send_text(hls.playlist_m3u(self.base_url()), "audio/x-mpegurl")
        if path == "/reset":
            self.state.reset()
            return self.send_text("reset\n", "text/plain")
        parts = path.split("/")
        if len(parts) != 4 or parts[1] != "iffy":
            return self.send_error(HTTPStatus.NOT_FOUND)
        try:
            profile = pf.parse(parts[2])
        except pf.ProfileError as err:
            return self.send_error(HTTPStatus.BAD_REQUEST, str(err))
        self.serve(profile, parts[3])

    # -- routing ---------------------------------------------------------------

    def serve(self, profile: pf.Profile, name: str) -> None:
        key = f"{profile.text()}/{name}"
        if profile.has("fail-first") and self.state.should_fail(key, int(profile.get("fail-first", "n"))):
            return self.send_error(int(profile.get("fail-first", "status")), "fail-first")
        if profile.has("redirect") and name == "stream.ts":
            return self.redirect(profile)
        if name == "index.m3u8":
            return self.serve_hls_playlist(profile)
        if name.startswith("seg-") and name.endswith(".ts"):
            return self.serve_segment(profile, int(name[4:-3]))
        if name == "stream.ts":
            return self.serve_stream(profile)
        self.send_error(HTTPStatus.NOT_FOUND)

    def redirect(self, profile: pf.Profile) -> None:
        hops = int(profile.get("redirect", "hops"))
        scheme = str(profile.get("redirect", "scheme"))
        rest = profile.without("redirect") if hops <= 1 else profile.text().replace(
            f"hops={hops}", f"hops={hops - 1}"
        )
        port = self.state.tls_port if scheme == "https" and self.state.tls_port else self.state.redirect_port
        host = self.headers.get("Host", "127.0.0.1").split(":")[0]
        self.send_response(HTTPStatus.FOUND)
        self.send_header("Location", f"{scheme}://{host}:{port}/iffy/{rest}/stream.ts")
        self.send_header("Content-Length", "0")
        self.end_headers()

    # -- progressive TS --------------------------------------------------------

    def serve_stream(self, profile: pf.Profile) -> None:
        media = self.state.media
        if profile.has("slow-ttfb"):
            time.sleep(profile.num("slow-ttfb", "ms") / 1000)
        if profile.has("eof"):
            return self.send_text("", TS_TYPE)
        ctype = str(profile.get("wrong-type", "type")) if profile.has("wrong-type") else TS_TYPE
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", ctype)
        self.send_header("Cache-Control", "no-cache")
        self.send_header("Connection", "close")
        self.end_headers()
        if profile.has("dead"):
            return self.hold_open()
        body = media.data[int(profile.get("unaligned", "offset")) :] if profile.has("unaligned") else media.data
        if not profile.paced:
            self.wfile.write(body)
            return
        self.pace(profile, body)

    def hold_open(self) -> None:
        try:
            while True:
                time.sleep(1)
                self.connection.send(b"")  # raises once the client hangs up
        except OSError:
            return

    def pace(self, profile: pf.Profile, body: bytes) -> None:
        media = self.state.media
        sent = media.bytes_for(profile.preroll_s)
        self.wfile.write(body[:sent])
        start = time.monotonic()
        stalled = False
        while sent < len(body):
            elapsed = time.monotonic() - start
            if profile.has("drop") and elapsed >= profile.num("drop", "at"):
                return
            if profile.has("reset") and elapsed >= profile.num("reset", "at"):
                return self.reset_socket()
            if profile.has("stall") and not stalled and elapsed >= profile.num("stall", "at"):
                stalled = True
                time.sleep(profile.num("stall", "for"))
                start += profile.num("stall", "for")
            chunk = media.bytes_for(TICK_S, self.rate_at(profile, elapsed))
            self.wfile.write(body[sent : sent + chunk])
            self.wfile.flush()
            sent += chunk
            time.sleep(TICK_S)

    def rate_at(self, profile: pf.Profile, elapsed: float) -> float:
        rate = profile.rate
        if profile.has("slow-ramp") and elapsed < profile.num("slow-ramp", "ramp"):
            rate *= profile.num("slow-ramp", "fraction")
        return rate

    def reset_socket(self) -> None:
        self.connection.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
        self.connection.close()

    # -- HLS -------------------------------------------------------------------

    def serve_hls_playlist(self, profile: pf.Profile) -> None:
        media = self.state.media
        elapsed = self.state.hls_clock(profile.text(), time.monotonic())
        if profile.has("hls-stale"):
            at, hold = profile.num("hls-stale", "at"), profile.num("hls-stale", "for")
            elapsed = min(elapsed, at) if elapsed < at + hold else elapsed - hold
        self.send_text(hls.media_playlist(media, elapsed), "application/vnd.apple.mpegurl")

    def serve_segment(self, profile: pf.Profile, seq: int) -> None:
        if profile.has("hls-404") and seq == int(profile.get("hls-404", "seq")):
            if self.state.should_fail(f"{profile.text()}/seg-{seq}", 1):
                return self.send_error(HTTPStatus.NOT_FOUND, "hls-404")
        body = self.state.media.segment(seq)
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", TS_TYPE)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if profile.paced:
            return self.pace(profile, body)
        self.wfile.write(body)

    # -- helpers ---------------------------------------------------------------

    def base_url(self) -> str:
        scheme = "https" if isinstance(self.connection, ssl.SSLSocket) else "http"
        return f"{scheme}://{self.headers.get('Host', '127.0.0.1')}"

    def send_text(self, text: str, ctype: str) -> None:
        data = text.encode()
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-cache")
        self.end_headers()
        self.wfile.write(data)


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--port", type=int, default=8095)
    ap.add_argument("--bind", default="0.0.0.0")
    ap.add_argument("--source", type=Path, default=src.DEFAULT_FIXTURE, help="MPEG-TS file to serve")
    ap.add_argument("--generate", type=int, metavar="SECONDS", help="synthesise a test-pattern TS this long (ffmpeg)")
    ap.add_argument("--tls-port", type=int, help="also listen over TLS (self-signed; needs --cert/--key)")
    ap.add_argument("--cert", type=Path)
    ap.add_argument("--key", type=Path)
    args = ap.parse_args()

    path = src.generate(args.generate) if args.generate else args.source
    media = src.load(path)
    Handler.state = State(media)
    Handler.state.redirect_port = args.port
    print(f"source {path.name}: {len(media.data)/1e6:.1f} MB, {media.bits_per_second/1e6:.2f} Mbps, {media.duration_s:.0f} s")

    servers = [ThreadingHTTPServer((args.bind, args.port), Handler)]
    if args.tls_port:
        if not (args.cert and args.key):
            raise SystemExit("--tls-port needs --cert and --key (see README for a one-liner)")
        tls = ThreadingHTTPServer((args.bind, args.tls_port), Handler)
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(args.cert, args.key)
        tls.socket = ctx.wrap_socket(tls.socket, server_side=True)
        Handler.state.tls_port = args.tls_port
        servers.append(tls)
    for s in servers:
        s.daemon_threads = True
        threading.Thread(target=s.serve_forever, daemon=True).start()
        print(f"listening on {s.server_address[0]}:{s.server_address[1]}")
    print(f"playlist: http://<this-host>:{args.port}/playlist.m3u")
    try:
        while True:
            time.sleep(3600)
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
