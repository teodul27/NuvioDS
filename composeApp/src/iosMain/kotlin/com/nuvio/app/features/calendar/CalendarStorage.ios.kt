package com.nuvio.app.features.calendar

import com.nuvio.app.core.storage.ProfileScopedKey
import platform.Foundation.NSUserDefaults

internal actual object CalendarStorage {
    private const val payloadKey = "calendar_payload"
    private const val viewModeKey = "calendar_view_mode"
    private const val showMoviesKey = "calendar_show_movies"

    actual fun loadPayload(profileId: Int): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(payloadKey, profileId))

    actual fun savePayload(profileId: Int, payload: String) {
        NSUserDefaults.standardUserDefaults.setObject(
            payload,
            forKey = ProfileScopedKey.of(payloadKey, profileId),
        )
    }

    actual fun loadViewMode(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(ProfileScopedKey.of(viewModeKey))

    actual fun saveViewMode(value: String) {
        NSUserDefaults.standardUserDefaults.setObject(value, forKey = ProfileScopedKey.of(viewModeKey))
    }

    actual fun loadShowMovies(profileId: Int): Boolean {
        val defaults = NSUserDefaults.standardUserDefaults
        val key = ProfileScopedKey.of(showMoviesKey, profileId)
        return if (defaults.objectForKey(key) == null) true else defaults.boolForKey(key)
    }

    actual fun saveShowMovies(profileId: Int, value: Boolean) {
        NSUserDefaults.standardUserDefaults.setBool(value, forKey = ProfileScopedKey.of(showMoviesKey, profileId))
    }
}
