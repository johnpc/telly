package com.johncorser.telly.features.playlist

import com.johncorser.telly.features.playlist.db.ChannelEntity

// Row <-> model mapping for RoomPlaylistRepository, split off to hold the
// 100-logic-line file budget; the repository keeps the transactions.

internal fun toM3uChannel(row: ChannelEntity): M3uChannel =
    M3uChannel(
        title = row.source.name,
        streamUrl = row.source.streamUrl,
        tvgId = row.source.tvgId,
        tvgName = null,
        tvgLogo = row.source.logoUrl,
        groupTitle = row.source.groupTitle,
    )

/** A human-readable default playlist name: the URL's last path segment. */
internal fun nameFor(sourceUrl: String): String =
    sourceUrl
        .substringBefore('?')
        .trimEnd('/')
        .substringAfterLast('/')
        .ifBlank { sourceUrl }
