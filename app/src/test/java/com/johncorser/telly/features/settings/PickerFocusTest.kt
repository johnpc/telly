package com.johncorser.telly.features.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickerFocusTest {
    private val options = listOf(0, 10, 25, 50).map { PickerOption("$it%", it.toString()) }

    @Test
    fun `the current option takes the initial focus`() {
        assertEquals("25", options.initialFocusRaw("25"))
    }

    @Test
    fun `an unknown current value falls back to the first option`() {
        assertEquals("0", options.initialFocusRaw("7"))
    }

    @Test
    fun `an empty picker focuses nothing`() {
        assertNull(emptyList<PickerOption>().initialFocusRaw("0"))
    }
}
