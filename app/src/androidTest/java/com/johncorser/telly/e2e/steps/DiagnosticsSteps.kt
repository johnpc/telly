package com.johncorser.telly.e2e.steps

import android.content.ClipboardManager
import androidx.compose.ui.test.hasText
import com.johncorser.telly.core.ServiceLocator
import com.johncorser.telly.e2e.PlaybackDriver
import com.johncorser.telly.e2e.TellyWorld
import com.johncorser.telly.e2e.fixtures.FixtureServer
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/**
 * Steps for the playlist-diagnostics slice: staging the failures a real
 * provider shows, and reading back what the app did with them.
 */
class DiagnosticsSteps(
    private val world: TellyWorld,
    private val driver: PlaybackDriver,
) {
    @Given("the playlist server rejects requests with HTTP {int}")
    fun serverRejects(code: Int) {
        assertEquals("only 403 is staged by the fixture host", HTTP_FORBIDDEN, code)
        FixtureServer.playlistResponse = FixtureServer.PlaylistResponse.FORBIDDEN
    }

    @Given("the playlist server answers with a login page")
    fun serverServesLoginPage() {
        FixtureServer.playlistResponse = FixtureServer.PlaylistResponse.LOGIN_PAGE
    }

    @Given("the playlist server answers with an empty body")
    fun serverServesNothing() {
        FixtureServer.playlistResponse = FixtureServer.PlaylistResponse.EMPTY
    }

    /** The row summary is rebuilt from Room, so wait for the stamp to land. */
    @Then("the {string} row eventually shows {string}")
    fun rowEventuallyShows(
        title: String,
        value: String,
    ) {
        driver.awaitCondition("the \"$title\" row shows \"$value\"") {
            world.nodeCount(hasText(title)) > 0 && world.nodeCount(hasText(value, substring = true)) > 0
        }
    }

    @Then("the playlist still has {int} channels")
    fun playlistStillHasChannels(count: Int) {
        val stored = runBlocking { ServiceLocator.playlistRepository(world.targetContext).playlists.first() }
        assertEquals(count, stored.single().playlist.channels.size)
    }

    @Then("the diagnostics report is on the clipboard")
    fun reportOnClipboard() {
        assertTrue("the report is on the clipboard", clipboardText().contains("telly playlist diagnostics"))
    }

    @Then("the diagnostics report contains no credentials")
    fun reportHasNoCredentials() {
        val report = clipboardText()
        assertFalse(report, report.contains("password="))
        assertFalse(report, report.contains("username="))
    }

    /** The clipboard is written on the main thread (a TV's clipboard service is main-thread-only). */
    private fun clipboardText(): String {
        var text = ""
        world.compose.runOnIdle {
            val clipboard = world.targetContext.getSystemService(ClipboardManager::class.java)
            text = clipboard?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        }
        return text
    }

    private companion object {
        const val HTTP_FORBIDDEN = 403
    }
}
