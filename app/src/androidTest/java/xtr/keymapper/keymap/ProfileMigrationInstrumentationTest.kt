package xtr.keymapper.keymap

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import xtr.keymapper.R
import xtr.keymapper.activity.MainActivity
import xtr.keymapper.editor.EditorActivity
import xtr.keymapper.profiles.ProfileMigrationDialog
import android.os.Parcel
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID
import java.util.concurrent.FutureTask
import xtr.keymapper.keymap.KeymapProfiles.MigrationSaveResult

class ProfileMigrationInstrumentationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun typingInNameCancelsBindingCapture() {
        val profiles = KeymapProfiles(context)
        val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val priorDefaultProfileInitialized =
            settings.all[KeymapProfiles.KEY_DEFAULT_PROFILE_INITIALIZED] as? Boolean
        val sourceName = "Source ${UUID.randomUUID()}"
        val source = setOf("KEY_A 10 20 0", "SCREENSIZE 800 600")
        var copyName: String? = null
        var dialog: AlertDialog? = null
        var activity: Activity? = null
        profiles.sharedPref.edit().putStringSet(sourceName, source).commit()
        try {
            val host = launch(MainActivity::class.java)
            activity = host
            val shown = onMainThread {
                checkNotNull(ProfileMigrationDialog.show(host, sourceName) { copyName = it })
            }
            dialog = shown
            val deadline = SystemClock.uptimeMillis() + 5_000
            while (!onMainThread { shown.window!!.decorView.hasWindowFocus() } &&
                SystemClock.uptimeMillis() < deadline
            ) {
                SystemClock.sleep(50)
            }
            assertTrue(onMainThread { shown.window!!.decorView.hasWindowFocus() })
            val verifyNameAndSave = onMainThread {
                val views = checkNotNull(shown.window).decorView.descendants().toList()
                val label = host.getString(R.string.waydroid_profile_key)
                val initial = host.getString(
                    R.string.waydroid_profile_binding, label, "KEY_A",
                    host.getString(R.string.waydroid_profile_unresolved)
                )
                val row = views.filterIsInstance<Button>().single { it.text.toString() == initial }
                val name = views.filterIsInstance<EditText>().single()
                assertTrue(row.performClick())
                assertEquals(host.getString(R.string.waydroid_profile_press_key, label, "KEY_A"), row.text.toString())

                assertTrue(name.requestFocus())
                assertEquals(initial, row.text.toString())
                val previousName = name.text.toString()
                name.setSelection(previousName.length)
                val verify: () -> Unit = {
                    assertEquals(previousName + "q", name.text.toString())
                    assertEquals(initial, row.text.toString())
                    views.filterIsInstance<Button>().single {
                        it.text.toString() == host.getString(R.string.waydroid_profile_keep_bindings)
                    }.performClick()
                    shown.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                }
                verify
            }
            val eventTime = SystemClock.uptimeMillis()
            val automation = instrumentation.uiAutomation
            assertTrue(automation.injectInputEvent(physicalQ(KeyEvent.ACTION_DOWN, eventTime), true))
            assertTrue(automation.injectInputEvent(physicalQ(KeyEvent.ACTION_UP, eventTime), true))
            onMainThread(verifyNameAndSave)
            assertEquals("KEY_A", profiles.getProfile(checkNotNull(copyName), false).keys.single().code)
            assertEquals(source, profiles.sharedPref.getStringSet(sourceName, null))
        } finally {
            instrumentation.runOnMainSync {
                dialog?.dismiss()
                activity?.finish()
            }
            val restoreSettings = settings.edit()
            if (priorDefaultProfileInitialized == null) {
                restoreSettings.remove(KeymapProfiles.KEY_DEFAULT_PROFILE_INITIALIZED)
            } else {
                restoreSettings.putBoolean(
                    KeymapProfiles.KEY_DEFAULT_PROFILE_INITIALIZED,
                    priorDefaultProfileInitialized,
                )
            }
            restoreSettings.commit()
            profiles.sharedPref.edit().remove(sourceName).apply {
                copyName?.let { remove(it) }
            }.commit()
        }
    }

    @Test
    fun physicalEditorShortcutIsSavedToTheProfileOnly() {
        val profiles = KeymapProfiles(context)
        val profileName = "Physical ${UUID.randomUUID()}"
        val designationKey = "designated_profile_${context.packageName}"
        val priorDesignation = profiles.sharedPref.getString(designationKey, null)
        val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val savedSettings = settings.all
        val shortcuts = ProfileShortcuts(mapOf(
            ProfileShortcut.EDITOR to "KEY_A",
            ProfileShortcut.GRAVE_AIM to "KEY_F12",
        ))
        val source = setOf("KEY_SEMANTICS 1 PHYSICAL_EVDEV", "SCREENSIZE 800 600", "ENABLED") + shortcuts.lines
        var activity: Activity? = null
        profiles.sharedPref.edit().putStringSet(profileName, source).commit()
        try {
            settings.edit().putInt("input_mode", KeymapConfig.MODE_WAYDROID)
                .putBoolean("editor_overlay", false).putString("launch_editor_shortcut", "KEY_E").commit()
            val editor = launch(EditorActivity::class.java) {
                putExtra(EditorActivity.PROFILE_NAME, profileName)
            }
            activity = editor
            instrumentation.waitForIdleSync()
            onMainThread {
                val field = editor.findViewById<EditText>(R.id.launch_editor)
                assertEquals("A", field.text.toString())
                assertTrue(field.dispatchKeyEvent(physicalQ(KeyEvent.ACTION_DOWN)))
                assertEquals("Q", field.text.toString())
                settings.edit().putString("launch_editor_shortcut", "KEY_F").apply()
                val save = editor.window.decorView.descendants().filterIsInstance<Button>()
                    .single { it.text.toString() == editor.getString(R.string.save) }
                assertTrue(save.performClick())
            }
            val saved = profiles.getProfile(profileName, false)
            assertTrue(saved.isNativeWaylandReady())
            assertEquals("KEY_Q", saved.waydroidShortcuts?.get(ProfileShortcut.EDITOR))
            assertEquals("KEY_F12", saved.waydroidShortcuts?.get(ProfileShortcut.GRAVE_AIM))
            assertEquals("KEY_F", KeymapConfig(context).launchEditorShortcutKey)
        } finally {
            instrumentation.runOnMainSync { activity?.finish() }
            instrumentation.waitForIdleSync()
            profiles.sharedPref.edit().apply {
                remove(profileName)
                if (priorDesignation == null) remove(designationKey)
                else putString(designationKey, priorDesignation)
            }.commit()
            settings.edit().clear().apply {
                for ((key, value) in savedSettings) when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Float -> putFloat(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is String -> putString(key, value)
                    is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }.commit()
        }
    }

    private fun <T> onMainThread(block: () -> T): T {
        val task = FutureTask(block)
        instrumentation.runOnMainSync(task)
        return task.get()
    }

    private fun launch(type: Class<out Activity>, configure: Intent.() -> Unit = {}): Activity =
        instrumentation.startActivitySync(
            Intent(context, type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply(configure)
        )

    private fun View.descendants(): Sequence<View> = sequence {
        yield(this@descendants)
        if (this@descendants is ViewGroup) {
            for (index in 0 until childCount) yieldAll(getChildAt(index).descendants())
        }
    }

    private fun physicalQ(action: Int, downTime: Long = SystemClock.uptimeMillis()) = KeyEvent(
        downTime, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_Q, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD,
        16, 0, InputDevice.SOURCE_KEYBOARD
    )

    @Test
    fun migrationLeavesSourceAndSelectionIntactAndKeepsProvenanceAcrossBinder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferenceName = "profile-key-migration-test-${UUID.randomUUID()}"
        val prefs = context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        val profiles = KeymapProfiles(context, prefs)
        val metadata = setOf("APPLICATION xtr.keymapper.test", "SCREENSIZE 800 600", "ENABLED")
        val source = metadata + setOf("KEY_A 10 20 0", "KEY_SEMANTICS 1 LEGACY_CAGE")
        prefs.edit().clear()
            .putStringSet("Original", source)
            .putString(KeymapProfiles.KEY_LAST_SELECTED_PROFILE, "Original")
            .putString("designated_profile_xtr.keymapper.test", "Original")
            .commit()
        try {
            val shortcuts = ProfileShortcuts(mapOf(ProfileShortcut.EDITOR to "KEY_A"))
            assertFalse(profiles.getProfile("Original", false).isNativeWaylandReady())
            val cancelled = ProfileKeyMigration(source, shortcuts)
            assertTrue(cancelled.bind(0, "KEY_Q"))
            assertNull(cancelled.buildCopy())
            assertFalse(profiles.profileExists("Waydroid copy"))
            assertEquals(source, prefs.getStringSet("Original", null))

            // Physical Q emits logical A through Cage on AZERTY.
            val migration = ProfileKeyMigration(source, shortcuts)
            assertTrue(migration.bind(0, checkNotNull(ProfileKeySemantics.physicalKey(16))))
            assertTrue(migration.bind(1, "KEY_Q"))
            val copy = checkNotNull(migration.buildCopy())
            assertEquals(MigrationSaveResult.NAME_EXISTS, profiles.saveMigrationCopy("Original", source, "Original", copy))
            assertEquals(MigrationSaveResult.SAVED, profiles.saveMigrationCopy("Original", source, "Waydroid copy", copy))
            val nextName = profiles.availableMigrationCopyName("Waydroid copy")
            assertEquals("Waydroid copy 2", nextName)
            assertEquals(MigrationSaveResult.SOURCE_CHANGED,
                profiles.saveMigrationCopy("Original", source - "ENABLED", nextName, copy))
            assertEquals(MigrationSaveResult.SAVED, profiles.saveMigrationCopy("Original", source, nextName, copy))
            assertTrue(copy.containsAll(metadata))

            // The same legacy label keeps the physical A position on a US layout.
            val usMigration = ProfileKeyMigration(source, shortcuts)
            assertTrue(usMigration.bind(0, checkNotNull(ProfileKeySemantics.physicalKey(30))))
            assertTrue(usMigration.bind(1, "KEY_A"))
            assertEquals(MigrationSaveResult.SAVED, profiles.saveMigrationCopy("Original", source, "US copy", checkNotNull(usMigration.buildCopy())))
            val us = profiles.getProfile("US copy", false)
            assertTrue(us.isNativeWaylandReady())
            assertEquals("KEY_A", us.keys.single().code)
            assertEquals("KEY_A", us.waydroidShortcuts?.get(ProfileShortcut.EDITOR))
            assertEquals(source, prefs.getStringSet("Original", null))
            assertEquals("Original", profiles.getLastSelectedProfile())
            assertEquals("Original", profiles.getDesignatedProfileForApp("xtr.keymapper.test"))
            profiles.setProfileEnabled("Waydroid copy", false)
            assertEquals(copy - "ENABLED", prefs.getStringSet("Waydroid copy", null))
            val saved = profiles.getProfile("Waydroid copy", false)
            val parcel = Parcel.obtain()
            try {
                saved.writeToParcel(parcel, 0)
                parcel.writeInt(1234)
                parcel.setDataPosition(0)
                val restored = KeymapProfile.CREATOR.createFromParcel(parcel)
                assertTrue(restored.isNativeWaylandReady())
                assertEquals("KEY_Q", restored.keys.single().code)
                assertEquals("KEY_Q", restored.waydroidShortcuts?.get(ProfileShortcut.EDITOR))
                assertTrue(restored.disabled)
                assertEquals(1234, parcel.readInt())
            } finally {
                parcel.recycle()
            }
        } finally {
            context.deleteSharedPreferences(preferenceName)
        }
    }
}
