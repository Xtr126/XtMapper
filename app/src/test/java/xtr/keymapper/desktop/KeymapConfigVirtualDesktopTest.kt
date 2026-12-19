package xtr.keymapper.desktop

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xtr.keymapper.keymap.KeymapConfig
import java.lang.reflect.Proxy

class KeymapConfigVirtualDesktopTest {

    private fun fakeContext(): Pair<Context, MutableMap<String, Any?>> {
        val storage = mutableMapOf<String, Any?>()

        fun newEditor(): SharedPreferences.Editor {
            val staged = mutableMapOf<String, Any?>()
            val removals = mutableSetOf<String>()
            var clear = false

            return Proxy.newProxyInstance(
                SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)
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
            arrayOf(SharedPreferences::class.java)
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

        val context = object : ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
        return context to storage
    }

    @Test
    fun useVirtualDesktopDefaultsFalseAndPersistsCleanly() {
        val (context, storage) = fakeContext()

        val initial = KeymapConfig(context)
        assertFalse(initial.useVirtualDesktop)

        initial.mouseSensitivity = 2.5f
        initial.blockKeyboardInput = true
        initial.applySharedPrefs()

        initial.setUseVirtualDesktop(true)
        assertTrue(initial.useVirtualDesktop)
        assertEquals(true, storage[KeymapConfig.PREF_USE_VIRTUAL_DESKTOP])

        val reloaded = KeymapConfig(context)
        assertTrue(reloaded.useVirtualDesktop)
        assertEquals(2.5f, reloaded.mouseSensitivity!!, 0.0001f)
        assertTrue(reloaded.blockKeyboardInput)

        reloaded.setUseVirtualDesktop(false)
        assertFalse(KeymapConfig(context).useVirtualDesktop)
    }

    @Test
    fun applySharedPrefsDoesNotOverwriteVirtualDesktopToggle() {
        val (context, storage) = fakeContext()

        val stale = KeymapConfig(context)
        assertFalse(stale.useVirtualDesktop)

        KeymapConfig(context).setUseVirtualDesktop(true)
        assertEquals(true, storage[KeymapConfig.PREF_USE_VIRTUAL_DESKTOP])

        stale.mouseSensitivity = 3.0f
        stale.applySharedPrefs(saveShortcutKeys = false)
        assertEquals(true, storage[KeymapConfig.PREF_USE_VIRTUAL_DESKTOP])
        assertTrue(KeymapConfig(context).useVirtualDesktop)
        assertEquals(3.0f, KeymapConfig(context).mouseSensitivity!!, 0.0001f)

        stale.rightClickMouseAim = false
        stale.applySharedPrefs(saveShortcutKeys = true)
        assertEquals(true, storage[KeymapConfig.PREF_USE_VIRTUAL_DESKTOP])
        assertTrue(KeymapConfig(context).useVirtualDesktop)
        assertFalse(KeymapConfig(context).rightClickMouseAim)
    }

    @Test
    fun fakeEditorStagesWritesUntilApplyOrCommit() {
        val (context, storage) = fakeContext()
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

        val editor = prefs.edit()
        editor.putBoolean(KeymapConfig.PREF_USE_VIRTUAL_DESKTOP, true)
        assertFalse(storage.containsKey(KeymapConfig.PREF_USE_VIRTUAL_DESKTOP))

        editor.apply()
        assertEquals(true, storage[KeymapConfig.PREF_USE_VIRTUAL_DESKTOP])

        val second = prefs.edit()
        second.putBoolean(KeymapConfig.PREF_USE_VIRTUAL_DESKTOP, false)
        assertEquals(true, storage[KeymapConfig.PREF_USE_VIRTUAL_DESKTOP])

        assertTrue(second.commit())
        assertEquals(false, storage[KeymapConfig.PREF_USE_VIRTUAL_DESKTOP])
    }
}
