package xtr.keymapper.ui.home

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.ui.home.destinations.toSettingsUiState

class GameKeyMapperSettingsSyncTest {

    private fun fakeContext(): Context {
        val storage = mutableMapOf<String, Any?>()

        fun newEditor(): SharedPreferences.Editor {
            val staged = mutableMapOf<String, Any?>()
            val removals = mutableSetOf<String>()
            var clear = false

            return Proxy.newProxyInstance(
                SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java),
            ) { proxy, method, args ->
                when (method.name) {
                    "putBoolean", "putFloat", "putInt", "putString" -> {
                        val key = args[0] as String
                        removals.remove(key)
                        staged[key] = args[1]
                        proxy
                    }
                    "remove" -> {
                        val key = args[0] as String
                        staged.remove(key)
                        removals.add(key)
                        proxy
                    }
                    "clear" -> {
                        staged.clear()
                        removals.clear()
                        clear = true
                        proxy
                    }
                    "commit", "apply" -> {
                        if (clear) {
                            storage.clear()
                            clear = false
                        }
                        removals.forEach { storage.remove(it) }
                        removals.clear()
                        storage.putAll(staged)
                        staged.clear()
                        if (method.name == "commit") true else null
                    }
                    else -> proxy
                }
            } as SharedPreferences.Editor
        }

        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getAll" -> HashMap(storage)
                "getBoolean" -> (storage[args[0] as String] as? Boolean) ?: (args[1] as Boolean)
                "getFloat" -> (storage[args[0] as String] as? Float) ?: (args[1] as Float)
                "getInt" -> (storage[args[0] as String] as? Int) ?: (args[1] as Int)
                "getString" -> (storage[args[0] as String] as? String) ?: (args[1] as? String)
                "contains" -> storage.containsKey(args[0] as String)
                "edit" -> newEditor()
                else -> null
            }
        } as SharedPreferences

        return object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
    }

    @Test
    fun savingInSettingsPreservesSettingChangedInProfileEditor() {
        val context = fakeContext()

        // Initial Settings state before opening the profile editor.
        val initialSettingsState = KeymapConfig(context).toSettingsUiState()
        assertFalse(initialSettingsState.showControls)
        assertTrue(initialSettingsState.disableAutoProfiling)

        // Profile editor (SettingsOverlay) enables showControls and saves to KeymapConfig.
        KeymapConfig(context).apply {
            showControls = true
            applySharedPrefs(false)
        }

        // Settings changes a different control (disableAutoProfiling) using its pre-editor state.
        var reloadCount = 0
        val mergedState = commitSettingsChanges(
            context = context,
            previous = initialSettingsState,
            updated = initialSettingsState.copy(disableAutoProfiling = false),
            reloadKeymap = { reloadCount++ },
        )

        val persisted = KeymapConfig(context)
        assertEquals(1, reloadCount)
        assertTrue(persisted.showControls)
        assertFalse(persisted.disableAutoProfiling)
        assertTrue(mergedState.showControls)
        assertFalse(mergedState.disableAutoProfiling)
    }
}
