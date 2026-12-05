# Stream resilience contract

The parity contract for how every telly client (Android `telly`, `telly-apple`
iOS + tvOS, `telly-web`) behaves when the network or the provider misbehaves.
It was written from a real session on the Shield (2026-12-04): a provider that
redirects HTTPS to a plain-HTTP edge, labels MPEG-TS as `video/mp4`, starts
mid-packet, ramps slowly for the first second, paces delivery at exactly
real-time with no head start, and occasionally stops sending for 10-20 s. The
client sat in "buffering" for 30 s before trying again. TiviMate on the same
feed recovered in seconds.

Two halves: the **fault catalog** every fixture server must be able to
produce, and the **client contract** every player must satisfy against it.
Both are enforced by Gherkin acceptance scenarios in each repo (tag
`@stream-resilience`), plus unit tests on the pure policy objects.

## Fault catalog

A fault profile is addressed in the fixture URL path:
`/iffy/<profile>[;key=value;...]/<stream>` where `<stream>` is `stream.ts`
(progressive MPEG-TS, the Xtream default) or `index.m3u8` (HLS). Unknown keys
are an error, not ignored, so a typo cannot silently test the happy path.

| Profile | Server behaviour | Parameters (defaults) |
|---|---|---|
| `clean` | Serves the file as fast as the socket allows. The pre-existing fixture behaviour. | |
| `realtime` | Paces bytes at `rate` x the stream bitrate with `preroll` seconds sent at once first. `rate=1;preroll=0` is the Shield baseline: the player can never bank more than ~1 s. | `rate=1`, `preroll=0` |
| `slow-ramp` | First `ramp` seconds deliver `fraction` of real-time, then 1x. Mirrors the 128 KB first second seen live. | `ramp=1`, `fraction=0.1` |
| `stall` | Real-time pacing; at `at` seconds the server stops sending for `for` seconds on the same connection, then resumes from where it left off. | `at=10`, `for=8` |
| `drop` | Real-time pacing; at `at` seconds the server closes the connection cleanly (EOF). A new request serves normally. | `at=10` |
| `reset` | As `drop`, but the socket is reset (RST) rather than closed. | `at=10` |
| `dead` | Accepts the connection, sends headers, never sends a body byte. | |
| `eof` | `200 OK` with `Content-Length: 0`. | |
| `slow-ttfb` | Headers are delayed `ms` milliseconds, then real-time pacing. | `ms=5000` |
| `fail-first` | The first `n` requests for this stream return `status`; later ones serve normally. Counted per client connection, reset when the profile is reset. | `n=1`, `status=503` |
| `redirect` | `302` to the same profile on a second listener. With `scheme=http` the redirect is cross-protocol (fixture must be reachable over TLS for this one). Follows with `wrong-type`. | `scheme=http`, `hops=1` |
| `wrong-type` | `Content-Type: video/mp4` on an MPEG-TS body. | `type=video/mp4` |
| `unaligned` | Body starts `offset` bytes into a TS packet (sync byte not first). | `offset=4` |
| `starve` | Real-time pacing at `rate` < 1 forever. The player must rebuffer periodically but never hard-fail. | `rate=0.7` |
| `hls-404` | HLS only: segment number `seq` returns 404 once, later requests serve it. | `seq=2` |
| `hls-stale` | HLS only: the media playlist stops advancing after `at` seconds for `for` seconds. | `at=10`, `for=15` |

Profiles compose with `+`: `/iffy/realtime+wrong-type+unaligned/stream.ts` is
the Shield provider exactly. Composition order is irrelevant; conflicting
pacing profiles (`realtime` and `starve`) are rejected.

The reference implementation is `tools/iffy-stream/` (Python 3 stdlib, no
dependencies). It is what you point a real device at. Each repo's hermetic
fixture server implements the same catalog natively:

- `telly`: the e2e MockWebServer dispatcher (`app/src/androidTest/.../e2e/fixtures/Iffy*.kt`;
  the "Iffy One" / "Iffy HLS" fixture channels stream through per-scenario
  aliases `/iffy/~iffy-one/…` that the Gherkin `Given … streams through the
  "<profile>" fault profile` step binds). MockWebServer bodies are
  pre-materialised, so `stall;at>0` is burst-then-silence, and `slow-ramp`,
  `realtime;preroll>0` and `redirect;scheme=https` answer 400 — the feature
  header lists what that leaves unasserted on Android.
- `telly-web`: `e2e/fixtures/serve.mjs`.
- `telly-apple`: the UI-test fixture server.

A fixture implementation is conformant when `tools/iffy-stream/conformance.py
<base-url>` passes against it.

## Client contract

Times are wall clock from the moment the fault is visible to the player.
"Shows" means a user-visible state, not a log line.

| # | Situation | Required behaviour | Budget |
|---|---|---|---|
| C1 | `realtime` tune (first bytes within 0.5 s) | first video frame rendered | <= 4 s |
| C2 | `slow-ramp` | same as C1 | <= 5 s |
| C3 | `stall;for=5` | spinner within 1 s, resumes on the same connection, no reconnect | resumes <= 1 s after data returns |
| C4 | `stall;for=25` | spinner, then an automatic reconnect that is **visible** ("Reconnecting 1/N") | reconnect starts <= 10 s into the stall; playing <= 5 s after data returns |
| C5 | `drop`, `reset`, `eof` mid-stream | automatic reconnect, visible | reconnect starts <= 2 s; playing <= 5 s |
| C6 | `dead` | not an endless spinner: a reconnect attempt, then after the budget an error with a Retry action | first retry <= 10 s; error <= 60 s |
| C7 | `fail-first;n=1;status=503` | silent retry, then plays | <= 6 s |
| C8 | `fail-first;n=20` | error with Retry after the retry budget, naming the status | <= 30 s |
| C9 | `redirect;scheme=http`, `wrong-type`, `unaligned` | plays exactly like `clean` | as C1 |
| C10 | `starve` | rebuffers but never a fatal error; diagnostics name the cause ("source slower than real time") | no error over 90 s |
| C11 | `hls-404` | skips the segment, keeps playing | gap <= one segment |
| C12 | `hls-stale` | reconnect / reload as C4 | as C4 |
| C13 | Any reconnect | backoff 1, 2, 4, 8, 8... s; budget resets after 30 s of stable playback; every attempt logged by the health log | |
| C14 | Any reconnect | the user can zap away or open the menu at any time; a reconnect never blocks input | |

The 30 s buffering grace that existed on Android before this contract is
retired: C4 says a reconnect starts within 10 s of a stall. The rationale for
the old value (do not double-kick a stream that is already in reconnect
backoff) is preserved by C13's backoff, not by waiting.

## Acceptance scenarios

Each repo carries `e2e/features/playback/stream-resilience.feature` with one
scenario per contract row that the platform can honour, using the shared
vocabulary:

```gherkin
Given the channel "News One" streams through the "stall;at=5;for=25" fault profile
When I tune to "News One"
Then playback starts within 4 seconds
And the player shows "Reconnecting" within 10 seconds of the stall
And playback resumes within 5 seconds of the stream returning
```

Platform exceptions are listed, not hidden: for example the web client cannot
observe a TCP reset distinctly from EOF, and Apple cannot play progressive
MPEG-TS without the in-app remuxer, so those rows say so in the feature file's
header comment and in the state-machine catalog.
