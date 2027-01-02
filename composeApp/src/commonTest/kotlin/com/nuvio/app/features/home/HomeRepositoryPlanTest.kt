package com.nuvio.app.features.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeRepositoryPlanTest {

    private fun definition(
        key: String,
        catalogId: String = key,
    ) = HomeCatalogDefinition(
        key = key,
        defaultTitle = key,
        catalogName = key,
        addonName = "Addon",
        manifestUrl = "https://example.test/manifest.json",
        type = "movie",
        catalogId = catalogId,
        supportsPagination = false,
        descriptorSignature = "sig-$key",
    )

    private fun pref(
        order: Int,
        enabled: Boolean = true,
        heroSourceEnabled: Boolean = false,
    ) = HomeCatalogPreference(
        customTitle = "",
        enabled = enabled,
        heroSourceEnabled = heroSourceEnabled,
        order = order,
    )

    @Test
    fun `hero sources are scheduled ahead of earlier enabled catalogs`() {
        val defs = listOf(
            definition("a"),
            definition("b"),
            definition("c"),
            definition("d"),
        )
        val snapshot = HomeCatalogSettingsSnapshot(
            heroEnabled = true,
            showCatalogType = true,
            hideUnreleasedContent = false,
            preferences = mapOf(
                "a" to pref(order = 0, enabled = true, heroSourceEnabled = false),
                "b" to pref(order = 1, enabled = true, heroSourceEnabled = false),
                "c" to pref(order = 2, enabled = true, heroSourceEnabled = true),
                "d" to pref(order = 3, enabled = false, heroSourceEnabled = true),
            ),
        )

        val plan = planHomeCatalogFetch(defs, snapshot)

        assertEquals(listOf("c", "d"), plan.heroDefinitions.map(HomeCatalogDefinition::key))
        assertEquals(listOf("a", "b"), plan.otherEnabledDefinitions.map(HomeCatalogDefinition::key))
        assertEquals(listOf("c", "d", "a", "b"), plan.allDefinitions.map(HomeCatalogDefinition::key))
        assertEquals(
            setOf("c|sig-c", "d|sig-d"),
            plan.heroSourceKeys,
        )
    }

    @Test
    fun `disabled non hero catalogs are skipped`() {
        val defs = listOf(
            definition("enabled_cat"),
            definition("hidden_cat"),
            definition("hidden_hero"),
        )
        val snapshot = HomeCatalogSettingsSnapshot(
            heroEnabled = true,
            showCatalogType = true,
            hideUnreleasedContent = false,
            preferences = mapOf(
                "enabled_cat" to pref(order = 0, enabled = true, heroSourceEnabled = false),
                "hidden_cat" to pref(order = 1, enabled = false, heroSourceEnabled = false),
                "hidden_hero" to pref(order = 2, enabled = false, heroSourceEnabled = true),
            ),
        )

        val plan = planHomeCatalogFetch(defs, snapshot)

        assertEquals(listOf("hidden_hero"), plan.heroDefinitions.map(HomeCatalogDefinition::key))
        assertEquals(listOf("enabled_cat"), plan.otherEnabledDefinitions.map(HomeCatalogDefinition::key))
        assertTrue(plan.allDefinitions.none { it.key == "hidden_cat" })
    }

    @Test
    fun `missing preferences cap implicit hero sources at selection limit`() {
        val defs = (1..6).map { index -> definition("c$index") }
        val snapshot = HomeCatalogSettingsSnapshot(
            heroEnabled = true,
            showCatalogType = true,
            hideUnreleasedContent = false,
            preferences = emptyMap(),
        )

        val plan = planHomeCatalogFetch(defs, snapshot)

        assertEquals(HomeCatalogSettingsRepository.HERO_SOURCE_SELECTION_LIMIT, plan.heroSourceKeys.size)
        assertEquals(listOf("c1", "c2"), plan.heroDefinitions.map(HomeCatalogDefinition::key))
        assertEquals(listOf("c3", "c4", "c5", "c6"), plan.otherEnabledDefinitions.map(HomeCatalogDefinition::key))
    }

    @Test
    fun `explicit hero sources are not diluted by newly added unconfigured catalogs`() {
        val defs = listOf(
            definition("new_addon_cat"),
            definition("hero_1"),
            definition("hero_2"),
            definition("regular"),
        )
        val snapshot = HomeCatalogSettingsSnapshot(
            heroEnabled = true,
            showCatalogType = true,
            hideUnreleasedContent = false,
            preferences = mapOf(
                "hero_1" to pref(order = 0, enabled = true, heroSourceEnabled = true),
                "hero_2" to pref(order = 1, enabled = true, heroSourceEnabled = true),
                "regular" to pref(order = 2, enabled = true, heroSourceEnabled = false),
            ),
        )

        val plan = planHomeCatalogFetch(defs, snapshot)

        assertEquals(setOf("hero_1|sig-hero_1", "hero_2|sig-hero_2"), plan.heroSourceKeys)
        assertEquals(listOf("hero_1", "hero_2"), plan.heroDefinitions.map(HomeCatalogDefinition::key))
        assertEquals(listOf("regular", "new_addon_cat"), plan.otherEnabledDefinitions.map(HomeCatalogDefinition::key))
    }

    @Test
    fun `one explicit hero source allows one unconfigured fallback up to limit`() {
        val defs = listOf(
            definition("hero_1"),
            definition("new_a"),
            definition("new_b"),
        )
        val snapshot = HomeCatalogSettingsSnapshot(
            heroEnabled = true,
            showCatalogType = true,
            hideUnreleasedContent = false,
            preferences = mapOf(
                "hero_1" to pref(order = 0, enabled = true, heroSourceEnabled = true),
            ),
        )

        val keys = resolveHeroSourceKeys(defs, snapshot)

        assertEquals(setOf("hero_1|sig-hero_1", "new_a|sig-new_a"), keys)
    }

    @Test
    fun `disabled hero produces empty hero source keys`() {
        val defs = listOf(definition("a"), definition("b"))
        val snapshot = HomeCatalogSettingsSnapshot(
            heroEnabled = false,
            showCatalogType = true,
            hideUnreleasedContent = false,
            preferences = mapOf(
                "a" to pref(order = 0, enabled = true, heroSourceEnabled = true),
                "b" to pref(order = 1, enabled = false, heroSourceEnabled = true),
            ),
        )

        val plan = planHomeCatalogFetch(defs, snapshot)

        assertTrue(plan.heroSourceKeys.isEmpty())
        assertTrue(plan.heroDefinitions.isEmpty())
        assertEquals(listOf("a"), plan.otherEnabledDefinitions.map(HomeCatalogDefinition::key))
    }

    @Test
    fun `all catalogs explicitly excluded from hero yields empty hero source keys`() {
        val defs = listOf(definition("a"), definition("b"))
        val snapshot = HomeCatalogSettingsSnapshot(
            heroEnabled = true,
            showCatalogType = true,
            hideUnreleasedContent = false,
            preferences = mapOf(
                "a" to pref(order = 0, enabled = true, heroSourceEnabled = false),
                "b" to pref(order = 1, enabled = true, heroSourceEnabled = false),
            ),
        )

        assertTrue(resolveHeroSourceKeys(defs, snapshot).isEmpty())
    }
}
