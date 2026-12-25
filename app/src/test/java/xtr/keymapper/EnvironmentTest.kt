package xtr.keymapper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.keymap.KeymapConfig

class EnvironmentTest {
    @Test
    fun `waydroid identity does not depend on a capture backend`() {
        val properties = mapOf(
            "waydroid.tools_version" to "2.0.0",
            "waydroid.xdg_runtime_dir" to "/run/xdg",
        )
        assertTrue(Environment.detectWaydroid(properties::get))
    }

    @Test
    fun `one property and generic Mesa hardware are insufficient`() {
        val properties = mapOf(
            "waydroid.tools_version" to "2.0.0",
            "waydroid.xdg_runtime_dir" to "  ",
            "waydroid.wayland_display" to "None",
            "ro.hardware.egl" to "mesa",
        )
        assertFalse(Environment.detectWaydroid(properties::get))
        assertFalse(Environment.detectWaydroid { null })
    }

    @Test
    fun `stored mode takes precedence over the legacy preference`() {
        assertEquals(KeymapConfig.MODE_ROOT, KeymapConfig.resolveInputMode(KeymapConfig.MODE_ROOT, true, false))
        assertEquals(KeymapConfig.MODE_SHIZUKU, KeymapConfig.resolveInputMode(KeymapConfig.MODE_SHIZUKU, false, false))
        assertEquals(KeymapConfig.MODE_WAYDROID, KeymapConfig.resolveInputMode(KeymapConfig.MODE_WAYDROID, true, false))
        assertEquals(KeymapConfig.MODE_SHIZUKU, KeymapConfig.resolveInputMode(-1, true, false))
        assertEquals(KeymapConfig.MODE_ROOT, KeymapConfig.resolveInputMode(-1, false, false))
    }

    @Test
    fun `waydroid defaults to capture and preserves explicit root or shizuku selection`() {
        assertEquals(KeymapConfig.MODE_WAYDROID, KeymapConfig.resolveInputMode(-1, false, true))
        assertEquals(KeymapConfig.MODE_WAYDROID, KeymapConfig.resolveInputMode(-1, true, true))
        assertEquals(KeymapConfig.MODE_SHIZUKU, KeymapConfig.resolveInputMode(KeymapConfig.MODE_SHIZUKU, false, true))
        assertEquals(KeymapConfig.MODE_SHIZUKU, KeymapConfig.resolveInputMode(KeymapConfig.MODE_SHIZUKU, true, true))
        assertEquals(KeymapConfig.MODE_ROOT, KeymapConfig.resolveInputMode(KeymapConfig.MODE_ROOT, false, true))
    }

    @Test
    fun `custom waydroid dimensions are false when unset empty whitespace zero or none`() {
        assertFalse(Environment.hasWaydroidCustomDimensions { null })
        assertFalse(Environment.hasWaydroidCustomDimensions { "" })
        assertFalse(Environment.hasWaydroidCustomDimensions { "   " })
        assertFalse(Environment.hasWaydroidCustomDimensions { "0" })
        assertFalse(Environment.hasWaydroidCustomDimensions { " 0 " })
        assertFalse(Environment.hasWaydroidCustomDimensions { "None" })
        assertFalse(Environment.hasWaydroidCustomDimensions { "none" })
    }

    @Test
    fun `custom waydroid dimensions are true when only width is set`() {
        val properties = mapOf(
            "persist.waydroid.width" to "1920",
            "persist.waydroid.height" to "0",
        )
        assertTrue(Environment.hasWaydroidCustomDimensions(properties::get))
    }

    @Test
    fun `custom waydroid dimensions are true when only height is set`() {
        val properties = mapOf(
            "persist.waydroid.width" to "None",
            "persist.waydroid.height" to " 1080 ",
        )
        assertTrue(Environment.hasWaydroidCustomDimensions(properties::get))
    }

    @Test
    fun `custom waydroid dimensions are true when both width and height are set`() {
        val properties = mapOf(
            "persist.waydroid.width" to "1920",
            "persist.waydroid.height" to "1080",
        )
        assertTrue(Environment.hasWaydroidCustomDimensions(properties::get))
    }
}
