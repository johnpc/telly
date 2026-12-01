package com.johncorser.telly.features.playlist

import com.johncorser.telly.features.vod.VodClassifier

/**
 * What the parser saw in a body, for the diagnostics report and the
 * "is this even a playlist?" verdict: header present, `#EXTINF` count,
 * live channels / VOD entries / groups parsed, `url-tvg` present, and the
 * first lines (raw; readers redact). [channelCount] counts LIVE entries
 * like the wizard's summary — video-file entries are [vodCount].
 */
data class M3uParseStats(
    val hasHeader: Boolean,
    val extinfCount: Int,
    val channelCount: Int,
    val vodCount: Int,
    val groupCount: Int,
    val hasUrlTvg: Boolean,
    val firstLines: List<String>,
) {
    /** 200 OK but nothing M3U about it (an HTML login page, a JSON error, …). */
    val looksLikePlaylist: Boolean get() = hasHeader || extinfCount > 0

    companion object {
        const val FIRST_LINES = 3

        fun of(
            body: String,
            playlist: M3uPlaylist,
        ): M3uParseStats {
            val lines = body.lineSequence().map(String::trim).filter(String::isNotEmpty)
            val vod = playlist.channels.count { VodClassifier.isVod(it.streamUrl) }
            return M3uParseStats(
                hasHeader = lines.any(M3uParser::isHeader),
                extinfCount = lines.count(M3uParser::isExtInf),
                channelCount = playlist.channels.size - vod,
                vodCount = vod,
                groupCount = playlist.channels.mapNotNull { it.groupTitle?.takeIf(String::isNotBlank) }.distinct().size,
                hasUrlTvg = playlist.epgUrl != null,
                firstLines = lines.take(FIRST_LINES).toList(),
            )
        }
    }
}
