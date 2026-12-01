package com.johncorser.telly.features.playback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.johncorser.telly.core.ui.TellyScreenDialog
import com.johncorser.telly.core.ui.TellyScreenMenuRow
import com.johncorser.telly.core.ui.rememberFocusSeed
import com.johncorser.telly.features.playlist.db.displayName

/**
 * "Stream info" overlay (quick-bar slot): the tuned channel's stream and
 * what the decoders report — container/codecs, resolution, bitrate, time to
 * first frame, rebuffers, dropped frames and the last PlaybackException
 * code. Rows are focusable so a long line scrolls with the D-pad; BACK
 * closes it (PlaybackKeyPolicy's Pushed handling). The URL is redacted.
 */
@Composable
internal fun PlaybackScreenStreamInfo(viewModel: PlaybackViewModel) {
    val session by viewModel.streamInfo.collectAsState()
    val channel by viewModel.current.collectAsState()
    val seed = rememberFocusSeed()
    TellyScreenDialog(
        title = "Stream info",
        width = 520.dp,
        fill = Color(0xF2161B21),
        corner = 8.dp,
        verticalPadding = 14.dp,
        titleSize = 16.sp,
        titlePadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 10.dp),
    ) {
        val lines = session.copy(channelName = channel?.displayName.orEmpty()).lines()
        Column(Modifier.fillMaxWidth()) {
            LazyColumn(
                Modifier.heightIn(max = MAX_HEIGHT),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(lines) { index, line ->
                    TellyScreenMenuRow(
                        label = line,
                        onClick = {},
                        modifier = seed.modifier(),
                        requestFocus = index == 0,
                        grabYielded = seed.seeded,
                    )
                }
            }
        }
    }
}

private val MAX_HEIGHT = 420.dp
