@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.lswlc33.zeehocoui

import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ParallelRenderingPreferenceTest {
    @Test
    fun savedChoiceOnlyAffectsTheNextController() {
        val suite = "zeehocoui.rendering.test." + NSUUID().UUIDString
        val defaults = NSUserDefaults(suiteName = suite)
        try {
            val first = iosParallelRenderingPreference(defaults)
            assertTrue(first.active)
            assertTrue(first.selected)
            first.select(false)
            assertTrue(first.active)
            assertFalse(first.selected)

            val second = iosParallelRenderingPreference(defaults)
            assertFalse(second.active)
            assertFalse(second.selected)
            second.select(true)
            assertFalse(second.active)
            assertTrue(second.selected)
            second.select(false)
            assertFalse(iosParallelRenderingPreference(defaults).active)

            second.select(true)
            assertTrue(iosParallelRenderingPreference(defaults).active)
        } finally {
            defaults.removePersistentDomainForName(suite)
        }
    }
}
