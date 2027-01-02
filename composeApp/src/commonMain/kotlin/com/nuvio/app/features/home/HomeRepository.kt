package com.nuvio.app.features.home

import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.addons.canBeRequestedWith
import com.nuvio.app.features.addons.requiredGenreDefault
import com.nuvio.app.features.catalog.fetchCatalogPage
import com.nuvio.app.core.poster.CustomPosterUrlRepository
import com.nuvio.app.core.poster.reapplyCustomPosterUrls
import com.nuvio.app.core.poster.withCustomPosterUrls
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.TmdbCollectionSourceResolver
import com.nuvio.app.features.collection.catalogRouteKey
import com.nuvio.app.features.collection.findCollectionCatalog
import com.nuvio.app.features.servers.ServerCatalog
import com.nuvio.app.features.trakt.TraktPublicListSourceResolver
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.math.absoluteValue
import kotlin.random.Random

object HomeRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val stateLock = SynchronizedObject()
    private val currentDefinitionsRef = atomic<List<HomeCatalogDefinition>>(emptyList())
    private val cachedSectionsRef = atomic<Map<String, HomeCatalogSection>>(emptyMap())
    private val attemptedKeysRef = atomic<Set<String>>(emptySet())
    private val inflightKeysRef = atomic<Set<String>>(emptySet())
    private val cachedCollectionHeroItemsRef = atomic<List<MetaPreview>>(emptyList())
    private val lastPublishedCatalogHeroEmptyRef = atomic(true)
    private val lastErrorMessageRef = atomic<String?>(null)
    private val heroLockedForRequestRef = atomic(false)
    private val collectionFallbackStartedRef = atomic(false)
    private val activeRequestKeyRef = atomic<String?>(null)
    private val currentRequestKeyRef = atomic<String?>(null)

    private var activeJob: Job? = null
    private var supplementalJob: Job? = null
    private var collectionHeroJob: Job? = null
    private var collectionHeroRequestKey: String? = null

    private var activeRequestKey: String?
        get() = activeRequestKeyRef.value
        set(value) {
            activeRequestKeyRef.value = value
        }
    private var currentRequestKey: String?
        get() = currentRequestKeyRef.value
        set(value) {
            currentRequestKeyRef.value = value
        }
    private var currentDefinitions: List<HomeCatalogDefinition>
        get() = currentDefinitionsRef.value
        set(value) {
            currentDefinitionsRef.value = value
        }
    private var cachedSections: Map<String, HomeCatalogSection>
        get() = cachedSectionsRef.value
        set(value) {
            cachedSectionsRef.value = value
        }
    private var attemptedKeys: Set<String>
        get() = attemptedKeysRef.value
        set(value) {
            attemptedKeysRef.value = value
        }
    private var inflightKeys: Set<String>
        get() = inflightKeysRef.value
        set(value) {
            inflightKeysRef.value = value
        }
    private var cachedCollectionHeroItems: List<MetaPreview>
        get() = cachedCollectionHeroItemsRef.value
        set(value) {
            cachedCollectionHeroItemsRef.value = value
        }
    private var lastPublishedCatalogHeroEmpty: Boolean
        get() = lastPublishedCatalogHeroEmptyRef.value
        set(value) {
            lastPublishedCatalogHeroEmptyRef.value = value
        }
    private var lastErrorMessage: String?
        get() = lastErrorMessageRef.value
        set(value) {
            lastErrorMessageRef.value = value
        }

    fun refresh(
        addons: List<ManagedAddon>,
        force: Boolean = false,
        definitions: List<HomeCatalogDefinition>? = null,
    ) {
        val activeAddons = addons.enabledAddons()
        val requests = definitions ?: buildHomeCatalogDefinitions(activeAddons)
        val requestCacheKeys = requests.mapTo(mutableSetOf(), HomeCatalogDefinition::cacheKey)
        val requestKey = requests.joinToString(separator = "|", transform = HomeCatalogDefinition::cacheKey)
        synchronized(stateLock) {
            currentDefinitions = requests
            cachedSections = cachedSections.filterKeys(requestCacheKeys::contains)
            currentRequestKey = requestKey

            if (!force && activeRequestKey == requestKey && _uiState.value.isLoading) return
            activeRequestKey = requestKey
            heroLockedForRequestRef.value = false
            collectionFallbackStartedRef.value = false
            attemptedKeys = emptySet()
            inflightKeys = emptySet()
        }
        supplementalJob?.cancel()
        supplementalJob = null

        if (requests.isEmpty()) {
            activeJob?.cancel()
            activeJob = null
            activeRequestKey = null
            cachedSections = emptyMap()
            lastErrorMessage = null
            publishCurrentState(
                isLoading = false,
                requestKey = requestKey,
            )
            collectionFallbackStartedRef.value = true
            ensureCollectionHeroFallback(
                addons = activeAddons,
                forceRefresh = force,
                refreshSources = true,
                requestKey = requestKey,
            )
            return
        }

        activeJob?.cancel()
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        activeJob = scope.launch {
            val settingsSnapshot = HomeCatalogSettingsRepository.snapshot()
            val plan = planHomeCatalogFetch(
                definitions = requests,
                snapshot = settingsSnapshot,
            )
            val scheduledRequests = plan.allDefinitions
            val heroSourceKeys = plan.heroSourceKeys

            if (scheduledRequests.isEmpty()) {
                if (activeRequestKey != requestKey) return@launch
                activeRequestKey = null
                publishCurrentState(
                    isLoading = false,
                    requestKey = requestKey,
                    heroSourcesResolved = true,
                )
                collectionFallbackStartedRef.value = true
                ensureCollectionHeroFallback(
                    addons = activeAddons,
                    forceRefresh = force,
                    refreshSources = true,
                    requestKey = requestKey,
                )
                return@launch
            }

            if (settingsSnapshot.heroEnabled && heroSourceKeys.isEmpty()) {
                publishCurrentState(
                    isLoading = true,
                    requestKey = requestKey,
                    heroSourcesResolved = true,
                )
                collectionFallbackStartedRef.value = true
                ensureCollectionHeroFallback(
                    addons = activeAddons,
                    forceRefresh = force,
                    refreshSources = true,
                    requestKey = requestKey,
                )
            }

            synchronized(stateLock) {
                if (activeRequestKey != requestKey) return@launch
                inflightKeys = scheduledRequests.mapTo(mutableSetOf(), HomeCatalogDefinition::cacheKey)
            }
            var heroReady = !settingsSnapshot.heroEnabled || heroSourceKeys.isEmpty()
            var completedCount = 0
            var firstErrorMessage: String? = null

            coroutineScope {
                val workChannel = Channel<HomeCatalogDefinition>(Channel.UNLIMITED)
                scheduledRequests.forEach(workChannel::trySend)
                workChannel.close()

                val resultsChannel = Channel<CatalogFetchEvent>(Channel.UNLIMITED)
                val workerCount = minOf(HOME_CATALOG_FETCH_CONCURRENCY, scheduledRequests.size)
                repeat(workerCount) {
                    launch {
                        for (request in workChannel) {
                            if (activeRequestKey != requestKey) break
                            val result = runCatchingCatalogFetch {
                                request.toSection(forceRefresh = force)
                            }
                            resultsChannel.trySend(CatalogFetchEvent.Completed(request, result))
                        }
                    }
                }

                var graceTimerJob: Job? = null
                try {
                    var remaining = scheduledRequests.size
                    while (remaining > 0) {
                        val event = resultsChannel.receive()
                        if (activeRequestKey != requestKey) return@coroutineScope

                        var shouldPublish = false
                        var heroJustReady = false
                        when (event) {
                            is CatalogFetchEvent.Completed -> {
                                val request = event.request
                                val cacheKey = request.cacheKey
                                val section = event.result.getOrNull()
                                if (firstErrorMessage == null) {
                                    firstErrorMessage = event.result.exceptionOrNull()?.message
                                }
                                lastErrorMessage = firstErrorMessage
                                val allHeroAttempted = synchronized(stateLock) {
                                    if (section != null) {
                                        cachedSections = cachedSections + (cacheKey to section)
                                    }
                                    attemptedKeys = attemptedKeys + cacheKey
                                    inflightKeys = inflightKeys - cacheKey
                                    attemptedKeys.containsAll(heroSourceKeys)
                                }
                                completedCount++
                                remaining--

                                if (!heroReady) {
                                    if (allHeroAttempted) {
                                        graceTimerJob?.cancel()
                                        graceTimerJob = null
                                        heroReady = true
                                        heroJustReady = true
                                        shouldPublish = true
                                    } else if (
                                        graceTimerJob == null &&
                                        cacheKey in heroSourceKeys &&
                                        hasDisplayableCatalogHeroItems(heroSourceKeys)
                                    ) {
                                        graceTimerJob = launch {
                                            delay(HERO_SECONDARY_SOURCE_GRACE_MS)
                                            resultsChannel.trySend(CatalogFetchEvent.HeroGraceExpired)
                                        }
                                    }
                                }

                                if (
                                    completedCount == 1 ||
                                    completedCount % HOME_CATALOG_PUBLISH_INTERVAL == 0
                                ) {
                                    shouldPublish = true
                                }
                            }

                            CatalogFetchEvent.HeroGraceExpired -> {
                                if (!heroReady) {
                                    heroReady = true
                                    heroJustReady = true
                                    heroLockedForRequestRef.value = true
                                    shouldPublish = true
                                }
                            }
                        }

                        if (shouldPublish) {
                            publishCurrentState(
                                isLoading = true,
                                requestKey = requestKey,
                                heroSourcesResolved = heroReady,
                                preserveHeroIfNonEmpty = !heroJustReady && heroLockedForRequestRef.value,
                            )
                        }

                        if (heroJustReady && lastPublishedCatalogHeroEmpty && !collectionFallbackStartedRef.value) {
                            collectionFallbackStartedRef.value = true
                            ensureCollectionHeroFallback(
                                addons = activeAddons,
                                forceRefresh = force,
                                refreshSources = true,
                                requestKey = requestKey,
                            )
                        }
                    }
                } finally {
                    graceTimerJob?.cancel()
                    resultsChannel.close()
                }
            }

            if (activeRequestKey != requestKey) return@launch

            lastErrorMessage = firstErrorMessage
            activeRequestKey = null
            publishCurrentState(
                isLoading = false,
                requestKey = requestKey,
                heroSourcesResolved = true,
                preserveHeroIfNonEmpty = heroLockedForRequestRef.value,
            )
            if (lastPublishedCatalogHeroEmpty && !collectionFallbackStartedRef.value) {
                collectionFallbackStartedRef.value = true
                ensureCollectionHeroFallback(
                    addons = activeAddons,
                    forceRefresh = force,
                    refreshSources = true,
                    requestKey = requestKey,
                )
            }
        }
    }

    fun applyCurrentSettings() {
        heroLockedForRequestRef.value = false
        val requestKey = currentRequestKey
        publishCurrentState(
            isLoading = _uiState.value.isLoading,
            requestKey = requestKey,
        )
        ensureCollectionHeroFallback(
            addons = AddonRepository.uiState.value.addons.enabledAddons(),
            forceRefresh = false,
            refreshSources = false,
            requestKey = requestKey,
        )
        fetchNewlyEnabledDefinitions(requestKey)
    }

    private fun fetchNewlyEnabledDefinitions(requestKey: String?) {
        if (requestKey == null) return
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        val missing = synchronized(stateLock) {
            if (currentRequestKey != requestKey) return
            val definitions = currentDefinitions
            if (definitions.isEmpty()) return
            val plan = planHomeCatalogFetch(definitions, snapshot)
            val cached = cachedSections
            val attempted = attemptedKeys
            val inflight = inflightKeys
            val candidates = plan.allDefinitions.filter { definition ->
                definition.cacheKey !in cached &&
                    definition.cacheKey !in attempted &&
                    definition.cacheKey !in inflight
            }
            if (candidates.isEmpty()) return
            inflightKeys = inflight + candidates.map(HomeCatalogDefinition::cacheKey)
            candidates
        }

        val previousJob = supplementalJob
        supplementalJob = scope.launch {
            previousJob?.join()
            if (currentRequestKey != requestKey) return@launch
            coroutineScope {
                val workChannel = Channel<HomeCatalogDefinition>(Channel.UNLIMITED)
                missing.forEach(workChannel::trySend)
                workChannel.close()
                val resultsChannel = Channel<CatalogFetchEvent.Completed>(Channel.UNLIMITED)
                val workerCount = minOf(HOME_CATALOG_FETCH_CONCURRENCY, missing.size)
                repeat(workerCount) {
                    launch {
                        for (request in workChannel) {
                            if (currentRequestKey != requestKey) break
                            val result = runCatchingCatalogFetch {
                                request.toSection(forceRefresh = false)
                            }
                            resultsChannel.trySend(CatalogFetchEvent.Completed(request, result))
                        }
                    }
                }
                try {
                    repeat(missing.size) {
                        val event = resultsChannel.receive()
                        if (currentRequestKey != requestKey) return@coroutineScope
                        val cacheKey = event.request.cacheKey
                        val section = event.result.getOrNull()
                        synchronized(stateLock) {
                            if (currentRequestKey != requestKey) return@coroutineScope
                            if (section != null) {
                                cachedSections = cachedSections + (cacheKey to section)
                            }
                            attemptedKeys = attemptedKeys + cacheKey
                            inflightKeys = inflightKeys - cacheKey
                        }
                        publishCurrentState(
                            isLoading = _uiState.value.isLoading,
                            requestKey = requestKey,
                        )
                    }
                } finally {
                    resultsChannel.close()
                }
            }
        }
    }

    private fun hasDisplayableCatalogHeroItems(heroSourceKeys: Set<String>): Boolean {
        if (heroSourceKeys.isEmpty()) return false
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        val todayIsoDate = if (snapshot.hideUnreleasedContent) CurrentDateProvider.todayIsoDate() else null
        return currentDefinitions.any { definition ->
            if (definition.cacheKey !in heroSourceKeys) return@any false
            val section = cachedSections[definition.cacheKey] ?: return@any false
            val items = if (todayIsoDate == null) section.items else section.filterReleasedItems(todayIsoDate).items
            items.isNotEmpty()
        }
    }

    fun clear() {
        activeJob?.cancel()
        activeJob = null
        supplementalJob?.cancel()
        supplementalJob = null
        collectionHeroJob?.cancel()
        collectionHeroJob = null
        collectionHeroRequestKey = null
        synchronized(stateLock) {
            activeRequestKey = null
            currentRequestKey = null
            currentDefinitions = emptyList()
            cachedSections = emptyMap()
            attemptedKeys = emptySet()
            inflightKeys = emptySet()
            cachedCollectionHeroItems = emptyList()
            heroLockedForRequestRef.value = false
            collectionFallbackStartedRef.value = false
            lastPublishedCatalogHeroEmpty = true
            lastErrorMessage = null
        }
        _uiState.value = HomeUiState()
    }

    private fun publishCurrentState(
        isLoading: Boolean,
        requestKey: String?,
        heroSourcesResolved: Boolean = !isLoading,
        preserveHeroIfNonEmpty: Boolean = false,
    ) {
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        val preferences = snapshot.preferences
        val todayIsoDate = if (snapshot.hideUnreleasedContent) CurrentDateProvider.todayIsoDate() else null
        CustomPosterUrlRepository.ensureLoaded()
        val posterPattern = CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.HOME)
        fun HomeCatalogSection.withReleaseFilter(): HomeCatalogSection =
            if (todayIsoDate == null) this else filterReleasedItems(todayIsoDate)
        fun HomeCatalogSection.withPosterOverlay(): HomeCatalogSection =
            copy(items = items.reapplyCustomPosterUrls(posterPattern))

        val definitions = currentDefinitions
        val sectionsSnapshot = cachedSections
        val sections = definitions
            .sortedBy { definition -> preferences[definition.key]?.order ?: Int.MAX_VALUE }
            .mapNotNull { definition ->
                val preference = preferences[definition.key]
                if (preference?.enabled == false) return@mapNotNull null

                val section = sectionsSnapshot[definition.cacheKey]
                    ?.withPosterOverlay()
                    ?.withReleaseFilter()
                    ?: return@mapNotNull null
                if (section.items.isEmpty()) return@mapNotNull null
                val customTitle = preference?.customTitle.orEmpty()
                section.copy(
                    title = customTitle.ifBlank { definition.titleFor(snapshot.showCatalogType) },
                )
            }

        val currentHeroItems = _uiState.value.heroItems
        if (snapshot.heroEnabled && (!heroSourcesResolved || (preserveHeroIfNonEmpty && currentHeroItems.isNotEmpty()))) {
            _uiState.value = HomeUiState(
                isLoading = isLoading,
                heroItems = currentHeroItems,
                sections = sections,
                errorMessage = if (sections.isEmpty()) lastErrorMessage else null,
            )
            return
        }

        val heroSourceKeys = resolveHeroSourceKeys(definitions, snapshot)
        val catalogHeroItems = if (snapshot.heroEnabled) {
            val heroRandom = Random((requestKey?.hashCode() ?: 0).absoluteValue + 1)
            definitions
                .filter { definition -> definition.cacheKey in heroSourceKeys }
                .mapNotNull { definition -> sectionsSnapshot[definition.cacheKey] }
                .map { section -> section.withPosterOverlay().withReleaseFilter() }
                .flatMap { section -> section.items }
                .distinctBy { item -> "${item.type}:${item.id}" }
                .shuffled(heroRandom)
                .take(HOME_HERO_ITEM_LIMIT)
        } else {
            emptyList()
        }
        lastPublishedCatalogHeroEmpty = snapshot.heroEnabled && catalogHeroItems.isEmpty()
        val heroItems = if (snapshot.heroEnabled) {
            catalogHeroItems.ifEmpty { cachedCollectionHeroItems }
        } else {
            emptyList()
        }

        _uiState.value = HomeUiState(
            isLoading = isLoading,
            heroItems = heroItems,
            sections = sections,
            errorMessage = if (sections.isEmpty()) lastErrorMessage else null,
        )
    }

    private suspend fun HomeCatalogDefinition.toSection(forceRefresh: Boolean): HomeCatalogSection {
        serverConnectionId?.let { connectionId -> return toServerSection(connectionId) }
        CustomPosterUrlRepository.ensureLoaded()
        val pattern = CustomPosterUrlRepository.patternForScreen(com.nuvio.app.core.poster.CustomPosterScreen.HOME)
        val page = fetchCatalogPage(
            manifestUrl = manifestUrl,
            type = type,
            catalogId = catalogId,
            genre = genre,
            maxItems = HOME_CATALOG_PREVIEW_FETCH_LIMIT,
            forceRefresh = forceRefresh,
        )
        val items = if (pattern.isNotBlank()) {
            page.items.withCustomPosterUrls(pattern)
        } else {
            page.items
        }
        if (items.isEmpty()) {
            return HomeCatalogSection(
                key = key,
                title = defaultTitle,
                subtitle = addonName,
                addonName = addonName,
                target = CatalogTarget.Addon(
                    manifestUrl = manifestUrl,
                    contentType = type,
                    catalogId = catalogId,
                    genre = genre,
                    supportsPagination = supportsPagination,
                ),
                items = emptyList(),
                availableItemCount = 0,
                hasMore = false,
            )
        }

        return HomeCatalogSection(
            key = key,
            title = defaultTitle,
            subtitle = addonName,
            addonName = addonName,
            target = CatalogTarget.Addon(
                manifestUrl = manifestUrl,
                contentType = type,
                catalogId = catalogId,
                genre = genre,
                supportsPagination = supportsPagination,
            ),
            items = items,
            availableItemCount = page.rawItemCount,
            hasMore = supportsPagination && page.nextSkip != null,
        )
    }

    private suspend fun HomeCatalogDefinition.toServerSection(connectionId: String): HomeCatalogSection {
        val target = CatalogTarget.Server(connectionId, catalogId, type)
        val page = ServerCatalog.page(target, skip = 0, limit = HOME_CATALOG_PREVIEW_FETCH_LIMIT)
        return HomeCatalogSection(
            key = key,
            title = defaultTitle,
            subtitle = addonName,
            addonName = addonName,
            target = target,
            items = page.items,
            availableItemCount = page.rawItemCount,
            hasMore = page.nextSkip != null,
        )
    }

    private fun ensureCollectionHeroFallback(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean,
        refreshSources: Boolean,
        requestKey: String?,
    ) {
        if (!lastPublishedCatalogHeroEmpty) return
        val snapshot = HomeCatalogSettingsRepository.snapshot()
        if (!snapshot.heroEnabled) return
        val collections = enabledCollectionsForHero(snapshot)
        if (collections.isEmpty()) {
            cachedCollectionHeroItems = emptyList()
            collectionHeroRequestKey = null
            return
        }

        val nextRequestKey = collectionHeroRequestKey(
            collections = collections,
            addons = addons,
            snapshot = snapshot,
            requestKey = requestKey,
        )
        if (!refreshSources && collectionHeroRequestKey == nextRequestKey) return

        collectionHeroJob?.cancel()
        collectionHeroRequestKey = nextRequestKey
        cachedCollectionHeroItems = emptyList()
        publishCurrentState(
            isLoading = _uiState.value.isLoading,
            requestKey = requestKey,
            heroSourcesResolved = true,
        )

        collectionHeroJob = scope.launch {
            val sources = collectionHeroSources(collections)
            val sourceResults = sources.map { source ->
                async {
                    runCatchingCatalogFetch {
                        source.resolveCollectionHeroItems(
                            addons = addons,
                            forceRefresh = forceRefresh,
                        )
                    }.getOrDefault(emptyList())
                }
            }.awaitAll()
            if (collectionHeroRequestKey != nextRequestKey) return@launch
            val random = Random((nextRequestKey.hashCode()).absoluteValue + 7)
            cachedCollectionHeroItems = roundRobinCollectionHeroItems(sourceResults)
                .distinctBy { item -> item.stableKey() }
                .shuffled(random)
                .take(HOME_HERO_ITEM_LIMIT)
            publishCurrentState(
                isLoading = _uiState.value.isLoading,
                requestKey = requestKey,
                heroSourcesResolved = true,
            )
        }
    }

    private fun enabledCollectionsForHero(snapshot: HomeCatalogSettingsSnapshot): List<Collection> {
        val preferences = snapshot.preferences
        return CollectionRepository.collections.value
            .filter { collection ->
                collection.folders.isNotEmpty() &&
                    preferences["collection_${collection.id}"]?.enabled != false
            }
            .sortedBy { collection ->
                preferences["collection_${collection.id}"]?.order ?: Int.MAX_VALUE
            }
    }

    private fun collectionHeroSources(collections: List<Collection>): List<CollectionSource> =
        collections
            .flatMap { collection -> collection.folders }
            .flatMap { folder -> folder.resolvedSources }
            .take(HOME_COLLECTION_HERO_SOURCE_LIMIT)

    private suspend fun CollectionSource.resolveCollectionHeroItems(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean,
    ): List<MetaPreview> {
        val page = when {
            isTmdb -> TmdbCollectionSourceResolver.resolve(source = this, page = 1)
            isTrakt -> TraktPublicListSourceResolver.resolve(source = this, page = 1)
            else -> {
                val catalogSource = addonCatalogSource() ?: return emptyList()
                val resolvedCatalog = addons.findCollectionCatalog(catalogSource) ?: return emptyList()
                val genre = catalogSource.genre?.takeIf { it.isNotBlank() }
                    ?: resolvedCatalog.catalog.requiredGenreDefault()
                if (!resolvedCatalog.catalog.canBeRequestedWith(genre)) return emptyList()
                fetchCatalogPage(
                    manifestUrl = resolvedCatalog.addon.manifestUrl,
                    type = catalogSource.type,
                    catalogId = catalogSource.catalogId,
                    genre = genre,
                    maxItems = HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT,
                    forceRefresh = forceRefresh,
                )
            }
        }
        val items = page.items
        return if (HomeCatalogSettingsRepository.snapshot().hideUnreleasedContent) {
            items.filterReleasedItems(CurrentDateProvider.todayIsoDate())
        } else {
            items
        }
    }

    private fun roundRobinCollectionHeroItems(sourceResults: List<List<MetaPreview>>): List<MetaPreview> {
        val iterators = sourceResults.filter { it.isNotEmpty() }.map { it.iterator() }
        if (iterators.isEmpty()) return emptyList()
        val merged = mutableListOf<MetaPreview>()
        var hasMore = true
        while (hasMore && merged.size < HOME_COLLECTION_HERO_SOURCE_LIMIT * HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT) {
            hasMore = false
            iterators.forEach { iterator ->
                if (iterator.hasNext()) {
                    merged.add(iterator.next())
                    hasMore = true
                }
            }
        }
        return merged
    }

    private fun collectionHeroRequestKey(
        collections: List<Collection>,
        addons: List<ManagedAddon>,
        snapshot: HomeCatalogSettingsSnapshot,
        requestKey: String?,
    ): String = buildString {
        append(requestKey.orEmpty())
        append("|hideUnreleased=")
        append(snapshot.hideUnreleasedContent)
        append("|collections=")
        collections.forEach { collection ->
            val preference = snapshot.preferences["collection_${collection.id}"]
            append(collection.id)
            append(":")
            append(preference?.order ?: Int.MAX_VALUE)
            append(":")
            collection.folders.forEach { folder ->
                append(folder.id)
                append("[")
                folder.resolvedSources.forEach { source ->
                    append(collectionSourceKey(source))
                    append(",")
                }
                append("]")
            }
            append(";")
        }
        append("|addons=")
        addons.forEach { addon ->
            append(addon.manifest?.id.orEmpty())
            append(":")
            append(addon.manifestUrl)
            append(":")
            append(addon.manifest?.catalogs?.size ?: 0)
            append(";")
        }
    }

    private fun collectionSourceKey(source: CollectionSource): String =
        source.catalogRouteKey()
}

