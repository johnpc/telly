# iffy-stream

A fault-injecting IPTV provider for resilience testing. Reference implementation
of the fault catalog in [`docs/stream-resilience.md`](../../docs/stream-resilience.md).
Python 3 standard library only.

```sh
# serve the 60 s fixture (loops nothing: scenarios stay inside 60 s)
python3 tools/iffy-stream/server.py --port 8095

# synthesise a 10-minute 1.5 Mbps test pattern (needs ffmpeg) for long soak scenarios
python3 tools/iffy-stream/server.py --port 8095 --generate 600

# prove a fixture server (this one or a repo's hermetic one) implements the catalog
python3 tools/iffy-stream/conformance.py http://127.0.0.1:8095
```

Point a real device at `http://<host>:8095/playlist.m3u`: one channel per
scenario, group "Iffy", so CH+/CH- walks the whole catalog on the couch.

Cross-protocol redirect needs a TLS listener:

```sh
openssl req -x509 -newkey rsa:2048 -nodes -subj /CN=iffy -keyout /tmp/iffy.key -out /tmp/iffy.crt -days 30
python3 tools/iffy-stream/server.py --port 8095 --tls-port 8096 --cert /tmp/iffy.crt --key /tmp/iffy.key
# then https://host:8096/iffy/redirect/stream.ts -> 302 -> http://host:8095/iffy/clean/stream.ts
```

Files: `profiles.py` (grammar, the one parser), `source.py` (TS bytes + bitrate),
`hls.py` (channel list + live playlists), `server.py` (HTTP), `conformance.py`.
