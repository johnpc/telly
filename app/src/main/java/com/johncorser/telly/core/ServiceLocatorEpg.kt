package com.johncorser.telly.core

import android.content.Context
import android.util.Log
import com.johncorser.telly.core.settings.TellySettings
import com.johncorser.telly.features.epg.EpgFetch
import com.johncorser.telly.features.epg.EpgRefresher
import com.johncorser.telly.features.epg.EpgRetention
import com.johncorser.telly.features.epg.RefreshScheduler

/**
 * EPG refresh policy driven live by Settings -> EPG. Failed fetches are
 * logged here (the composition root is where logic meets android.util.Log)
 * so silent guide gaps stay diagnosable.
 */
fun ServiceLocator.epgRefresher(context: Context): EpgRefresher {
    val repository = epgRepository(context)
    val prefs = settingsRepository(context)
    return EpgRefresher(
        playlistDao = database(context).playlistDao(),
        scheduler =
            RefreshScheduler(
                intervalMs = {
                    RefreshScheduler.hoursToMs(prefs.get(TellySettings.EPG_UPDATE_INTERVAL_HOURS))
                },
            ),
        clock = clock,
        fetch =
            EpgFetch(
                // The guide download sends the playlist's own User-Agent.
                refresh = { epgUrl, playlistUrl ->
                    repository.refresh(epgUrl, playlistFetchUserAgentFor(context)(playlistUrl))
                },
                warn = { message, cause -> Log.w(REFRESH_LOG_TAG, message, cause) },
                info = { Log.i(REFRESH_LOG_TAG, it) },
                gate = sharedRefreshGate,
            ),
        retention =
            EpgRetention(
                keepPastMs = { EpgRefresher.daysToMs(prefs.get(TellySettings.EPG_PAST_DAYS_TO_KEEP)) },
                trim = repository::trimEndedBefore,
            ),
        customSources = { playlistUrl -> epgSourceStore(context).forPlaylist(playlistUrl).map { it.url } },
    )
}
