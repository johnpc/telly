package com.johncorser.telly.core.input

import com.johncorser.telly.core.state.StateMachine

/**
 * Pairs one focusable's OK releases with the press it actually saw. A node
 * that takes focus while a key is HELD (a long-OK opened a sheet whose first
 * row grabbed focus before the finger lifted) receives that key's release
 * without ever having seen its press — an orphan. tv-material's Surface
 * clicks on ANY `ACTION_UP`, so an orphan release "chose the first menu
 * option" (issue #14); the node must swallow it. Only the FIRST key-down
 * (repeat 0) is a press: auto-repeats of a hold that started elsewhere
 * never make the release legitimate. Pure logic, one instance per node.
 */
@StateMachine("Key release pairing")
class KeyReleasePairing {
    private var pressed = false

    /**
     * Feed every OK key event; true means "swallow it": a release whose
     * press this node never saw. Presses and paired releases pass.
     */
    fun orphan(
        down: Boolean,
        repeatCount: Int,
    ): Boolean {
        if (down) {
            if (repeatCount == 0) pressed = true
            return false
        }
        val paired = pressed
        pressed = false
        return !paired
    }

    /** Focus left the node mid-press: the release will land elsewhere. */
    fun reset() {
        pressed = false
    }
}
