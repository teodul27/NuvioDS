package com.nuvio.app.features.debrid

import kotlin.test.Test
import kotlin.test.assertEquals

class DebridStreamFormatterDefaultsTest {
    private val formatter = DebridStreamFormatter()
    private val defaults = DebridSettings()
    @Test
    fun `the default name shows resolution availability and source`() {
        val values = mapOf(
            "stream.resolution" to "1080p",
            "service.cached" to true,
            "addon.name" to "Torrentio",
            "stream.size" to DebridTemplateBytes(8L shl 30),
            "stream.age" to "3d",
        )
        assertEquals("🚀1080p FHD ⚡ 🔍Torrentio 💾 8 GB 📅 3d", formatter.render(defaults, values).first)
        assertEquals("🚀1080p FHD ⏳ 🔍Torrentio 💾 8 GB 📅 3d",
            formatter.render(defaults, values + ("service.cached" to false)).first)
    }

    @Test
    fun `the default name handles missing resolution and availability`() {
        assertEquals("❓Unknown", formatter.render(defaults, emptyMap()).first)
        assertEquals("🔥4K UHD", formatter.render(defaults, mapOf("stream.resolution" to "2160p")).first)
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
