package com.johncorser.telly.e2e.steps

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import com.johncorser.telly.e2e.PlaybackDriver
import com.johncorser.telly.e2e.TellyWorld
import com.johncorser.telly.e2e.fixtures.FixturePlan
import com.johncorser.telly.e2e.fixtures.IffyRoutes
import com.johncorser.telly.features.player.PlaybackSessionLog
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail

/**
 * Steps for e2e/features/playback/stream-resilience.feature. Every budget is
 * measured from a real observation, never a fixed sleep: the tune is the OK
 * press, "playback starts" is the engine's first rendered frame of THIS
 * stream (PlaybackSessionLog), the stall is the spinner appearing after
 * playback ran, the reconnect is the "Reconnecting n/N" pill appearing.
 * Only the "never shows" absence checks hold for a fixed window.
 */
class ResilienceSteps(
    private val world: TellyWorld,
    private val driver: PlaybackDriver,
) {
    private var tunedAtMs = 0L
    private var reconnectAtMs = 0L
    private var pillSeen = false

    @Given("the channel {string} streams through the {string} fault profile")
    fun channelStreamsThrough(
        name: String,
        profile: String,
    ) {
        val alias = requireNotNull(FixturePlan.channelNamed(name).iffyAlias) { "$name is not a fault-profile channel" }
        IffyRoutes.bind(alias, profile)
    }

    /** OK on the panel row; the clock starts at the accepted key, not at the overlay. */
    @When("I tune to {string}")
    fun tuneTo(name: String) {
        driver.openPanel()
        driver.focusRow(name)
        world.pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
        markTuned(name)
    }

    @When("I zap up to channel {int} {string}")
    fun zapUpTo(
        number: Int,
        name: String,
    ) {
        world.pressKey(KeyEvent.KEYCODE_CHANNEL_UP)
        markTuned(name)
        driver.assertZapOverlayShows(number, name)
    }

    /** OK on the Retry card; the tune clock restarts because Retry IS a new tune. */
    @When("I retry playback")
    fun retryPlayback() {
        world.select("Retry")
        tunedAtMs = SystemClock.uptimeMillis()
        pillSeen = false
    }

    private fun markTuned(name: String) {
        tunedAtMs = SystemClock.uptimeMillis()
        pillSeen = false
        driver.currentChannel = FixturePlan.channelNamed(name)
    }

    @Then("playback starts within {int} seconds")
    fun playbackStartsWithin(seconds: Int) {
        val alias = requireNotNull(driver.currentChannel.iffyAlias)
        val description = "first frame of ~$alias within ${seconds}s of the tune"
        awaitBy(tunedAtMs + seconds * MS, description) {
            if (world.nodeCount(pill) > 0) pillSeen = true
            firstFrameRendered(alias)
        }
    }

    private fun firstFrameRendered(alias: String): Boolean {
        val session = PlaybackSessionLog.shared.last.value ?: return false
        return session.streamUrl.contains("/iffy/~$alias/") && session.timeToFirstFrameMs > 0
    }

    @Then("the player shows a buffering spinner within {int} second(s)")
    fun spinnerWithin(seconds: Int) {
        awaitBy(tunedAtMs + seconds * MS, "buffering spinner within ${seconds}s") { spinnerUp() }
    }

    /**
     * The stall = the spinner coming BACK after playback ran: the first-frame
     * probe passes before READY (Media3 renders the first frame while still
     * buffering), so the tune's own spinner must be gone before a reappearing
     * one counts. The pill must follow inside [seconds].
     */
    @Then("the player shows {string} within {int} seconds of the stall")
    fun showsWithinOfStall(
        text: String,
        seconds: Int,
    ) {
        awaitBy(SystemClock.uptimeMillis() + STALL_WAIT_MS, "the tune's own buffering to end") { !spinnerUp() }
        awaitBy(
            SystemClock.uptimeMillis() + STALL_WAIT_MS,
            "the stream to stall (spinner after playback)",
        ) { spinnerUp() }
        val stallAtMs = SystemClock.uptimeMillis()
        val description = "\"$text\" within ${seconds}s of the stall"
        awaitBy(stallAtMs + seconds * MS, description) { world.nodeCount(textLike(text)) > 0 }
        reconnectAtMs = SystemClock.uptimeMillis()
    }

    @Then("the player shows {string} within {int} seconds")
    fun showsWithin(
        text: String,
        seconds: Int,
    ) {
        val description = "\"$text\" within ${seconds}s of the tune"
        awaitBy(tunedAtMs + seconds * MS, description) { world.nodeCount(textLike(text)) > 0 }
        reconnectAtMs = SystemClock.uptimeMillis()
    }

    @Then("playback resumes within {int} seconds of the reconnect")
    fun resumesWithinOfReconnect(seconds: Int) {
        val description = "spinner and pill gone within ${seconds}s of the reconnect"
        awaitBy(reconnectAtMs + seconds * MS, description) { playingNow() }
    }

    @Then("the player shows a playback error with a Retry action within {int} seconds")
    fun errorWithRetryWithin(seconds: Int) {
        awaitBy(tunedAtMs + seconds * MS, "the Retry card within ${seconds}s of the tune") {
            world.nodeCount(hasText("Retry")) > 0 && world.nodeCount(hasText("Playback error")) > 0
        }
    }

    /** Absence assertion: the one place a fixed window is the point. */
    @Then("the player never shows {string} for {int} seconds")
    fun neverShowsFor(
        text: String,
        seconds: Int,
    ) {
        holdFor(seconds * MS) { assertEquals("\"$text\" must not appear", 0, world.nodeCount(textLike(text))) }
    }

    @Then("the player never showed {string}")
    fun neverShowed(text: String) {
        require(text == PILL_TEXT) { "only the Reconnecting pill is tracked while waiting for playback" }
        assertFalse("\"$text\" must not have appeared before playback started", pillSeen)
    }

    @Then("playback does not fail for {int} seconds")
    fun doesNotFailFor(seconds: Int) {
        holdFor(seconds * MS) {
            assertEquals("no reconnect", 0, world.nodeCount(pill))
            assertEquals("no Retry card", 0, world.nodeCount(hasText("Retry")))
        }
    }

    private fun spinnerUp(): Boolean = world.nodeCount(spinner, unmerged = true) > 0

    private fun playingNow(): Boolean {
        if (spinnerUp()) return false
        return world.nodeCount(pill) == 0 && world.nodeCount(hasText("Retry")) == 0
    }

    private fun awaitBy(
        deadlineMs: Long,
        description: String,
        condition: () -> Boolean,
    ) {
        val budget = deadlineMs - SystemClock.uptimeMillis()
        if (budget <= 0 && !runCatching(condition).getOrDefault(false)) {
            fail("Budget already spent waiting for: $description")
        }
        driver.awaitCondition(description, timeoutMs = budget.coerceAtLeast(1)) { condition() }
    }

    private fun holdFor(
        windowMs: Long,
        check: () -> Unit,
    ) {
        val deadline = SystemClock.uptimeMillis() + windowMs
        while (SystemClock.uptimeMillis() < deadline) {
            check()
            SystemClock.sleep(POLL_MS)
            runCatching { world.compose.mainClock.advanceTimeByFrame() }
        }
        check()
    }

    private fun textLike(text: String): SemanticsMatcher = hasText(text, substring = true)

    private val spinner: SemanticsMatcher = hasContentDescription("Buffering")
    private val pill: SemanticsMatcher = hasText(PILL_TEXT, substring = true)

    private companion object {
        const val MS = 1_000L
        const val POLL_MS = 250L
        const val PILL_TEXT = "Reconnecting"

        /** Longest a staged stall takes to become visible (hls-stale: 4 s of playlist + buffered media). */
        const val STALL_WAIT_MS = 30_000L
    }
}
