package com.johncorser.telly.features.player

import com.johncorser.telly.features.playlist.UrlRedactor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What one channel's playback session actually did: the stream it played,
 * the formats the decoders reported, how long the first frame took, and the
 * health counters. Rendered by the "Stream info" overlay and embedded in
 * the playlist diagnostics report. [streamUrl] is RAW — every reader prints
 * [redactedUrl].
 */
data class PlaybackSessionSummary(
    val channelName: String = "",
    val streamUrl: String = "",
    val container: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val bitrate: Int = 0,
    /** Time from load to the first rendered frame; 0 = no frame yet. */
    val timeToFirstFrameMs: Long = 0,
    val rebuffers: Int = 0,
    val droppedFrames: Int = 0,
    /** The last `PlaybackException.errorCodeName`, null while clean. */
    val lastErrorCode: String? = null,
) {
    val redactedUrl: String get() = UrlRedactor.redact(streamUrl)

    val resolution: String get() = if (width > 0 && height > 0) "${width}x$height" else UNKNOWN

    val bitrateText: String get() = if (bitrate > 0) "${bitrate / BITS_PER_KBIT} kbps" else UNKNOWN

    val codecs: String get() = listOfNotNull(videoCodec, audioCodec).joinToString(" / ").ifEmpty { UNKNOWN }

    val firstFrameText: String get() = if (timeToFirstFrameMs > 0) "${timeToFirstFrameMs}ms" else UNKNOWN

    /** One "label: value" line per fact, for the overlay and the report. */
    fun lines(): List<String> =
        listOf(
            "Channel: ${channelName.ifEmpty { UNKNOWN }}",
            "Stream: $redactedUrl",
            "Container: ${container ?: UNKNOWN}",
            "Codecs: $codecs",
            "Resolution: $resolution",
            "Bitrate: $bitrateText",
            "Time to first frame: $firstFrameText",
            "Rebuffers: $rebuffers",
            "Dropped frames: $droppedFrames",
            "Last error: ${lastErrorCode ?: "none"}",
        )

    companion object {
        const val UNKNOWN = "—"
        private const val BITS_PER_KBIT = 1_000

        /** The default feed of an engine that collects no statistics (test fakes, panes). */
        val NONE: StateFlow<PlaybackSessionSummary> = MutableStateFlow(PlaybackSessionSummary()).asStateFlow()
    }
}
