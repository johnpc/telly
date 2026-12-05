@stream-resilience
Feature: Stream resilience — reconnect fast, show what is happening, never block the remote
  The Android half of docs/stream-resilience.md: every scenario stages one
  fault profile on the fixture host's /iffy/<profile>/ routes and asserts one
  contract row (C1-C14). "Iffy One" is a progressive MPEG-TS channel and
  "Iffy HLS" a live HLS channel; each scenario binds its fault to the channel
  BEFORE tuning. Budgets are the contract's, measured from the moment the
  fault is visible to the player (the stall = the spinner appearing after
  playback ran; the reconnect = the "Reconnecting n/N" pill appearing).

  What this fixture (MockWebServer 4.12, pre-materialised bodies) CANNOT
  stage, so the rows are not asserted here:
  - C2 `slow-ramp` and `realtime;preroll>0`: one uniform throttle per body,
    no two-phase delivery rate. The route answers 400, never a fake.
  - C3/C4 `stall;at>0` on the SAME connection at real-time pacing: the
    throttle can only deliver `at` seconds as one burst and then go silent
    for `for` seconds. C3 is staged as `stall;at=0;for=5` (headers, then no
    byte for 5 s on the open connection), C4 as the burst form.
  - C5 `reset` as a TCP RST: MockWebServer closes the socket (FIN) half-way
    through a chunked body; the player sees a truncated stream, same path.
  - C5 `eof` "then plays": the profile answers Content-Length: 0 on EVERY
    request (as the reference does), so the row ends in the Retry card.
  - C9 `redirect;scheme=http` cross-protocol: the fixture has no trusted TLS
    listener; the same-scheme 302 hop is staged instead.
  - C10 over 90 s and C13 (backoff values, 30 s budget restore, health log):
    JVM unit tests on ReconnectPolicy / EngineReconnector; here 40 s.

  Background:
    Given the fixture playlist and EPG are served from "http://10.0.2.2:8090"
    And I completed the add-playlist wizard

  # C1: a real-time paced provider with no head start still starts fast.
  Scenario: A real-time paced stream renders its first frame within 4 seconds
    Given the channel "Iffy One" streams through the "realtime" fault profile
    When I tune to "Iffy One"
    Then playback starts within 4 seconds

  # C9: the Shield provider exactly — real-time, labelled video/mp4, mid-packet start.
  Scenario: Wrong content-type and an unaligned TS start play like a clean stream
    Given the channel "Iffy One" streams through the "realtime+wrong-type+unaligned" fault profile
    When I tune to "Iffy One"
    Then playback starts within 4 seconds

  # C9: a 302 to the edge (same scheme; cross-protocol needs TLS, see header).
  Scenario: A redirected stream plays like a clean stream
    Given the channel "Iffy One" streams through the "redirect+realtime" fault profile
    When I tune to "Iffy One"
    Then playback starts within 4 seconds

  # C3: five silent seconds on an open connection are a pause, not a drop.
  Scenario: A short stall shows the spinner and resumes without a reconnect
    Given the channel "Iffy One" streams through the "realtime+stall;at=0;for=5" fault profile
    When I tune to "Iffy One"
    Then the player shows a buffering spinner within 1 second
    And the player never shows "Reconnecting" for 7 seconds
    And playback starts within 10 seconds

  # C4: a long stall gets a VISIBLE reconnect inside 10 s, not 30 s of buffering.
  Scenario: A long stall reconnects visibly within 10 seconds and plays again
    Given the channel "Iffy One" streams through the "stall;at=5;for=25" fault profile
    When I tune to "Iffy One"
    Then playback starts within 4 seconds
    And the player shows "Reconnecting" within 10 seconds of the stall
    And playback resumes within 5 seconds of the reconnect

  # C5: a clean EOF on a live stream is a drop, never "the end".
  Scenario: A dropped connection reconnects within 2 seconds
    Given the channel "Iffy One" streams through the "drop;at=5" fault profile
    When I tune to "Iffy One"
    Then playback starts within 4 seconds
    And the player shows "Reconnecting" within 2 seconds of the stall
    And playback resumes within 5 seconds of the reconnect

  # C5: a connection cut mid-body (truncated chunked stream).
  Scenario: A reset connection reconnects within 2 seconds
    Given the channel "Iffy One" streams through the "reset;at=5" fault profile
    When I tune to "Iffy One"
    Then playback starts within 4 seconds
    And the player shows "Reconnecting" within 2 seconds of the stall
    And playback resumes within 5 seconds of the reconnect

  # C5/C8: an empty body every time — reconnects fast, then says so with Retry.
  Scenario: An empty stream reconnects at once and ends in a Retry card
    Given the channel "Iffy One" streams through the "eof" fault profile
    When I tune to "Iffy One"
    Then the player shows "Reconnecting" within 2 seconds
    And the player shows a playback error with a Retry action within 30 seconds
    And I see "Unplayable stream"

  # C6: a dead connection is never an endless spinner.
  Scenario: A dead connection retries within 10 seconds and offers Retry within 60
    Given the channel "Iffy One" streams through the "dead" fault profile
    When I tune to "Iffy One"
    Then the player shows "Reconnecting" within 10 seconds
    And the player shows a playback error with a Retry action within 60 seconds
    And I see "Connection timed out"
    When I retry playback
    Then the player shows a buffering spinner within 1 second
    And the player shows "Reconnecting" within 10 seconds

  # C7: one 503 is retried silently.
  Scenario: A single 503 is retried silently and the stream plays
    Given the channel "Iffy One" streams through the "fail-first;n=1;status=503" fault profile
    When I tune to "Iffy One"
    Then playback starts within 6 seconds
    And the player never showed "Reconnecting"

  # C8: a provider that keeps answering 503 names the status next to Retry.
  Scenario: A stream that keeps failing with 503 ends in a Retry card naming the status
    Given the channel "Iffy One" streams through the "fail-first;n=20;status=503" fault profile
    When I tune to "Iffy One"
    Then the player shows a playback error with a Retry action within 30 seconds
    And I see "HTTP 503"

  # C10: a source slower than real time rebuffers but is never a fatal error.
  Scenario: A starved stream rebuffers without ever failing
    Given the channel "Iffy One" streams through the "starve;rate=0.7" fault profile
    When I tune to "Iffy One"
    Then playback starts within 6 seconds
    And playback does not fail for 40 seconds

  # C11: one missing HLS segment is skipped without a reconnect.
  Scenario: A 404 segment is retried silently and HLS keeps playing
    Given the channel "Iffy HLS" streams through the "hls-404;seq=2" fault profile
    When I tune to "Iffy HLS"
    Then playback starts within 6 seconds
    And the player never shows "Reconnecting" for 12 seconds

  # C12: a media playlist that stops advancing reconnects like a stall.
  Scenario: A stale HLS playlist reconnects visibly and recovers when it advances again
    Given the channel "Iffy HLS" streams through the "hls-stale;at=4;for=20" fault profile
    When I tune to "Iffy HLS"
    Then playback starts within 6 seconds
    And the player shows "Reconnecting" within 10 seconds of the stall
    And playback resumes within 20 seconds of the reconnect

  # C14: a reconnect never blocks the remote.
  Scenario: Zapping away during a reconnect tunes the next channel at once
    Given the channel "Iffy One" streams through the "dead" fault profile
    When I tune to "Iffy One"
    Then the player shows "Reconnecting" within 10 seconds
    When I zap up to channel 33 "Iffy HLS"
    Then playback starts within 6 seconds
    And no chrome is visible over the video
