package com.johncorser.telly.e2e

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.johncorser.telly.MainActivity
import com.johncorser.telly.core.ServiceLocator
import com.johncorser.telly.core.db.TellyDatabase
import com.johncorser.telly.e2e.fixtures.FixtureServer
import com.johncorser.telly.features.settings.MediaStoreBackupDocuments
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared per-scenario state + the primitive gestures every step builds on:
 * launching the real MainActivity, injecting D-pad key events, and querying
 * the rendered Compose semantics. One instance per scenario (picocontainer).
 */
class TellyWorld(
    val composeHolder: ComposeRuleHolder,
) {
    val compose: ComposeTestRule get() = composeHolder.composeRule
    val device: UiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    val targetContext: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private var scenario: ActivityScenario<MainActivity>? = null

    fun launchApp() {
        if (scenario == null) {
            scenario = ActivityScenario.launch(MainActivity::class.java)
            trackImeAnimations()
        }
    }

    // ---- IME -----------------------------------------------------------------

    /** IME inset animations currently running in the app window (API 30+). */
    private val imeAnimations = AtomicInteger(0)

    /**
     * Counts the window's running IME inset animations so steps can wait for
     * the keyboard to SETTLE before asking for the opposite state. Issue #18:
     * a hide issued while a show was still animating (the field had just
     * restarted its input connection) left both animations cancelled-but-
     * unfinished for the system's 5-10 s timeout, and Compose stayed non-idle
     * the whole time — the toast window and Espresso's 26 s idle limit both
     * expired. Below API 30 there are no inset animations to track.
     */
    private fun trackImeAnimations() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        imeAnimations.set(0)
        scenario?.onActivity { activity ->
            activity.window.decorView.setWindowInsetsAnimationCallback(
                object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                    override fun onPrepare(animation: WindowInsetsAnimation) {
                        if (animation.typeMask and WindowInsets.Type.ime() != 0) imeAnimations.incrementAndGet()
                    }

                    override fun onProgress(
                        insets: WindowInsets,
                        running: MutableList<WindowInsetsAnimation>,
                    ): WindowInsets = insets

                    override fun onEnd(animation: WindowInsetsAnimation) {
                        if (animation.typeMask and WindowInsets.Type.ime() != 0) imeAnimations.decrementAndGet()
                    }
                },
            )
        }
    }

    /** No IME inset animation is in flight (always true below API 30). */
    fun imeSettled(): Boolean = imeAnimations.get() <= 0

    fun relaunchApp() {
        scenario?.close()
        scenario = null
        launchApp()
    }

    fun closeApp() {
        scenario?.close()
        scenario = null
    }

    /** Wipes Room + prefs and drops the ServiceLocator singletons. */
    fun resetAppState() {
        closeApp()
        resetServiceLocatorField("database") { (it as? TellyDatabase)?.close() }
        resetServiceLocatorField("settings") {}
        targetContext.deleteDatabase("telly.db")
        listOf("telly-settings", "telly", "telly-search").forEach { name ->
            targetContext.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        // Shared storage outlives app data by design; scenarios must not. The
        // store can only delete files this install owns; a previous install's
        // orphan needs the shell user (same rights as `adb shell`, which the
        // CI script also uses before each leg).
        runCatching { MediaStoreBackupDocuments(targetContext).delete() }
        runCatching { device.executeShellCommand("rm -rf /sdcard/Documents/telly") }
    }

    private fun resetServiceLocatorField(
        name: String,
        onValue: (Any?) -> Unit,
    ) {
        val field = ServiceLocator::class.java.getDeclaredField(name)
        field.isAccessible = true
        onValue(field.get(ServiceLocator))
        field.set(ServiceLocator, null)
    }

    // ---- keys ---------------------------------------------------------------

    fun pressKey(
        keyCode: Int,
        times: Int = 1,
    ) {
        repeat(times) {
            compose.waitForIdle()
            injectKey(keyCode)
        }
        compose.waitForIdle()
    }

    /**
     * Injects one key and insists the input system ACCEPTED it. UiAutomator
     * reports false when the injection is refused or times out (a cold
     * emulator's system_server input-dispatch stall right after boot, the
     * window still re-focusing after the IME closed) — the one key that used
     * to vanish and leave a scenario waiting 30 s for a screen that never
     * came. A refused key is re-injected until accepted or the step's
     * timeout passes; every retry is logged so the rate stays observable.
     */
    private fun injectKey(keyCode: Int) {
        val deadline = SystemClock.uptimeMillis() + DEFAULT_TIMEOUT_MS
        var attempt = 0
        while (!device.pressKeyCode(keyCode)) {
            attempt++
            Log.w(TAG, "key $keyCode refused by the input system (attempt $attempt); re-injecting")
            check(SystemClock.uptimeMillis() < deadline) { "key $keyCode was never accepted by the input system" }
            SystemClock.sleep(KEY_RETRY_MS)
        }
    }

    /** Hold DPAD-center: down, auto-repeats while held, then release. */
    fun longPressOk() = longPressKey(KeyEvent.KEYCODE_DPAD_CENTER)

    /**
     * Hold any key the way a remote does: down, the first auto-repeat after
     * Android's 500 ms key-repeat timeout, 50 ms repeats, then release ~0.4 s
     * later. The UI must RUN between the events — the Compose test clock only
     * advances inside [ComposeTestRule.waitForIdle], so a plain sleep froze
     * composition for the whole hold and the release always reached the
     * node that saw the press. On a real device the hold's sheet composes
     * and takes focus mid-hold and the release lands THERE (issue #14).
     */
    fun longPressKey(keyCode: Int) {
        compose.waitForIdle()
        val downTime = SystemClock.uptimeMillis()
        injectHeld(heldEvent(downTime, KeyEvent.ACTION_DOWN, repeat = 0, keyCode = keyCode))
        settleHeld(KEY_REPEAT_TIMEOUT_MS)
        repeat(LONG_PRESS_REPEATS) { index ->
            injectHeld(heldEvent(downTime, KeyEvent.ACTION_DOWN, repeat = index + 1, keyCode = keyCode))
            settleHeld(KEY_REPEAT_DELAY_MS)
        }
        injectHeld(heldEvent(downTime, KeyEvent.ACTION_UP, repeat = 0, keyCode = keyCode))
        compose.waitForIdle()
    }

    /** Let composition catch up with a held key, then wait out the repeat interval. */
    private fun settleHeld(intervalMs: Long) {
        compose.waitForIdle()
        SystemClock.sleep(intervalMs)
    }

    /** UiAutomation reports whether the system accepted each held event; refusals are logged. */
    private fun injectHeld(event: KeyEvent) {
        val accepted = InstrumentationRegistry.getInstrumentation().uiAutomation.injectInputEvent(event, true)
        if (!accepted) {
            Log.w(TAG, "held key ${event.keyCode} action=${event.action} repeat=${event.repeatCount} refused")
        }
    }

    private fun heldEvent(
        downTime: Long,
        action: Int,
        repeat: Int,
        keyCode: Int,
    ): KeyEvent = KeyEvent(downTime, SystemClock.uptimeMillis(), action, keyCode, repeat)

    // ---- semantics ----------------------------------------------------------

    fun nodeCount(
        matcher: SemanticsMatcher,
        unmerged: Boolean = false,
    ): Int = compose.onAllNodes(matcher, useUnmergedTree = unmerged).fetchSemanticsNodes(false).size

    fun waitFor(
        matcher: SemanticsMatcher,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        atLeast: Int = 1,
        unmerged: Boolean = false,
    ) {
        if (nodeCount(matcher, unmerged) < atLeast) scrollTowards(matcher)
        compose.waitUntil("expected >=$atLeast of ${matcher.description}", timeoutMs) {
            nodeCount(matcher, unmerged) >= atLeast
        }
    }

    /** Lazy lists on a 540 dp TV only compose visible rows: scroll to reveal. */
    private fun scrollTowards(matcher: SemanticsMatcher) {
        val scrollable = SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)
        repeat(nodeCount(scrollable)) { index ->
            val found =
                runCatching {
                    compose.onAllNodes(scrollable)[index].performScrollToNode(matcher)
                }.isSuccess
            if (found) return
        }
    }

    fun waitForGone(
        matcher: SemanticsMatcher,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        unmerged: Boolean = false,
    ) {
        compose.waitUntil("expected none of ${matcher.description}", timeoutMs) { nodeCount(matcher, unmerged) == 0 }
    }

    fun waitForText(
        text: String,
        substring: Boolean = false,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ) = waitFor(hasText(text, substring = substring), timeoutMs)

    /** Moves real focus to the node showing [text], then presses OK. */
    fun select(text: String) {
        focus(text)
        pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    /** [select], scoped under the node tagged [tag] (overlaid sheets reuse row texts). */
    fun selectWithin(
        tag: String,
        text: String,
    ) {
        focusMatching(hasText(text) and hasAnyAncestor(hasTestTag(tag)))
        pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    fun focus(text: String) = focusMatching(hasText(text).or(hasContentDescription(text)))

    /**
     * Picks a quick-bar slot the way a remote does: D-pad RIGHT until the
     * slot has focus, then OK. Every key press re-arms the bar's 5 s
     * auto-hide (keepAlive is wired to key-down); a semantic RequestFocus
     * never does, so under heavy jank the bar used to vanish between the
     * focus request and the OK, leaving the step waiting 30 s on a slot
     * that was gone.
     */
    fun selectQuickBarSlot(text: String) {
        val labelled = hasText(text).or(hasContentDescription(text))
        val slot = labelled and SemanticsMatcher.keyIsDefined(SemanticsActions.RequestFocus)
        waitFor(slot)
        repeat(QUICK_BAR_SLOTS) {
            if (nodeCount(slot and isFocused()) > 0) {
                pressKey(KeyEvent.KEYCODE_DPAD_CENTER)
                return
            }
            pressKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        error("quick-bar slot '$text' never took focus")
    }

    private fun focusMatching(labelled: SemanticsMatcher) {
        val focusable = labelled and SemanticsMatcher.keyIsDefined(SemanticsActions.RequestFocus)
        waitFor(focusable)
        requestFocusOn(focusable)
        // Screen transitions can bounce focus right after it lands (e.g. the
        // wizard's editor detach); let that settle and re-take focus once.
        SystemClock.sleep(FOCUS_SETTLE_MS)
        if (nodeCount(focusable and isFocused()) == 0) {
            requestFocusOn(focusable)
            SystemClock.sleep(FOCUS_SETTLE_MS)
        }
        waitFor(focusable and isFocused())
    }

    private fun requestFocusOn(matcher: SemanticsMatcher) {
        compose.onAllNodes(matcher).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        waitFor(matcher and isFocused())
    }

    /** True when two texts render vertically aligned (same visual row). */
    fun rowAligned(
        textA: String,
        textB: String,
    ): Boolean = rowAlignedMatching(hasText(textA), hasText(textB))

    fun rowAlignedMatching(
        matcherA: SemanticsMatcher,
        matcherB: SemanticsMatcher,
    ): Boolean {
        val aBounds = boundsOf(matcherA)
        val bBounds = boundsOf(matcherB)
        return aBounds.any { a -> bBounds.any { b -> a.top < b.bottom && b.top < a.bottom } }
    }

    fun boundsOf(matcher: SemanticsMatcher): List<Rect> =
        compose.onAllNodes(matcher).fetchSemanticsNodes(false).map { it.boundsInRoot }

    /** Matches nodes whose (any) text matches [regex] exactly. */
    fun hasTextMatching(regex: Regex): SemanticsMatcher =
        SemanticsMatcher("text matches $regex") { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { regex.matches(it.text) } == true
        }

    /** True once the activity finished (BACK at the guide root exits). */
    fun appDestroyed(): Boolean = scenario?.state == Lifecycle.State.DESTROYED

    /**
     * True while a shown view in the activity's window asks to keep the
     * screen on — exactly what the window folds into FLAG_KEEP_SCREEN_ON
     * for the system (issue #21: the TV slept mid-playback).
     */
    fun screenHeldAwake(): Boolean {
        var held = false
        scenario?.onActivity { activity -> held = holdsScreen(activity.window.decorView) }
        return held
    }

    private fun holdsScreen(view: View): Boolean {
        if (!view.isShown) return false
        if (view.keepScreenOn) return true
        return view is ViewGroup && (0 until view.childCount).any { holdsScreen(view.getChildAt(it)) }
    }

    /** True while the soft keyboard covers the activity (first IME show lags). */
    fun imeVisible(): Boolean {
        var visible = false
        scenario?.onActivity { activity ->
            visible = activity.window.decorView.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true
        }
        return visible
    }

    /**
     * Hides the soft keyboard in-process. Never dispatch BACK for this: the
     * visibility check races the IME's own hide animation, and a BACK that
     * lands after the keyboard is gone reaches the app instead — popping the
     * settings pane whose content the next step asserts on (the epg-data
     * add-source scenario failed exactly this way on tv34).
     */
    fun hideIme() {
        scenario?.onActivity { activity ->
            activity.window.decorView.windowInsetsController?.hide(WindowInsets.Type.ime())
        }
    }

    /** Rewrites dev-server fixture URLs/hosts to the embedded server's. */
    fun mapFixtureText(text: String): String = FixtureServer.mapHost(text)

    companion object {
        const val DEFAULT_TIMEOUT_MS = 30_000L
        private const val LONG_PRESS_REPEATS = 8
        private const val KEY_REPEAT_TIMEOUT_MS = 500L
        private const val KEY_REPEAT_DELAY_MS = 50L
        private const val FOCUS_SETTLE_MS = 350L
        private const val KEY_RETRY_MS = 100L
        private const val QUICK_BAR_SLOTS = 10
        private const val TAG = "TellyE2E"
    }
}
