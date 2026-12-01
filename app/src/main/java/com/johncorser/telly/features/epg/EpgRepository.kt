package com.johncorser.telly.features.epg

import com.johncorser.telly.features.epg.db.ProgramDao
import com.johncorser.telly.features.epg.db.ProgramEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Fetches XMLTV over HTTP (the playlist's url-tvg), streams it through
 * [XmltvParser] and upserts programmes into Room. The parser factory is
 * injected: kxml2 in JVM tests, android.util.Xml on devices.
 */
class EpgRepository(
    private val programDao: ProgramDao,
    private val newParser: () -> XmlPullParser,
    private val client: OkHttpClient = boundedClient(),
    private val storeDescriptions: () -> Boolean = { true },
    /** Per-channel "EPG time offset" (tvgId -> ms); lookups shift by it. */
    private val offsets: Flow<Map<String, Long>> = flowOf(emptyMap()),
    /** Phase log (download / parse / store) so a slow or stuck step is visible. */
    private val trace: (String) -> Unit = {},
) {
    /**
     * Downloads + stores the EPG at [epgUrl]; returns the programme count.
     * [userAgent] is the owning playlist's User-Agent (per-playlist setting >
     * global): providers that gate the playlist on a UA gate the guide on it
     * too, and the request used to send OkHttp's default.
     */
    suspend fun refresh(
        epgUrl: String,
        userAgent: String? = null,
    ): Int =
        withContext(Dispatchers.IO) {
            val request =
                Request
                    .Builder()
                    .url(epgUrl)
                    .apply { userAgent?.let { header("User-Agent", it) } }
                    .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} while downloading EPG")
                }
                trace("EPG $epgUrl: HTTP ${response.code}, parsing")
                val document = XmltvParser.parse(newParser(), CompressedXmltv.reader(response.body?.byteStream()))
                trace("EPG $epgUrl: parsed ${document.programs.size} programmes, storing")
                store(document)
            }
        }

    /**
     * Programmes overlapping [fromMs, toMs) for [tvgIds] — the guide window.
     * Times come back SHIFTED by each channel's "EPG time offset" (Channel
     * options), so the grid, info pane and overlays all move consistently.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun programsFor(
        tvgIds: List<String>,
        fromMs: Long,
        toMs: Long,
    ): Flow<List<ProgramEntity>> =
        offsets.distinctUntilChanged().flatMapLatest { shift ->
            programDao
                .observeWindow(tvgIds, EpgOffsets.queryFrom(fromMs, shift), EpgOffsets.queryTo(toMs, shift))
                .map { EpgOffsets.windowed(it, shift, fromMs, toMs) }
        }

    /** Per-channel now/next at the injected instant [atMs], offsets applied. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun nowNext(
        tvgIds: List<String>,
        atMs: Long,
    ): Flow<Map<String, NowNext>> =
        offsets.distinctUntilChanged().flatMapLatest { shift ->
            programDao
                .observeAiringOrUpcoming(tvgIds, EpgOffsets.queryFrom(atMs, shift))
                .map { NowNextResolver.resolve(EpgOffsets.shifted(it, shift), atMs) }
        }

    /** Trims history; honors Settings -> EPG -> "Past days to keep EPG". */
    suspend fun trimEndedBefore(cutoffMs: Long) = programDao.deleteEndedBefore(cutoffMs)

    /** Every EPG channel id with stored data — the Assign EPG picker. */
    fun channelIds(): Flow<List<String>> = programDao.observeChannelIds()

    /** Replace semantics per refresh: old rows of the refreshed channels go away. */
    private suspend fun store(document: XmltvDocument): Int {
        val keepDescriptions = storeDescriptions()
        val entities =
            document.programs.map { program ->
                ProgramEntity(
                    channelTvgId = program.channelId,
                    startMs = program.startMs,
                    endMs = program.endMs,
                    details = if (keepDescriptions) program.details else program.details.copy(description = null),
                )
            }
        programDao.replaceFor(entities.map { it.channelTvgId }.distinct(), entities)
        return entities.size
    }
}

/**
 * A whole EPG download (connect + body) may take at most [EPG_CALL_TIMEOUT_MIN]
 * minutes: OkHttp's per-read timeout alone lets a trickling server hold the
 * refresh — and every refresh queued behind it — indefinitely.
 */
private fun boundedClient(): OkHttpClient =
    OkHttpClient.Builder().callTimeout(EPG_CALL_TIMEOUT_MIN, TimeUnit.MINUTES).build()

private const val EPG_CALL_TIMEOUT_MIN = 5L
