package xtr.keymapper.activity

import android.content.Context
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import xtr.keymapper.TouchPointer
import xtr.keymapper.keymap.KeymapProfiles

@RunWith(AndroidJUnit4::class)
class DefaultProfileLifecycleTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun freshInitializationCreatesEnabledDefaultWithZeroMappedKeys() = withCleanPreferences { profiles, settings ->
        assertFalse(settings.contains(KeymapProfiles.KEY_DEFAULT_PROFILE_INITIALIZED))
        assertTrue(profiles.sharedPref.all.isEmpty())

        launchAndFinishMainActivity()

        assertTrue(settings.getBoolean(KeymapProfiles.KEY_DEFAULT_PROFILE_INITIALIZED, false))
        assertTrue(profiles.profileExists(KeymapProfiles.DEFAULT_PROFILE_NAME))
        assertTrue(profiles.isProfileEnabled(KeymapProfiles.DEFAULT_PROFILE_NAME))
        val defaultProfile = profiles.getProfile(KeymapProfiles.DEFAULT_PROFILE_NAME, false)
        assertFalse(defaultProfile.disabled)
        assertEquals(0, defaultProfile.mappedKeyCount())
    }

    @Test
    fun disablingDefaultPersistsAcrossRelaunch() = withCleanPreferences { profiles, settings ->
        launchAndFinishMainActivity()
        assertTrue(profiles.isProfileEnabled(KeymapProfiles.DEFAULT_PROFILE_NAME))

        profiles.setProfileEnabled(KeymapProfiles.DEFAULT_PROFILE_NAME, false)
        assertFalse(profiles.isProfileEnabled(KeymapProfiles.DEFAULT_PROFILE_NAME))

        launchAndFinishMainActivity()

        assertTrue(settings.getBoolean(KeymapProfiles.KEY_DEFAULT_PROFILE_INITIALIZED, false))
        assertTrue(profiles.profileExists(KeymapProfiles.DEFAULT_PROFILE_NAME))
        assertFalse(profiles.isProfileEnabled(KeymapProfiles.DEFAULT_PROFILE_NAME))
        assertTrue(profiles.getProfile(KeymapProfiles.DEFAULT_PROFILE_NAME, false).disabled)
    }

    @Test
    fun deletingDefaultDoesNotRecreateOrReenableOnRelaunch() = withCleanPreferences { profiles, settings ->
        launchAndFinishMainActivity()
        assertTrue(profiles.profileExists(KeymapProfiles.DEFAULT_PROFILE_NAME))

        profiles.deleteProfile(KeymapProfiles.DEFAULT_PROFILE_NAME)
        assertFalse(profiles.profileExists(KeymapProfiles.DEFAULT_PROFILE_NAME))

        launchAndFinishMainActivity()

        assertTrue(settings.getBoolean(KeymapProfiles.KEY_DEFAULT_PROFILE_INITIALIZED, false))
        assertFalse(profiles.profileExists(KeymapProfiles.DEFAULT_PROFILE_NAME))
        assertFalse(profiles.isProfileEnabled(KeymapProfiles.DEFAULT_PROFILE_NAME))
    }

    private fun launchAndFinishMainActivity() {
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync {
            if (!activity.isFinishing && !activity.isDestroyed) {
                activity.finish()
            }
        }
        instrumentation.waitForIdleSync()
    }

    private fun withCleanPreferences(block: (KeymapProfiles, android.content.SharedPreferences) -> Unit) {
        val profiles = KeymapProfiles(context)
        val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val savedProfiles = profiles.sharedPref.all.toMap()
        val savedSettings = settings.all.toMap()
        val priorTouchPointerProfile = TouchPointer.currentSelectedProfile

        try {
            assertTrue(profiles.sharedPref.edit().clear().commit())
            assertTrue(settings.edit().remove(KeymapProfiles.KEY_DEFAULT_PROFILE_INITIALIZED).commit())

            block(profiles, settings)
        } finally {
            TouchPointer.currentSelectedProfile = priorTouchPointerProfile

            profiles.sharedPref.edit().clear().apply {
                for ((key, value) in savedProfiles) when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Float -> putFloat(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is String -> putString(key, value)
                    is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                }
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
}
