package com.nuvio.app.features.calendar

internal expect object CalendarStorage {
    fun loadPayload(profileId: Int): String?
    fun savePayload(profileId: Int, payload: String)
    fun loadViewMode(): String?
    fun saveViewMode(value: String)
    fun loadShowMovies(profileId: Int): Boolean
    fun saveShowMovies(profileId: Int, value: Boolean)
}
