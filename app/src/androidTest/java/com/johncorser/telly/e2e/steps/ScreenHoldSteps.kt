package com.johncorser.telly.e2e.steps

import com.johncorser.telly.e2e.TellyWorld
import io.cucumber.java.en.Then

/** Steps asserting the window's keep-screen-on hold (issue #21). */
class ScreenHoldSteps(
    private val world: TellyWorld,
) {
    @Then("the screen is kept awake")
    fun keptAwake() =
        world.compose.waitUntil("a player surface holds the screen on", TellyWorld.DEFAULT_TIMEOUT_MS) {
            world.screenHeldAwake()
        }

    @Then("the screen is allowed to sleep")
    fun allowedToSleep() =
        world.compose.waitUntil("no view holds the screen on", TellyWorld.DEFAULT_TIMEOUT_MS) {
            !world.screenHeldAwake()
        }
}
