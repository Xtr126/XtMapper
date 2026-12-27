package xtr.keymapper.keymap

import org.junit.Assert.assertEquals
import org.junit.Test

class KeymapProfileMappedKeyCountTest {

    @Test
    fun metadataOnlyProfileReportsZeroMappedKeys() {
        val freshDefault = KeymapProfiles.parse(setOf("ENABLED"))
        assertEquals(0, freshDefault.mappedKeyCount())

        val metadataOnly = KeymapProfiles.parse(
            setOf(
                "ENABLED",
                "APPLICATION xtr.keymapper.debug",
                "SCREENSIZE 1280 720",
                "KEY_SEMANTICS 1 PHYSICAL_EVDEV",
                "PROFILE_SHORTCUT EDITOR KEY_Q",
            )
        )
        assertEquals(0, metadataOnly.mappedKeyCount())
    }

    @Test
    fun countsOnlyParsedMappedElements() {
        val profile = KeymapProfiles.parse(
            setOf(
                "ENABLED",
                "APPLICATION xtr.keymapper.debug",
                "SCREENSIZE 1280 720",
                "KEY_W 100.0 200.0 0",
                "KEY_A 150.0 200.0 0",
                "MOUSE_RIGHT 300.0 400.0",
            )
        )
        assertEquals(3, profile.mappedKeyCount())
    }
}