private const val HOME_HERO_ITEM_LIMIT = 8
private const val HOME_COLLECTION_HERO_SOURCE_LIMIT = 6
private const val HOME_COLLECTION_HERO_SOURCE_ITEM_LIMIT = 8
private const val HOME_CATALOG_FETCH_CONCURRENCY = 6
private const val HOME_CATALOG_FETCH_TIMEOUT_MS = 15_000L
private const val HERO_SECONDARY_SOURCE_GRACE_MS = 1_500L
private const val HOME_CATALOG_PREVIEW_FETCH_LIMIT = 18
private const val HOME_CATALOG_PUBLISH_INTERVAL = 2

private sealed interface CatalogFetchEvent {
    data class Completed(
        val request: HomeCatalogDefinition,
        val result: Result<HomeCatalogSection>,
    ) : CatalogFetchEvent

    data object HeroGraceExpired : CatalogFetchEvent
}

private suspend fun <T> runCatchingCatalogFetch(
    block: suspend () -> T,
): Result<T> =
    try {
        Result.success(withTimeout(HOME_CATALOG_FETCH_TIMEOUT_MS) { block() })
    } catch (error: TimeoutCancellationException) {
        Result.failure(error)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        Result.failure(error)
    }

internal data class HomeCatalogFetchPlan(
    val heroDefinitions: List<HomeCatalogDefinition>,
    val otherEnabledDefinitions: List<HomeCatalogDefinition>,
    val heroSourceKeys: Set<String>,
) {
    val allDefinitions: List<HomeCatalogDefinition>
        get() = heroDefinitions + otherEnabledDefinitions
}

