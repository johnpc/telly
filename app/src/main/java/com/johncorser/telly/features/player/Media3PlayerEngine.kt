package com.johncorser.telly.features.player

import android.os.Handler
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.johncorser.telly.features.player.tracks.ExoTrackFacade
import com.johncorser.telly.features.player.tracks.TrackFacade
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Media3-backed [PlayerEngine]. HLS, progressive and raw TS streams are all
 * handled by ExoPlayer's default media source factory (media3-exoplayer-hls
 * is on the classpath); audio focus comes from the audio attributes below.
 * The player instance is reused across channel changes, so the last frame
 * stays on the surface while the next stream tunes (round3 P0 item 2).
 */
class Media3PlayerEngine(
    val player: ExoPlayer,
    private val userAgent: StreamUserAgent? = null,
    override val tracks: TrackFacade = ExoTrackFacade(player),
    override val decoders: DecoderPreferences = DecoderPreferences.NONE,
    private val reconnect: ReconnectPolicy = ReconnectPolicy(),
    // Deferred work posts on the player's own (main) thread; tests inject
    // capturing schedulers so reconnect/watchdog logic runs without a Handler.
    schedulers: EngineSchedulers =
        EngineSchedulers({ d, t -> Handler(player.applicationLooper).postDelayed(t, d) }),
) : PlayerEngine,
    Player.Listener {
    private val mutableState = MutableStateFlow<PlayerState>(PlayerState.Idle)
    private val videoFeed = EngineVideoFeed()
    private val mutablePaused = MutableStateFlow(false)
    private val reconnector =
        EngineReconnector(player, reconnect, schedulers.schedule) { schedulers.telemetry?.note(it) }
    private val watchdog =
        schedulers.watchdog(player, { mutableState.value }, { mutableState.value = reconnector.onStall() })
    private val telemetry = schedulers.telemetry

    /** Collected by [StatsAnalytics] when the schedulers carry a recorder. */
    override val stats: StateFlow<PlaybackSessionSummary> =
        schedulers.stats?.session ?: PlaybackSessionSummary.NONE

    override val state: StateFlow<PlayerState> = mutableState.asStateFlow()
    override val video: StateFlow<VideoDetails?> = videoFeed.video
    override val paused: StateFlow<Boolean> = mutablePaused.asStateFlow()

    init {
        player.addListener(this)
        player.setVideoFrameMetadataListener { presentationTimeUs, _, _, _ ->
            videoFeed.onFrame(presentationTimeUs)
            telemetry?.onVideoFrame()
        }
        watchdog?.start()
    }

    /** Skips a re-load of the same stream (guide <-> fullscreen hand-over). */
    private val active = ActiveStream()

    override fun load(streamUrl: String) {
        if (active.isCurrent(streamUrl, mutableState.value, mutablePaused.value)) return
        active.onLoad(streamUrl)
        mutableState.value = PlayerState.Buffering
        mutablePaused.value = false
        reconnector.reset()
        videoFeed.reset()
        userAgent?.onLoad(streamUrl)
        player.setMediaItem(streamMediaItem(streamUrl))
        player.prepare()
        player.play()
    }

    override fun stop() {
        active.onStop()
        player.stop()
        reconnector.reset()
        mutableState.value = PlayerState.Idle
        mutablePaused.value = false
    }

    override fun release() {
        watchdog?.stop()
        reconnector.reset()
        player.release()
    }

    override fun setMuted(muted: Boolean) {
        player.volume = if (muted) 0f else 1f
    }

    override fun pause() {
        player.pause()
        mutablePaused.value = true
    }

    override fun resume() {
        player.play()
        mutablePaused.value = false
    }

    override fun positionMs(): Long = player.currentPosition

    override fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    /**
     * A retry's own buffering keeps Reconnecting (the pill must not flicker
     * between attempts, and the stall watchdog must not count it); READY
     * arms the budget restore; a LIVE stream's ENDED is a dropped
     * connection, not the end (finite archives, VOD and captures end).
     */
    override fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
            Player.STATE_BUFFERING ->
                if (mutableState.value !is PlayerState.Reconnecting) mutableState.value = PlayerState.Buffering
            Player.STATE_READY -> {
                reconnector.onReady()
                mutableState.value = PlayerState.Playing
                videoFeed.onReady(player)
            }
            Player.STATE_ENDED ->
                mutableState.value = if (player.isCurrentMediaItemLive) reconnector.onDrop() else PlayerState.Ended
            else -> Unit
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        mutableState.value = reconnector.onError(error)
    }

    /** Construction lives in Media3PlayerEngineFactory.kt (`Media3PlayerEngine.create`). */
    companion object
}
