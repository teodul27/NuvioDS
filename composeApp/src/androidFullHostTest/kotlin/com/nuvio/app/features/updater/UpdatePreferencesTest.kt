package com.nuvio.app.features.updater

import android.app.Application
import android.content.Context
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdatePreferencesTest {
    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_updater", Context.MODE_PRIVATE).edit().clear().commit()
        AndroidAppUpdaterPlatform.initialize(context)
    }

    @Test
    fun stablePreferencePersists() {
        AppUpdaterPlatform.setUpdateChannel("stable")
        AppUpdaterPlatform.setIgnoredTag("1.2.0")
        assertEquals(UpdateChannel.STABLE, UpdatePreferences().channel.value)
        assertEquals("stable", AppUpdaterPlatform.getUpdateChannel())
        assertEquals("1.2.0", AppUpdaterPlatform.getIgnoredTag())
    }

    @Test
    fun existingBetaPreferenceKeepsIgnoredRelease() {
        AppUpdaterPlatform.setUpdateChannel("beta")
        AppUpdaterPlatform.setIgnoredTag("1.2.0")
        assertEquals(UpdateChannel.BETA, UpdatePreferences().channel.value)
        assertEquals("1.2.0", AppUpdaterPlatform.getIgnoredTag())
    }

    @Test
    fun missingOrInvalidPreferenceDefaultsToBeta() {
        assertEquals(UpdateChannel.BETA, UpdatePreferences().channel.value)
        AppUpdaterPlatform.setUpdateChannel("unknown")
        assertEquals(UpdateChannel.BETA, UpdatePreferences().channel.value)
        assertEquals("beta", AppUpdaterPlatform.getUpdateChannel())
    }

    @Test
    fun switchingChannelPersistsAndClearsIgnoredRelease() {
        val preferences = UpdatePreferences()
        AppUpdaterPlatform.setIgnoredTag("1.2.0")
        preferences.setChannel(UpdateChannel.STABLE)
        assertEquals(UpdateChannel.STABLE, UpdatePreferences().channel.value)
        assertNull(AppUpdaterPlatform.getIgnoredTag())
    }
}