internal fun resolveHeroSourceKeys(
    definitions: List<HomeCatalogDefinition>,
    snapshot: HomeCatalogSettingsSnapshot,
): Set<String> {
    if (!snapshot.heroEnabled) return emptySet()
    val ordered = definitions.sortedBy { definition ->
        snapshot.preferences[definition.key]?.order ?: Int.MAX_VALUE
    }
    val result = linkedSetOf<String>()
    ordered.forEach { definition ->
        if (snapshot.preferences[definition.key]?.heroSourceEnabled == true) {
            result.add(definition.cacheKey)
        }
    }
    // Avoid treating every unconfigured catalog as a hero source when preferences have not been normalized yet.
    if (result.size < HomeCatalogSettingsRepository.HERO_SOURCE_SELECTION_LIMIT) {
        ordered
            .asSequence()
            .filter { definition -> snapshot.preferences[definition.key] == null }
            .take(HomeCatalogSettingsRepository.HERO_SOURCE_SELECTION_LIMIT - result.size)
            .forEach { definition -> result.add(definition.cacheKey) }
    }
    return result
}

internal fun planHomeCatalogFetch(
    definitions: List<HomeCatalogDefinition>,
    snapshot: HomeCatalogSettingsSnapshot,
): HomeCatalogFetchPlan {
    val heroSourceKeys = resolveHeroSourceKeys(definitions, snapshot)
    val orderedDefinitions = definitions.sortedBy { definition ->
        snapshot.preferences[definition.key]?.order ?: Int.MAX_VALUE
    }
    val heroDefinitions = mutableListOf<HomeCatalogDefinition>()
    val otherEnabledDefinitions = mutableListOf<HomeCatalogDefinition>()
    orderedDefinitions.forEach { definition ->
        val preference = snapshot.preferences[definition.key]
        val isHero = definition.cacheKey in heroSourceKeys
        val isEnabled = preference?.enabled != false
        when {
            isHero -> heroDefinitions.add(definition)
            isEnabled -> otherEnabledDefinitions.add(definition)
        }
    }
    return HomeCatalogFetchPlan(
        heroDefinitions = heroDefinitions,
        otherEnabledDefinitions = otherEnabledDefinitions,
        heroSourceKeys = heroSourceKeys,
    )
}
