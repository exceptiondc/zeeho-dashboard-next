package io.github.lswlc33.zeehocoui.ui

import androidx.compose.runtime.CompositionLocalMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParallelRenderingPreferenceTest {
    @Test
    fun otherHostsHaveNoRenderingPreference() {
        assertNull(CompositionLocalMap.Empty[LocalParallelRenderingPreference])
    }

    @Test
    fun savingTheSameSelectionDoesNotWrite() {
        var writes = 0
        val preference = ParallelRenderingPreference(true) { writes++ }
        preference.select(true)
        assertEquals(0, writes)
        assertTrue(preference.active)
        assertTrue(preference.selected)
    }

    @Test
    fun bothModesCanBeChangedAndRevertedWithoutChangingTheRunningMode() {
        for (active in listOf(true, false)) {
            val writes = mutableListOf<Boolean>()
            val preference = ParallelRenderingPreference(active) { writes += it }
            preference.select(!active)
            assertEquals(active, preference.active)
            assertEquals(!active, preference.selected)
            preference.select(active)
            assertEquals(active, preference.active)
            assertEquals(active, preference.selected)
            assertEquals(listOf(!active, active), writes)
            val recreated = ParallelRenderingPreference(writes.last()) { }
            assertEquals(active, recreated.active)
            assertEquals(recreated.active, recreated.selected)
        }
    }

    @Test
    fun aFailedSaveKeepsThePreviousSelection() {
        val preference = ParallelRenderingPreference(false) { error("synthetic-save-failure") }
        assertFailsWith<IllegalStateException> { preference.select(true) }
        assertFalse(preference.active)
        assertFalse(preference.selected)
    }
}
