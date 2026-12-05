package com.johncorser.telly.features.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.test.core.app.ApplicationProvider
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Media3PlayerEngineTest {
    private val player = mockk<ExoPlayer>(relaxed = true)
    private val listener = slot<Player.Listener>()
    private val frameListener = slot<VideoFrameMetadataListener>()

    // Reconnect retries are posted through this seam instead of a real Handler,
    // so tests can assert the backoff delay and fire the retry synchronously.
    private val scheduled = mutableListOf<Pair<Long, () -> Unit>>()

    private fun engine(policy: ReconnectPolicy = ReconnectPolicy()): Media3PlayerEngine {
        every { player.addListener(capture(listener)) } just Runs
        every { player.setVideoFrameMetadataListener(capture(frameListener)) } just Runs
        return Media3PlayerEngine(
            player,
            reconnect = policy,
            schedulers = EngineSchedulers({ delayMs, task -> scheduled += delayMs to task }),
        )
    }

    @Test
    fun `load prepares the stream and reports buffering`() {
        val engine = engine()
        assertEquals(PlayerState.Idle, engine.state.value)

        engine.load("http://s/1.ts")

        assertEquals(PlayerState.Buffering, engine.state.value)
        verify {
            player.setMediaItem(any())
            player.prepare()
            player.play()
        }
    }

    @Test
    fun `load records the stream url so requests resolve its user-agent`() {
        every { player.addListener(capture(listener)) } just Runs
        every { player.setVideoFrameMetadataListener(capture(frameListener)) } just Runs
        val userAgent = StreamUserAgent(resolve = { "agent-for:$it" })
        val engine = Media3PlayerEngine(player, userAgent)

        engine.load("http://s/1.m3u8")

        assertEquals("agent-for:http://s/1.m3u8", userAgent.current())
    }

    @Test
    fun `ready playback exposes the stream's video details`() {
        val engine = engine()
        every { player.videoFormat } returns
            Format.Builder().setWidth(1280).setHeight(720).setFrameRate(25f).build()
        every { player.audioFormat } returns Format.Builder().setChannelCount(1).build()

        listener.captured.onPlaybackStateChanged(Player.STATE_BUFFERING)
        assertEquals(PlayerState.Buffering, engine.state.value)

        listener.captured.onPlaybackStateChanged(Player.STATE_READY)

        assertEquals(PlayerState.Playing, engine.state.value)
        assertEquals(VideoDetails(1280, 720, 25f, 1), engine.video.value)
    }

    @Test
    fun `ready without formats still plays with unknown details`() {
        val engine = engine()
        every { player.videoFormat } returns null
        every { player.audioFormat } returns null

        listener.captured.onPlaybackStateChanged(Player.STATE_READY)

        assertEquals(PlayerState.Playing, engine.state.value)
        assertEquals(VideoDetails(0, 0, 0f, 0), engine.video.value)
    }

    @Test
    fun `a TS stream without a container frame rate gets the measured one`() {
        val engine = engine()
        every { player.videoFormat } returns
            Format.Builder().setWidth(1280).setHeight(720).build()
        every { player.audioFormat } returns Format.Builder().setChannelCount(1).build()
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)
        assertEquals(0f, engine.video.value!!.frameRate, 0f)

        val format = Format.Builder().build()
        for (frame in 0..12) {
            frameListener.captured.onVideoFrameAboutToBeRendered(frame * 40_000L, 0L, format, null)
        }

        assertEquals(25f, engine.video.value!!.frameRate, 0.01f)
    }

    @Test
    fun `a container-reported frame rate is never overridden`() {
        val engine = engine()
        every { player.videoFormat } returns
            Format.Builder().setWidth(1280).setHeight(720).setFrameRate(50f).build()
        every { player.audioFormat } returns Format.Builder().setChannelCount(1).build()
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)

        val format = Format.Builder().build()
        for (frame in 0..12) {
            frameListener.captured.onVideoFrameAboutToBeRendered(frame * 40_000L, 0L, format, null)
        }

        assertEquals(50f, engine.video.value!!.frameRate, 0f)
    }

    @Test
    fun `a dropped stream reconnects with backoff before surfacing a hard error`() {
        val engine = engine(ReconnectPolicy(maxAttempts = 2, baseDelayMs = 1_000L))

        listener.captured.onPlaybackStateChanged(Player.STATE_IDLE)
        assertEquals(PlayerState.Idle, engine.state.value)

        listener.captured.onPlayerError(ioError())
        assertEquals(PlayerState.Reconnecting(1, 2), engine.state.value)
        assertEquals(1_000L, scheduled.single().first)

        scheduled.removeAt(0).second() // the scheduled retry re-prepares
        listener.captured.onPlayerError(ioError())
        assertEquals(2_000L, scheduled.single().first)

        scheduled.removeAt(0).second()
        listener.captured.onPlayerError(ioError())
        assertEquals(PlayerState.Error("ERROR_CODE_IO_UNSPECIFIED"), engine.state.value)

        verify(exactly = 2) { player.prepare() }
    }

    @Test
    fun `thirty seconds of stable playback re-arm the reconnect budget`() {
        val engine = engine(ReconnectPolicy(maxAttempts = 1))

        listener.captured.onPlayerError(ioError())
        scheduled.removeAt(0).second()
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)
        assertEquals(PlayerState.Playing, engine.state.value)
        assertEquals(EngineReconnector.STABLE_MS, scheduled.single().first)
        scheduled.removeAt(0).second() // 30 s stable: budget restored

        listener.captured.onPlayerError(ioError())
        assertEquals(PlayerState.Reconnecting(1, 1), engine.state.value)
    }

    @Test
    fun `an error right after READY does not get a fresh budget`() {
        val engine = engine(ReconnectPolicy(maxAttempts = 1))

        listener.captured.onPlayerError(ioError())
        scheduled.removeAt(0).second()
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)

        listener.captured.onPlayerError(ioError())
        assertEquals(PlayerState.Error("ERROR_CODE_IO_UNSPECIFIED"), engine.state.value)
    }

    @Test
    fun `a retry's own buffering keeps the Reconnecting pill up`() {
        val engine = engine()
        listener.captured.onPlayerError(ioError())
        scheduled.removeAt(0).second()

        listener.captured.onPlaybackStateChanged(Player.STATE_BUFFERING)
        assertEquals(PlayerState.Reconnecting(1, 4), engine.state.value)

        listener.captured.onPlaybackStateChanged(Player.STATE_READY)
        assertEquals(PlayerState.Playing, engine.state.value)
    }

    @Test
    fun `a live stream that ends is a drop and reconnects from the edge`() {
        val engine = engine()
        every { player.isCurrentMediaItemLive } returns true

        listener.captured.onPlaybackStateChanged(Player.STATE_ENDED)

        assertEquals(PlayerState.Reconnecting(1, 4), engine.state.value)
        scheduled.single().second()
        verify {
            player.stop()
            player.seekToDefaultPosition()
            player.prepare()
        }
    }

    @Test
    fun `reconnect attempts reach the playback health log`() {
        val lines = mutableListOf<String>()
        every { player.addListener(capture(listener)) } just Runs
        every { player.setVideoFrameMetadataListener(capture(frameListener)) } just Runs
        Media3PlayerEngine(
            player,
            schedulers = EngineSchedulers({ _, _ -> }, telemetry = PlaybackTelemetry({ 0L }) { lines += it }),
        )

        listener.captured.onPlayerError(ioError())

        assertEquals(listOf("reconnect 1/4 in 1000ms: ERROR_CODE_IO_UNSPECIFIED"), lines)
    }

    @Test
    fun `a live-window overrun rejoins the edge before re-preparing`() {
        val engine = engine()

        listener.captured.onPlayerError(
            PlaybackException("behind", null, PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW),
        )
        scheduled.single().second()

        verify {
            player.seekToDefaultPosition()
            player.prepare()
        }
    }

    @Test
    fun `a zap during the reconnect backoff retires the pending retry`() {
        val engine = engine()
        engine.load("http://s/1.ts")
        listener.captured.onPlayerError(ioError())
        assertEquals(PlayerState.Reconnecting(1, 4), engine.state.value)

        engine.load("http://s/2.ts") // the user moved on before the retry fired
        scheduled.removeAt(0).second()

        // Only the two loads prepared; the stale retry never re-prepared stream 2.
        verify(exactly = 2) { player.prepare() }
        assertEquals(PlayerState.Buffering, engine.state.value)
    }

    @Test
    fun `stop retires a pending retry so a backgrounded stream stays stopped`() {
        val engine = engine()
        engine.load("http://s/1.ts")
        listener.captured.onPlayerError(ioError())

        engine.stop()
        scheduled.removeAt(0).second()

        verify(exactly = 1) { player.prepare() }
        assertEquals(PlayerState.Idle, engine.state.value)
    }

    @Test
    fun `release retires a pending retry so it never touches the released player`() {
        val engine = engine()
        engine.load("http://s/1.ts")
        listener.captured.onPlayerError(
            PlaybackException("behind", null, PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW),
        )

        engine.release()
        scheduled.removeAt(0).second()

        verify(exactly = 0) { player.seekToDefaultPosition() }
        verify(exactly = 1) { player.prepare() }
    }

    @Test
    fun `rendered frames and watchdog samples feed the playback telemetry`() {
        val lines = mutableListOf<String>()
        var now = 0L
        val ticks = mutableListOf<Pair<Long, () -> Unit>>()
        every { player.addListener(capture(listener)) } just Runs
        every { player.setVideoFrameMetadataListener(capture(frameListener)) } just Runs
        every { player.isPlaying } returns true
        every { player.currentPosition } returnsMany listOf(1_000L, 1_000L, 4_000L, 4_000L)
        Media3PlayerEngine(
            player,
            schedulers =
                EngineSchedulers(
                    { _, _ -> },
                    stallTicker = { d, t -> ticks += d to t },
                    telemetry = PlaybackTelemetry({ now }) { lines += it },
                ),
        )
        frameListener.captured.onVideoFrameAboutToBeRendered(0L, 0L, Format.Builder().build(), null)

        ticks.removeAt(0).second() // baseline sample
        now = 3_000L
        ticks.removeAt(0).second() // audio advanced, no frame for 3 s

        assertEquals(listOf("VIDEO FROZEN: no frame for 3000ms while audio advances, 0ms buffered"), lines)
    }

    private fun ioError() = PlaybackException("boom", null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)

    @Test
    fun `a finished stream reports Ended`() {
        val engine = engine()

        listener.captured.onPlaybackStateChanged(Player.STATE_ENDED)

        assertEquals(PlayerState.Ended, engine.state.value)
    }

    @Test
    fun `pause and resume drive the player and the paused signal`() {
        val engine = engine()
        assertEquals(false, engine.paused.value)

        engine.pause()
        assertEquals(true, engine.paused.value)

        engine.resume()
        assertEquals(false, engine.paused.value)

        verify {
            player.pause()
            player.play()
        }
    }

    @Test
    fun `load and stop reset the paused signal`() {
        val engine = engine()

        engine.pause()
        engine.load("http://s/1.ts")
        assertEquals(false, engine.paused.value)

        engine.pause()
        engine.stop()
        assertEquals(false, engine.paused.value)
    }

    @Test
    fun `re-loading the stream already playing is a no-op (guide hand-over)`() {
        val engine = engine()
        engine.load("http://s/1.ts")
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)

        engine.load("http://s/1.ts")

        assertEquals(PlayerState.Playing, engine.state.value)
        verify(exactly = 1) { player.setMediaItem(any()) }
    }

    @Test
    fun `a different stream still loads over the playing one`() {
        val engine = engine()
        engine.load("http://s/1.ts")
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)

        engine.load("http://s/2.ts")

        assertEquals(PlayerState.Buffering, engine.state.value)
        verify(exactly = 2) { player.setMediaItem(any()) }
    }

    @Test
    fun `the same stream re-loads after a stop (background resume)`() {
        val engine = engine()
        engine.load("http://s/1.ts")
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)
        engine.stop()

        engine.load("http://s/1.ts")

        assertEquals(PlayerState.Buffering, engine.state.value)
        verify(exactly = 2) { player.setMediaItem(any()) }
    }

    @Test
    fun `a paused stream re-loads so a fresh tune restarts it`() {
        val engine = engine()
        engine.load("http://s/1.ts")
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)
        engine.pause()

        engine.load("http://s/1.ts")

        assertEquals(false, engine.paused.value)
        verify(exactly = 2) { player.setMediaItem(any()) }
    }

    @Test
    fun `stop and release pass through to the player`() {
        val engine = engine()
        engine.load("http://s/1.ts")

        engine.stop()
        assertEquals(PlayerState.Idle, engine.state.value)
        engine.release()

        verify {
            player.stop()
            player.release()
        }
    }

    @Test
    fun `create builds a real audio-focused ExoPlayer`() {
        val engine = Media3PlayerEngine.create(ApplicationProvider.getApplicationContext<Context>())

        assertNotNull(engine.player)
        assertEquals(PlayerState.Idle, engine.state.value)
        assertNull(engine.video.value)
        engine.release()
    }

    @Test
    fun `create wires the track facade with captions off by default`() {
        val engine = Media3PlayerEngine.create(ApplicationProvider.getApplicationContext<Context>())

        assertEquals(
            true,
            engine.player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT),
        )
        assertEquals(0L, engine.tracks.audioOffsetMs.value)
        engine.tracks.setAudioOffsetMs(100)
        assertEquals(100L, engine.tracks.audioOffsetMs.value)
        engine.release()
    }

    @Test
    fun `create without audio focus builds a player too (multiview panes)`() {
        val engine =
            Media3PlayerEngine.create(
                ApplicationProvider.getApplicationContext<Context>(),
                handleAudioFocus = false,
            )

        assertNotNull(engine.player)
        engine.release()
    }

    // Surround-by-default (and its precedence under an explicit user audio
    // pick) lives in ExoTrackFacade; see ExoTrackFacadeTest.

    @Test
    fun `create with passthrough forced builds a player too`() {
        val engine =
            Media3PlayerEngine.create(
                ApplicationProvider.getApplicationContext<Context>(),
                audio = PlayerAudioPrefs(passthrough = { true }),
            )

        assertNotNull(engine.player)
        engine.release()
    }

    @Test
    fun `mute drops the volume to zero and unmute restores it`() {
        val engine = engine()

        engine.setMuted(true)
        engine.setMuted(false)

        verify {
            player.volume = 0f
            player.volume = 1f
        }
    }

    // Stall watchdog: sampling ticks post through their own captured seam.
    private val ticks = mutableListOf<Pair<Long, () -> Unit>>()

    private fun stallEngine(policy: ReconnectPolicy = ReconnectPolicy()): Media3PlayerEngine {
        every { player.addListener(capture(listener)) } just Runs
        every { player.setVideoFrameMetadataListener(capture(frameListener)) } just Runs
        every { player.playWhenReady } returns true
        every { player.currentPosition } returns 42L
        return Media3PlayerEngine(
            player,
            reconnect = policy,
            schedulers =
                EngineSchedulers(
                    schedule = { delayMs, task -> scheduled += delayMs to task },
                    stallTicker = { delayMs, task -> ticks += delayMs to task },
                ),
        )
    }

    /** Baseline sample + the frozen run the detector needs to fire. */
    private fun freezeOut() = repeat(StallDetector.FROZEN_TICKS + 1) { ticks.removeAt(0).second() }

    @Test
    fun `a silently frozen live stream recovers through the reconnect path`() {
        val engine = stallEngine()
        every { player.isCurrentMediaItemLive } returns true
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)

        freezeOut()

        assertEquals(PlayerState.Reconnecting(1, 4), engine.state.value)
        scheduled.last().second() // the recovery drops the wedged pipeline (READY armed the stable timer first)
        verify {
            player.stop()
            player.seekToDefaultPosition()
            player.prepare()
        }
    }

    @Test
    fun `a frozen archive recovers in place without rejoining a live edge`() {
        stallEngine()
        every { player.isCurrentMediaItemLive } returns false
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)

        freezeOut()
        scheduled.last().second()

        verify(exactly = 0) { player.seekToDefaultPosition() }
        verify {
            player.stop()
            player.prepare()
        }
    }

    @Test
    fun `a wedged stream with a spent retry budget surfaces a stalled error`() {
        val engine = stallEngine(policy = ReconnectPolicy(maxAttempts = 0))
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)

        freezeOut()

        assertEquals(PlayerState.Error(PlaybackFailure.STALLED), engine.state.value)
    }

    @Test
    fun `release stops the stall watchdog`() {
        val engine = stallEngine()
        listener.captured.onPlaybackStateChanged(Player.STATE_READY)

        engine.release()
        ticks.removeAt(0).second() // the already-posted tick fires after release

        assertEquals(0, ticks.size) // and does not reschedule
        assertEquals(PlayerState.Playing, engine.state.value)
    }
}
