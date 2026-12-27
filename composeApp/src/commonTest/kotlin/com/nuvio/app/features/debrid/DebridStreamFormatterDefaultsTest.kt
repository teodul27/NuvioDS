package com.nuvio.app.features.debrid

import kotlin.test.Test
import kotlin.test.assertEquals

class DebridStreamFormatterDefaultsTest {
    private val formatter = DebridStreamFormatter()
    private val defaults = DebridSettings()
    private val previous = defaults.copy(streamNameTemplate = DebridStreamFormatterDefaults.PREVIOUS_NAME_TEMPLATE)

    private fun values(type: String?, service: String?, resolution: String? = "1080p") = mapOf(
        "stream.resolution" to resolution,
        "stream.type" to type,
        "service.shortName" to service,
    )

    @Test
    fun `the default name shows any other result exactly as before`() {
        listOf(
            values("debrid", service = "TB"),
            values("debrid", service = null),
            values("p2p", service = null, resolution = null),
            values("", service = "PM"),
            values(null, service = "AD"),
        ).forEach { values ->
            assertEquals(formatter.render(previous, values), formatter.render(defaults, values), values.toString())
        }
        assertEquals("1080p TB Instant", formatter.render(defaults, values("debrid", service = "TB")).first)
    }

    @Test
    fun `the default name shows built-in Usenet and media server results without the debrid cache`() {
        assertEquals("1080p Usenet", formatter.render(defaults, values("usenet", service = "Usenet")).first)
        assertEquals("1080p Plex", formatter.render(defaults, values("server", service = "Plex")).first)
        assertEquals("Usenet", formatter.render(defaults, values("usenet", service = "Usenet", resolution = null)).first)
    }

    @Test
    fun `TMDB duration fallback marks longer Usenet editions`() {
        val settings = defaults.copy(streamDescriptionTemplate = DebridStreamFormatterDefaults.DESCRIPTION_TEMPLATE)
        val values = mapOf(
            "stream.duration" to 8_100L,
            "stream.durationIsFallback" to true,
            "stream.durationLongerEdition" to true,
            "stream.durationEdition" to "Extended",
        )
        val description = formatter.render(settings, values).second
        assertEquals("⏱️ 2h 15m+ (Extended)", description)
    }

    @Test
    fun `a probed duration uses the actual time without an estimate suffix`() {
        val settings = defaults.copy(streamDescriptionTemplate = DebridStreamFormatterDefaults.DESCRIPTION_TEMPLATE)
        val description = formatter.render(
            settings,
            mapOf(
                "stream.duration" to 9_480L,
                "stream.durationIsFallback" to false,
                "stream.durationLongerEdition" to true,
                "stream.durationEdition" to "Extended",
            ),
        ).second
        assertEquals("⏱️ 2h 38m", description)
    }

    @Test
    fun `theatrical fallback is labeled without claiming a longer cut`() {
        val settings = defaults.copy(streamDescriptionTemplate = DebridStreamFormatterDefaults.DESCRIPTION_TEMPLATE)
        val description = formatter.render(
            settings,
            mapOf(
                "stream.duration" to 8_100L,
                "stream.durationIsFallback" to true,
                "stream.durationLongerEdition" to false,
                "stream.durationEdition" to "Theatrical",
            ),
        ).second
        assertEquals("⏱️ 2h 15m (Theatrical)", description)
    }

    @Test
    fun `duration formatting stays compatible when no fallback metadata is supplied`() {
        val settings = defaults.copy(streamDescriptionTemplate = DebridStreamFormatterDefaults.DESCRIPTION_TEMPLATE)
        val description = formatter.render(settings, mapOf("stream.duration" to 9_480L)).second
        assertEquals("⏱️ 2h 38m", description)
    }
}
