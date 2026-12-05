package com.johncorser.telly.features.playback

import com.johncorser.telly.core.settings.InMemoryKeyValueStore
import com.johncorser.telly.core.settings.ParentalControls
import com.johncorser.telly.core.settings.SettingsRepository
import com.johncorser.telly.features.guide.ChannelOptionsDialog
import com.johncorser.telly.features.guide.GuideChannelOptions
import com.johncorser.telly.features.playback.tracks.TrackPickerKind
import com.johncorser.telly.features.player.PlayerState
import com.johncorser.telly.features.player.VideoDetails
import com.johncorser.telly.testutil.testProgram
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackViewModelTest : PlaybackVmHarness() {
    @Test
    fun `the sheet's block row walks pin setup and lands back on the panel`() =
        runTest {
            val parental = ParentalControls(SettingsRepository(InMemoryKeyValueStore()))
            val vm = buildVm(hooks = PlaybackHooks(parental = parental))
            vm.showChannelMenu(dao.channels.value[2])

            vm.menu.onMenuItem(PlayerMenuItem.BLOCK_CHANNEL)
            val dialog = vm.overlay.value as PlaybackOverlay.BlockPin
            assertEquals(BlockPinMode.SETUP, dialog.mode)
            assertEquals(3L, dialog.channel.id)

            vm.menu.submitBlockPin("2468")

            assertTrue(dao.channels.value[2].flags.blocked)
            assertTrue(parental.verifyPin("2468"))
            assertEquals(PlaybackOverlay.Panel, vm.overlay.value)
        }

    @Test
    fun `a wrong block pin keeps the dialog and back cancels to the sheet`() =
        runTest {
            val parental = ParentalControls(SettingsRepository(InMemoryKeyValueStore()))
            parental.setPin("2468")
            val vm = buildVm(hooks = PlaybackHooks(parental = parental))
            vm.showChannelMenu(dao.channels.value[2])
            vm.menu.onMenuItem(PlayerMenuItem.BLOCK_CHANNEL)

            vm.menu.submitBlockPin("1111")
            assertTrue(vm.overlay.value is PlaybackOverlay.BlockPin)
            assertFalse(dao.channels.value[2].flags.blocked)

            assertTrue(vm.onKey(PlaybackKey.BACK))
            assertTrue(vm.overlay.value is PlaybackOverlay.ChannelMenu)
            assertEquals(PlayerMenuItem.BLOCK_CHANNEL, vm.menu.sheetFocus.restore)
        }

    @Test
    fun `tuning a blocked channel from the panel pin-gates before the zap overlay`() =
        runTest {
            val parental = ParentalControls(SettingsRepository(InMemoryKeyValueStore()))
            parental.setPin("2468")
            val blocked = dao.channels.value[2].let { it.copy(flags = it.flags.copy(blocked = true)) }
            dao.channels.value = listOf(dao.channels.value[0], dao.channels.value[1], blocked)
            val vm = buildVm(hooks = PlaybackHooks(parental = parental))
            engine.loaded.clear()

            vm.tuneFromPanel(blocked)
            assertEquals(blocked, vm.blockPrompt.channel.value)
            assertEquals(1L, vm.current.value?.id)
            assertTrue(engine.loaded.isEmpty())

            vm.blockPrompt.submit("1111")
            assertEquals(1L, vm.current.value?.id)

            vm.blockPrompt.submit("2468")
            assertEquals(3L, vm.current.value?.id)
            assertEquals(PlaybackOverlay.ZapInfo, vm.overlay.value)
        }

    @Test
    fun `cancelling the tune prompt stays on the playing channel`() =
        runTest {
            val parental = ParentalControls(SettingsRepository(InMemoryKeyValueStore()))
            parental.setPin("2468")
            val blocked = dao.channels.value[2].let { it.copy(flags = it.flags.copy(blocked = true)) }
            dao.channels.value = listOf(dao.channels.value[0], dao.channels.value[1], blocked)
            val vm = buildVm(hooks = PlaybackHooks(parental = parental))

            vm.tuneFromPanel(blocked)
            vm.blockPrompt.dismiss()

            assertNull(vm.blockPrompt.channel.value)
            assertEquals(1L, vm.current.value?.id)
            // No dialog was submitted, so no zap overlay appears either.
            vm.blockPrompt.submit("2468")
            assertEquals(1L, vm.current.value?.id)
        }

    @Test
    fun `the settings menu row opens the settings shell`() =
        runTest {
            var opened = false
            val vm = buildVm(hooks = PlaybackHooks(onOpenSettings = { opened = true }))

            vm.menu.onMenuItem(PlayerMenuItem.SETTINGS)

            assertTrue(opened)
            assertEquals(PlaybackOverlay.None, vm.overlay.value)
        }

    @Test
    fun `the error card's Retry re-loads the tuned channel`() =
        runTest {
            val vm = buildVm()
            engine.loaded.clear()
            engine.state.value = PlayerState.Error("HTTP 503")

            vm.retryPlayback()

            assertEquals(listOf("http://s/1.ts"), engine.loaded)
        }

    @Test
    fun `cold start restores the last watched channel`() =
        runTest {
            store.putLong(TuneController.LAST_CHANNEL_KEY, 2)

            val vm = buildVm()

            assertEquals(2L, vm.current.value?.id)
            assertEquals(listOf("http://s/2.ts"), engine.loaded)
        }

    @Test
    fun `first run tunes the first channel and remembers it`() =
        runTest {
            val vm = buildVm()

            assertEquals(1L, vm.current.value?.id)
            assertEquals(listOf("http://s/1.ts"), engine.loaded)
            assertEquals(1L, store.getLong(TuneController.LAST_CHANNEL_KEY))
        }

    @Test
    fun `background stops the stream and resume leaves fullscreen for the guide`() =
        runTest {
            val vm = buildVm()
            assertEquals(listOf("http://s/1.ts"), engine.loaded)

            vm.lifecycle.onBackground()
            assertEquals(1, engine.stops)

            vm.lifecycle.onForeground()

            assertEquals(1, exitedToGuide)
            assertEquals(listOf("http://s/1.ts"), engine.loaded)
        }

    @Test
    fun `foreground without a preceding stop keeps the running stream untouched`() =
        runTest {
            val vm = buildVm()

            vm.lifecycle.onForeground()

            assertEquals(listOf("http://s/1.ts"), engine.loaded)
            assertEquals(0, engine.stops)
            assertEquals(0, exitedToGuide)
        }

    @Test
    fun `a background stop before any tune is a no-op`() =
        runTest {
            dao.channels.value = emptyList()
            val vm = buildVm()

            vm.lifecycle.onBackground()
            vm.lifecycle.onForeground()

            assertEquals(0, engine.stops)
            assertEquals(0, exitedToGuide)
            assertTrue(engine.loaded.isEmpty())
        }

    @Test
    fun `ok opens the info overlay which auto-hides after the timeout`() =
        runTest {
            val vm = buildVm()

            assertTrue(vm.onKey(PlaybackKey.OK))
            assertEquals(PlaybackOverlay.Info, vm.overlay.value)

            advanceTimeBy(PlaybackViewModel.INFO_OVERLAY_TIMEOUT_MS - 1)
            assertEquals(PlaybackOverlay.Info, vm.overlay.value)
            advanceTimeBy(2)
            assertEquals(PlaybackOverlay.None, vm.overlay.value)
        }

    @Test
    fun `a remapped ok opens the channel panel focused on the tuned channel`() =
        runTest {
            val vm = buildVm(playerKeymap = { PlayerKeymap(ok = PlayerOkAction.CHANNELS_LIST) })

            assertTrue(vm.onKey(PlaybackKey.OK))

            assertEquals(PlaybackOverlay.Panel, vm.overlay.value)
        }

    @Test
    fun `a remapped down zaps backward with the zap overlay`() =
        runTest {
            val vm = buildVm(playerKeymap = { PlayerKeymap(upDown = PlayerUpDownAction.SWITCH_CHANNELS) })
            assertEquals(1L, vm.current.value?.id)

            assertTrue(vm.onKey(PlaybackKey.DOWN))

            assertEquals(3L, vm.current.value?.id)
            assertEquals(PlaybackOverlay.ZapInfo, vm.overlay.value)
        }

    @Test
    fun `up opens the info overlay and a second up expands the transport row`() =
        runTest {
            val vm = buildVm()

            assertTrue(vm.onKey(PlaybackKey.UP))
            assertEquals(PlaybackOverlay.Info, vm.overlay.value)

            assertTrue(vm.onKey(PlaybackKey.UP))
            assertEquals(PlaybackOverlay.InfoTransport, vm.overlay.value)

            advanceTimeBy(PlaybackViewModel.INFO_OVERLAY_TIMEOUT_MS + 1)
            assertEquals(PlaybackOverlay.None, vm.overlay.value)
        }

    @Test
    fun `browsing inside the overlay postpones the auto-hide`() =
        runTest {
            val vm = buildVm()
            vm.onKey(PlaybackKey.OK)

            advanceTimeBy(4_000)
            vm.onOverlayInteraction()
            advanceTimeBy(4_000)
            assertEquals(PlaybackOverlay.Info, vm.overlay.value)

            advanceTimeBy(1_500)
            assertEquals(PlaybackOverlay.None, vm.overlay.value)
        }

    @Test
    fun `channel up zaps forward with wrap-around and shows the zap overlay`() =
        runTest {
            val vm = buildVm()

            vm.onKey(PlaybackKey.CHANNEL_UP)
            assertEquals(2L, vm.current.value?.id)
            assertEquals(PlaybackOverlay.ZapInfo, vm.overlay.value)

            vm.onKey(PlaybackKey.CHANNEL_UP)
            vm.onKey(PlaybackKey.CHANNEL_UP)
            assertEquals(1L, vm.current.value?.id)
            assertEquals(1L, store.getLong(TuneController.LAST_CHANNEL_KEY))
        }

    @Test
    fun `the zap overlay hides after its own longer timeout`() =
        runTest {
            val vm = buildVm()

            vm.onKey(PlaybackKey.CHANNEL_DOWN)
            assertEquals(3L, vm.current.value?.id)

            advanceTimeBy(PlaybackViewModel.ZAP_OVERLAY_TIMEOUT_MS - 1)
            assertEquals(PlaybackOverlay.ZapInfo, vm.overlay.value)
            advanceTimeBy(2)
            assertEquals(PlaybackOverlay.None, vm.overlay.value)
        }

    @Test
    fun `ok during the zap overlay promotes it to the full info overlay`() =
        runTest {
            val vm = buildVm()

            vm.onKey(PlaybackKey.CHANNEL_UP)
            assertTrue(vm.onKey(PlaybackKey.OK))

            assertEquals(PlaybackOverlay.Info, vm.overlay.value)
        }

    @Test
    fun `back at bare playback returns to the TV guide`() =
        runTest {
            val vm = buildVm()

            assertTrue(vm.onKey(PlaybackKey.BACK))

            assertEquals(1, exitedToGuide)
            assertEquals(PlaybackOverlay.None, vm.overlay.value)
        }

    @Test
    fun `the overlay's TV guide card leaves for the guide too`() =
        runTest {
            val vm = buildVm()
            vm.onKey(PlaybackKey.OK)

            vm.exitToGuide()

            assertEquals(1, exitedToGuide)
        }

    @Test
    fun `back dismisses one overlay layer at a time`() =
        runTest {
            val vm = buildVm()

            vm.onKey(PlaybackKey.OK)
            assertTrue(vm.onKey(PlaybackKey.BACK))
            assertEquals(PlaybackOverlay.None, vm.overlay.value)

            vm.onKey(PlaybackKey.MENU)
            assertEquals(PlaybackOverlay.QuickBar, vm.overlay.value)
            vm.onKey(PlaybackKey.BACK)
            assertEquals(PlaybackOverlay.None, vm.overlay.value)
        }

    @Test
    fun `long ok opens the quick-bar which auto-hides`() =
        runTest {
            val vm = buildVm()

            assertFalse(vm.onKey(PlaybackKey.LEFT))
            assertFalse(vm.onKey(PlaybackKey.RIGHT))
            assertTrue(vm.onKey(PlaybackKey.LONG_OK))
            assertEquals(PlaybackOverlay.QuickBar, vm.overlay.value)

            advanceTimeBy(PlaybackViewModel.QUICK_BAR_TIMEOUT_MS + 1)
            assertEquals(PlaybackOverlay.None, vm.overlay.value)
        }

    @Test
    fun `the quick-bar routes channels list to the panel`() =
        runTest {
            val vm = buildVm()
            vm.onKey(PlaybackKey.MENU)

            // Search (PlaybackSearchWiringTest), Recordings, Multiview and
            // PIP are real too; the four stream slots open their pickers
            // (see the track-picker tests below) — no slot is a placeholder.
            vm.onQuickBarItem(QuickBarAction.CHANNELS_LIST)
            assertEquals(PlaybackOverlay.Panel, vm.overlay.value)
        }

    @Test
    fun `the quick-bar's recordings slot opens the DVR library route`() =
        runTest {
            var opened = 0
            val vm = buildVm(hooks = PlaybackHooks(onOpenRecordings = { opened += 1 }))
            vm.onKey(PlaybackKey.MENU)

            vm.onQuickBarItem(QuickBarAction.RECORDINGS)

            assertEquals(1, opened)
        }

    @Test
    fun `the quick-bar's multiview slot opens the multiview route`() =
        runTest {
            var opened = 0
            val vm = buildVm(hooks = PlaybackHooks(onOpenMultiview = { opened += 1 }))
            vm.onKey(PlaybackKey.MENU)

            vm.onQuickBarItem(QuickBarAction.MULTIVIEW)

            assertEquals(1, opened)
        }

    @Test
    fun `quick-bar items read the live stream details`() =
        runTest {
            val vm = buildVm()
            engine.video.value = VideoDetails(1280, 720, 25f, 1)

            val labels = vm.quickBarItems().map { it.label }

            assertEquals(
                listOf(
                    "Search", "Channels list", "Recordings", "Multiview",
                    "Picture-in-picture", "1280 × 720", "Mono", "0 ms", "Off", "Stream info",
                ),
                labels,
            )
        }

    @Test
    fun `the quick-bar stream slots open their pickers and back dismisses`() =
        runTest {
            val vm = buildVm()
            vm.onKey(PlaybackKey.MENU)

            vm.onQuickBarItem(QuickBarAction.RESOLUTION)
            assertEquals(PlaybackOverlay.TrackPicker(TrackPickerKind.VIDEO), vm.overlay.value)

            vm.onQuickBarItem(QuickBarAction.SUBTITLES)
            assertEquals(PlaybackOverlay.TrackPicker(TrackPickerKind.SUBTITLES), vm.overlay.value)

            assertTrue(vm.onKey(PlaybackKey.BACK))
            assertEquals(PlaybackOverlay.None, vm.overlay.value)
        }

    @Test
    fun `stepping the audio sync updates the quick-bar slot label`() =
        runTest {
            val vm = buildVm()

            vm.onQuickBarItem(QuickBarAction.LATENCY)
            val plus50 = vm.trackPickers.rows(TrackPickerKind.SYNC).first { it.label == "+50 ms" }.id
            vm.trackPickers.onRow(TrackPickerKind.SYNC, plus50)

            assertEquals(PlaybackOverlay.TrackPicker(TrackPickerKind.SYNC), vm.overlay.value)
            assertEquals("+50 ms", vm.quickBarItems()[7].label)
        }

    @Test
    fun `tuning from the panel shows the zap overlay and persists the channel`() =
        runTest {
            val vm = buildVm()
            vm.onKey(PlaybackKey.BACK)

            vm.tuneFromPanel(channels[2])

            assertEquals(PlaybackOverlay.ZapInfo, vm.overlay.value)
            assertEquals(3L, vm.current.value?.id)
            assertEquals(3L, store.getLong(TuneController.LAST_CHANNEL_KEY))
            assertEquals("http://s/3.ts", engine.loaded.last())
        }

    @Test
    fun `the favorites row of a channel menu toggles and returns to the panel`() =
        runTest {
            val vm = buildVm()
            vm.onKey(PlaybackKey.BACK)
            vm.showChannelMenu(channels[0])

            vm.menu.onMenuItem(PlayerMenuItem.ADD_TO_FAVORITES)

            assertTrue(dao.channels.value.first { it.id == 1L }.flags.favorite)
            assertEquals(PlaybackOverlay.Panel, vm.overlay.value)

            vm.showChannelMenu(channels[0])
            vm.menu.onMenuItem(PlayerMenuItem.ADD_TO_FAVORITES)
            assertFalse(dao.channels.value.first { it.id == 1L }.flags.favorite)
        }

    @Test
    fun `hiding the tuned channel from its channel menu retunes and returns to the panel`() =
        runTest {
            val vm = buildVm()
            vm.openPanel()
            vm.showChannelMenu(channels[0])

            assertEquals(PlaybackOverlay.ChannelMenu(1L), vm.overlay.value)
            assertEquals(1L, vm.menu.menuChannel()?.id)

            vm.menu.onMenuItem(PlayerMenuItem.HIDE_CHANNEL)

            assertEquals(PlaybackOverlay.Panel, vm.overlay.value)
            assertTrue(dao.channels.value.first { it.id == 1L }.flags.hidden)
            assertEquals(2L, vm.current.value?.id)
            assertEquals(2, vm.panel.rows.value.size)
        }

    @Test
    fun `back from a channel menu returns to the panel`() =
        runTest {
            val vm = buildVm()
            vm.openPanel()
            vm.showChannelMenu(channels[1])

            vm.onKey(PlaybackKey.BACK)

            assertEquals(PlaybackOverlay.Panel, vm.overlay.value)
        }

    @Test
    fun `unbuilt menu rows open coming-soon and back pops to the sheet`() =
        runTest {
            // telly has no premium tier: the reference's paywall rows now
            // share the coming-soon placeholder with the uncaptured rows.
            // (Record falls back to it too while no DVR center is wired.)
            val vm = buildVm()
            vm.openPanel()
            vm.showChannelMenu(channels[0])

            vm.menu.onMenuItem(PlayerMenuItem.RECORD)

            val sheet = PlaybackOverlay.ChannelMenu(1L)
            assertEquals(PlaybackOverlay.ComingSoon("Record", back = sheet), vm.overlay.value)
            vm.onKey(PlaybackKey.BACK)
            assertEquals(sheet, vm.overlay.value)
        }

    @Test
    fun `a group tool row pushes its screen and back pops to the sheet`() =
        runTest {
            val vm = buildVm()
            vm.openPanel()
            vm.showChannelMenu(channels[0])

            vm.menu.onMenuItem(PlayerMenuItem.ASSIGN_EPG)

            val sheet = PlaybackOverlay.ChannelMenu(1L)
            val tool = vm.overlay.value as PlaybackOverlay.GroupTool
            assertEquals("Assign EPG", tool.session.ui.value.title)
            assertEquals(sheet, tool.back)
            vm.onKey(PlaybackKey.BACK)
            assertEquals(sheet, vm.overlay.value)
        }

    @Test
    fun `create group commits a custom group and lands back on the panel`() =
        runTest {
            val vm = buildVm()
            vm.openPanel()
            vm.showChannelMenu(channels[0])

            vm.menu.onMenuItem(PlayerMenuItem.CREATE_GROUP)
            (vm.overlay.value as PlaybackOverlay.GroupTool).session.submitText("My Picks")

            assertEquals(PlaybackOverlay.Panel, vm.overlay.value)
            assertTrue("My Picks" in vm.panel.groups.value)
            assertEquals(vm.panel.groups.value.last(), "My Picks")
        }

    @Test
    fun `copy channels fills a custom group the panel can select`() =
        runTest {
            val vm = buildVm()
            vm.openPanel()
            vm.showChannelMenu(channels[0])
            vm.menu.onMenuItem(PlayerMenuItem.CREATE_GROUP)
            (vm.overlay.value as PlaybackOverlay.GroupTool).session.submitText("My Picks")
            vm.showChannelMenu(channels[0])

            vm.menu.onMenuItem(PlayerMenuItem.COPY_CHANNELS)
            val session = (vm.overlay.value as PlaybackOverlay.GroupTool).session
            session.activate("channel:2")
            session.activate("done")

            assertEquals(PlaybackOverlay.Panel, vm.overlay.value)
            vm.panel.selectGroup("My Picks")
            assertEquals(listOf(2L), vm.panel.rows.value.map { it.channel.id })
        }

    @Test
    fun `manage visibility hides a channel from the panel in bulk`() =
        runTest {
            val vm = buildVm()
            vm.openPanel()
            vm.showChannelMenu(channels[0])

            vm.menu.onMenuItem(PlayerMenuItem.MANAGE_VISIBILITY)
            (vm.overlay.value as PlaybackOverlay.GroupTool).session.activate("channel:2")

            assertTrue(dao.channels.value.first { it.id == 2L }.flags.hidden)
            vm.onKey(PlaybackKey.BACK)
            vm.onKey(PlaybackKey.BACK)
            assertEquals(PlaybackOverlay.Panel, vm.overlay.value)
            assertFalse(vm.panel.rows.value.any { it.channel.id == 2L })
        }

    @Test
    fun `the program description row shows the row's airing programme synopsis`() =
        runTest {
            programs.programs.value =
                listOf(testProgram("tvg-1", 900_000L, 1_100_000L, "Business Hour"))
            val vm = buildVm()
            vm.openPanel()
            vm.showChannelMenu(channels[0])

            vm.menu.onMenuItem(PlayerMenuItem.PROGRAM_DESCRIPTION)

            assertEquals(
                PlaybackOverlay.Description(
                    title = "Business Hour",
                    text = "Description of Business Hour",
                    back = PlaybackOverlay.ChannelMenu(1L),
                ),
                vm.overlay.value,
            )
            vm.onKey(PlaybackKey.BACK)
            assertEquals(PlaybackOverlay.ChannelMenu(1L), vm.overlay.value)
        }

    @Test
    fun `the program description row falls back to no-information without EPG`() =
        runTest {
            val vm = buildVm()
            vm.openPanel()
            vm.showChannelMenu(channels[2])

            vm.menu.onMenuItem(PlayerMenuItem.PROGRAM_DESCRIPTION)

            assertEquals(
                PlaybackOverlay.Description(
                    title = "No information",
                    text = "No information",
                    back = PlaybackOverlay.ChannelMenu(3L),
                ),
                vm.overlay.value,
            )
        }

    @Test
    fun `channel options replaces the sheet and its rows act in place`() =
        runTest {
            val vm = buildVm()
            vm.openPanel()
            vm.showChannelMenu(channels[0])

            vm.menu.onMenuItem(PlayerMenuItem.CHANNEL_OPTIONS)

            // The pane REPLACES the sheet (ref-round6 §A): BACK targets the
            // panel directly, never the channel menu.
            val pane = PlaybackOverlay.ChannelOptions(channels[0], back = PlaybackOverlay.Panel)
            assertEquals(pane, vm.overlay.value)

            // The Channel-name row opens the rename dialog over the pane;
            // BACK closes it first, then the pane pops to the panel.
            vm.menu.onChannelOption(channels[0], GuideChannelOptions.NAME)
            assertEquals(
                ChannelOptionsDialog.Rename(channels[0].id, "News One"),
                vm.menu.actions.options.dialog.value,
            )
            vm.onKey(PlaybackKey.BACK)
            assertEquals(pane, vm.overlay.value)
            assertNull(vm.menu.actions.options.dialog.value)
            vm.onKey(PlaybackKey.BACK)
            assertEquals(PlaybackOverlay.Panel, vm.overlay.value)
        }

    @Test
    fun `back from a pushed screen re-focuses the sheet row that pushed it`() =
        runTest {
            val vm = buildVm()
            vm.openPanel()
            vm.showChannelMenu(channels[0])
            assertNull(vm.menu.sheetFocus.restore)

            vm.menu.onMenuItem(PlayerMenuItem.PROGRAM_DESCRIPTION)
            vm.onKey(PlaybackKey.BACK)

            assertEquals(PlaybackOverlay.ChannelMenu(1L), vm.overlay.value)
            assertEquals(PlayerMenuItem.PROGRAM_DESCRIPTION, vm.menu.sheetFocus.restore)

            // Reopening the sheet fresh lands on the first row again.
            vm.onKey(PlaybackKey.BACK)
            vm.showChannelMenu(channels[0])
            assertNull(vm.menu.sheetFocus.restore)
        }

    @Test
    fun `the overlay's History card pushes the History screen`() =
        runTest {
            val vm = buildVm()
            vm.onKey(PlaybackKey.OK)

            vm.openHistory()

            assertEquals(1, openedHistory)
            assertEquals(0, exitedToGuide)
        }

    @Test
    fun `recent cards list watched channels newest-first without the playing one`() =
        runTest {
            programs.programs.value =
                listOf(
                    testProgram("tvg-1", 0, 2_000_000, "Business Hour", episode = "S1 E7"),
                    testProgram("tvg-2", 0, 2_000_000, "The Daily Brief"),
                )
            val vm = buildVm()

            now = 1_000_001L
            vm.onKey(PlaybackKey.CHANNEL_UP)
            now = 1_000_002L
            vm.onKey(PlaybackKey.CHANNEL_UP)

            assertEquals(3L, vm.current.value?.id)
            assertEquals(listOf(2L, 1L), vm.recents.cards.value.map { it.channel.id })
            assertEquals(listOf("The Daily Brief", "Business Hour. S1 E7"), vm.recents.cards.value.map { it.nowTitle })
            assertEquals("12:00 — 12:33 AM", vm.recents.cards.value[0].nowRange)
        }

    @Test
    fun `ok on a recent card tunes it with the zap overlay - the documented deviation`() =
        runTest {
            val vm = buildVm()
            vm.onKey(PlaybackKey.CHANNEL_UP)
            val card = vm.recents.cards.value.first()

            vm.recents.tune(card)

            assertEquals(card.channel.id, vm.current.value?.id)
            assertEquals(PlaybackOverlay.ZapInfo, vm.overlay.value)
            // The freshly tuned channel leaves the recent row.
            assertFalse(vm.recents.cards.value.any { it.channel.id == card.channel.id })
        }

    @Test
    fun `the clear card empties the watch history and keeps the overlay alive`() =
        runTest {
            val vm = buildVm()
            vm.onKey(PlaybackKey.CHANNEL_UP)
            vm.onKey(PlaybackKey.OK)
            assertEquals(1, vm.recents.cards.value.size)

            vm.recents.clear()

            assertEquals(emptyList<RecentCard>(), vm.recents.cards.value)
            assertEquals(emptyMap<String, Long>(), historyDao.events.value)
            assertEquals(PlaybackOverlay.Info, vm.overlay.value)
        }

    @Test
    fun `every tune records a deduped newest-first watch history`() =
        runTest {
            val vm = buildVm()

            now = 1_000_001L
            vm.onKey(PlaybackKey.CHANNEL_UP)
            now = 1_000_002L
            vm.onKey(PlaybackKey.CHANNEL_UP)
            now = 1_000_003L
            vm.tuneFromPanel(channels[1])

            assertEquals(2L, vm.current.value?.id)
            assertEquals(
                mapOf("tvg-1" to 1_000_000L, "tvg-2" to 1_000_003L, "tvg-3" to 1_000_002L),
                historyDao.events.value,
            )
        }

    @Test
    fun `the info stream carries programme data and stream badges`() =
        runTest {
            programs.programs.value =
                listOf(
                    testProgram("tvg-1", 0, 2_000_000, "Business Hour", episode = "S1 E7"),
                    testProgram("tvg-1", 2_000_000, 3_000_000, "Newsroom Live", episode = "S1 E8"),
                )
            val vm = buildVm()
            engine.video.value = VideoDetails(1280, 720, 25f, 1)

            val info = vm.info.value!!

            assertEquals("Business Hour. S1 E7", info.title)
            assertEquals(500, info.progressPermille)
            assertEquals("17 min", info.remaining)
            assertEquals(listOf("HD", "25 FPS", "MONO"), info.badges)
            assertTrue(info.nextLine!!.endsWith("Newsroom Live. S1 E8"))
            assertEquals(1, info.number)
            assertEquals("News One", info.name)
            assertEquals("Description of Business Hour", info.description)
            assertEquals("16:40", info.elapsed)
            assertEquals("33:20", info.duration)
        }
}
