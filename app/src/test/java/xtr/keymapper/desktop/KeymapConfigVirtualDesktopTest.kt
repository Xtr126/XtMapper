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
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java)
        ) { proxy, method, args ->
            when (method.name) {
                "putBoolean", "putFloat", "putInt", "putString" -> {
                    storage[args[0] as String] = args[1]
                    proxy
                }
                "remove" -> {
                    storage.remove(args[0] as String)
                    proxy
                }
                "clear" -> {
                    storage.clear()
                    proxy
                }
                "commit", "apply" -> true
                else -> proxy
            }
        } as SharedPreferences.Editor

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
                "edit" -> editor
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
}
