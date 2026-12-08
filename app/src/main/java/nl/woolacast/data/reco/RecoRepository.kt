package nl.woolacast.data.reco

import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import nl.woolacast.data.ChartRepository
import nl.woolacast.data.apple.AppleCatalogApi
import nl.woolacast.data.apple.LookupResult
import nl.woolacast.data.dataset.ChartsDataset
import nl.woolacast.data.local.LocalStore
import nl.woolacast.domain.Catalog
import nl.woolacast.domain.Category
import nl.woolacast.domain.ChartEntry
import nl.woolacast.domain.ChartLevel
import nl.woolacast.domain.ChartQuery
import nl.woolacast.domain.SourceId

/** Alles wat Ontdek voor jou klaarzet, in één keer berekend. */
data class DiscoverPicks(
    /** "Misschien vind je dit leuk". */
    val forYou: List<Suggestion> = emptyList(),
    /** "Groot elders, nog niet hier". */
    val abroad: List<Suggestion> = emptyList(),
    /** "Afleveringen voor jou". */
    val episodes: List<Suggestion> = emptyList(),
    /** Jouw genres, zwaarste eerst; voor de stijgers in jouw genres. */
    val categories: List<Category> = emptyList(),
    /** Staat er iets in je bibliotheek? Zo niet, dan vraagt Ontdek naar je smaak. */
    val hasLibrary: Boolean = false
)

/**
 * Zoekt podcasts die bij je passen. Alles gebeurt op het toestel: het profiel
 * komt uit je eigen bibliotheek en wat je luisterde, en de kandidaten komen uit
 * de hitlijsten, de tips en de lijsten van andere landen die de app toch al
 * kent. Naar buiten gaan alleen opzoekingen in de catalogus (welk genre, welke
 * show hoort bij dit id), nooit iets over jou.
 */
class RecoRepository(
    private val charts: ChartRepository,
    private val catalog: AppleCatalogApi,
    private val store: LocalStore,
    private val dataset: ChartsDataset? = null
) {

    private val genreCache = mutableMapOf<String, String>()

    /** "Misschien vind je dit leuk", op basis van je bibliotheek. */
    suspend fun forLibrary(countryCode: String, limit: Int = 12): List<Suggestion> =
        discover(countryCode, limit).forYou

    /** Alles voor Ontdek tegelijk; wat niet lukt, blijft gewoon leeg. */
    suspend fun discover(countryCode: String, limit: Int = 12): DiscoverPicks = coroutineScope {
        val shows = library()
        val genres = genresOf(shows.filter { it.genre == null }.map { it.id }, countryCode)
        val avoided = store.dismissedReco.value.map { Avoided(it.id, it.publisher, normalise(it.genre)) }
        val liked = store.likedGenres.value.map { Catalog.category(it) }.filterNot { it.isAll }.map { it.label }
        val profile = Recommender.profile(shows, { id -> normalise(genres[id]) }, liked, avoided)
        if (profile.isEmpty) return@coroutineScope DiscoverPicks(hasLibrary = false)

        val categories = profile.topGenres(3).mapNotNull { categoryFor(it) }.distinct()
        val exclude = profile.known + profile.dismissed

        val forYou = async { forYou(profile, categories, countryCode, limit) }
        val abroad = async { runCatching { abroad(categories.take(2), countryCode, exclude) }.getOrDefault(emptyList()) }
        val episodes = async { runCatching { episodes(categories.take(2), countryCode, exclude) }.getOrDefault(emptyList()) }
        DiscoverPicks(
            forYou = forYou.await(),
            abroad = abroad.await(),
            episodes = episodes.await(),
            categories = categories,
            hasLibrary = shows.isNotEmpty()
        )
    }

    private suspend fun forYou(
        profile: TasteProfile,
        categories: List<Category>,
        countryCode: String,
        limit: Int
    ): List<Suggestion> = coroutineScope {
        val fromCharts = async { chartsFor(countryCode, categories.ifEmpty { listOf(Catalog.defaultCategory) }) }
        val overall = async { chartsFor(countryCode, listOf(Catalog.defaultCategory)) }
        val tips = async { runCatching { dataset?.tips(countryCode)?.entries.orEmpty() }.getOrDefault(emptyList()) }
        val fresh = async { runCatching { newShows(countryCode) }.getOrDefault(emptyList()) }

        val knownTitles = library().associate { it.id to it.title }
        val tipList = tips.await().map { it.copy(genre = normalise(it.genre) ?: it.genre) }
        val candidates = fromCharts.await().map { Candidate(it) } +
            Discovery.tipCandidates(tipList) +
            Discovery.coMentioned(tipList, knownTitles) +
            fresh.await().map { Candidate(it, Origin.NEW) }
        val ranked = Recommender.rankCandidates(profile, candidates, limit)
        Recommender.withExploration(ranked, Recommender.explore(profile, overall.await()))
    }

    /**
     * "Groot elders": de lijsten van jouw genres in een paar buurlanden naast
     * die van hier gelegd. De ranglijsten komen uit de dataset (een paar
     * kilobyte per lijst); alleen de winnaars worden opgezocht.
     */
    private suspend fun abroad(
        categories: List<Category>,
        countryCode: String,
        exclude: Set<String>
    ): List<Suggestion> = coroutineScope {
        val source = dataset ?: return@coroutineScope emptyList()
        val real = categories.filterNot { it.isAll }.ifEmpty { return@coroutineScope emptyList() }
        val neighbours = Discovery.neighboursOf(countryCode)

        val charts = real.map { category ->
            async {
                val home = latest(source, countryCode, category)
                val foreign = neighbours.map { code ->
                    async {
                        ForeignChart(code, Catalog.country(code).label, category.label, latest(source, code, category))
                    }
                }.awaitAll().filter { it.ranks.isNotEmpty() }
                home to foreign
            }
        }.awaitAll()

        // Over de genres heen: om de beurt een genre, zodat het zwaarste niet alles opeist.
        val perGenre = charts.map { (home, foreign) -> Discovery.abroad(home, foreign, exclude) }
        val picks = mutableListOf<AbroadPick>()
        val seen = mutableSetOf<String>()
        val queues = perGenre.map { it.toMutableList() }
        while (picks.size < 12 && queues.any { it.isNotEmpty() }) {
            for (queue in queues) {
                val next = queue.removeFirstOrNull() ?: continue
                if (seen.add(next.id) && picks.size < 12) picks += next
            }
        }
        if (picks.isEmpty()) return@coroutineScope emptyList()

        val found = lookup(picks.map { it.id }, countryCode).toMutableMap()
        // Wat de winkel hier niet kent, staat wel in die van het andere land.
        picks.filter { it.id !in found }.groupBy { it.countryCode }.forEach { (code, missing) ->
            found += lookup(missing.map { it.id }, code)
        }
        picks.mapNotNull { pick ->
            val hit = found[pick.id] ?: return@mapNotNull null
            Suggestion(hit.toEntry(pick.rank, pick.id, normalise(hit.primaryGenreName) ?: pick.categoryLabel), 0.0, pick.reason)
        }
    }

    /** De laatst vastgelegde dag van een lijst: id → plaats. */
    private suspend fun latest(source: ChartsDataset, countryCode: String, category: Category): Map<String, Int> {
        val query = ChartQuery(SourceId.APPLE, Catalog.country(countryCode), category, ChartLevel.SHOWS)
        val days = runCatching { source.history(query)?.days }.getOrNull().orEmpty()
        return days.maxByOrNull { it.key }?.value.orEmpty()
    }

    /** "Afleveringen voor jou": Apple's afleveringenlijst van jouw genres. */
    private suspend fun episodes(
        categories: List<Category>,
        countryCode: String,
        exclude: Set<String>
    ): List<Suggestion> = coroutineScope {
        val source = dataset ?: return@coroutineScope emptyList()
        val country = Catalog.country(countryCode)
        val lists = categories.filterNot { it.isAll }.map { category ->
            async {
                val chart = runCatching {
                    source.episodesByCategory(ChartQuery(SourceId.APPLE, country, category, ChartLevel.EPISODES))
                }.getOrNull()
                category.label to chart?.entries.orEmpty()
            }
        }.awaitAll().filter { it.second.isNotEmpty() }
        Discovery.episodes(lists, exclude)
    }

    /** Apple's "Nieuwe programma's", met hun genre erbij. */
    private suspend fun newShows(countryCode: String): List<ChartEntry> {
        val entries = dataset?.newShows(countryCode).orEmpty()
        if (entries.isEmpty()) return emptyList()
        val genres = genresOf(entries.map { it.id }, countryCode)
        return entries.map { it.copy(genre = normalise(genres[it.id])) }
    }

    /** "Lijkt hierop", op de pagina van één podcast. */
    suspend fun similarTo(
        showId: String,
        title: String,
        publisher: String,
        genre: String?,
        description: String?,
        countryCode: String,
        limit: Int = 8
    ): List<Suggestion> = coroutineScope {
        val category = genre?.let { categoryFor(it) } ?: Catalog.defaultCategory
        val uitLijst = async { chartsFor(countryCode, listOf(category, Catalog.defaultCategory)) }
        // Shows van dezelfde maker staan zelden samen in één lijst; die haalt
        // een zoekopdracht op naam er wel bij.
        val vanMaker = async { byPublisher(publisher, countryCode) }
        // En wat een redactie in hetzelfde artikel noemde.
        val samen = async {
            runCatching {
                Discovery.coMentionedWith(showId, title, dataset?.tips(countryCode)?.entries.orEmpty())
            }.getOrDefault(emptyList())
        }
        val eigenGenre = normalise(genre) ?: genre
        Recommender.similarTo(
            title = title,
            publisher = publisher,
            genre = eigenGenre,
            description = description,
            showId = showId,
            candidates = vanMaker.await() + uitLijst.await(),
            limit = limit,
            extra = samen.await(),
            dismissed = store.dismissedReco.value.map { it.id }.toSet()
        )
    }

    /**
     * Wat er in je bibliotheek staat en wat je luisterde. Gevolgd weegt
     * zwaarder dan bewaard; uitgeluisterd weegt het zwaarst.
     */
    private fun library(): List<LibraryShow> {
        val listened = store.listenedShows.value
        val listensAtAll = listened.values.any { it.started > 0 }
        val monthAgo = LocalDate.now().minusDays(30).toString()
        val saved = (store.saved.value + store.queue.value).filter { it.showId.isNotBlank() }
        val shows = mutableMapOf<String, LibraryShow>()
        for (follow in store.follows.value) {
            val usage = listened[follow.id]
            shows[follow.id] = LibraryShow(
                id = follow.id,
                title = follow.title,
                publisher = follow.publisher,
                genre = normalise(follow.genre),
                weight = Recommender.weight(
                    Usage(
                        followed = true,
                        saved = saved.any { it.showId == follow.id },
                        finished = usage?.finished ?: 0,
                        started = usage?.started ?: 0,
                        followedLongAgo = (follow.followedAt ?: monthAgo) < monthAgo,
                        listensAtAll = listensAtAll
                    )
                ),
                about = follow.about
            )
        }
        for (episode in saved) {
            if (shows.containsKey(episode.showId)) continue
            val usage = listened[episode.showId]
            shows[episode.showId] = LibraryShow(
                episode.showId, episode.showTitle, "",
                weight = Recommender.weight(Usage(saved = true, finished = usage?.finished ?: 0, started = usage?.started ?: 0))
            )
        }
        // Wat je luisterde zonder het te volgen of te bewaren, telt ook.
        for ((id, usage) in listened) {
            if (shows.containsKey(id) || id.isBlank()) continue
            val weight = Recommender.weight(Usage(finished = usage.finished, started = usage.started))
            shows[id] = LibraryShow(id, usage.title, "", weight = weight)
        }
        return shows.values.toList()
    }

    /** Eén opzoeking voor de hele bibliotheek; Apple neemt tot vijftig ids tegelijk. */
    private suspend fun genresOf(ids: List<String>, countryCode: String): Map<String, String> {
        val missing = ids.filter { it.isNotBlank() && it.all(Char::isDigit) && it !in genreCache }
        if (missing.isEmpty()) return genreCache
        withContext(Dispatchers.IO) {
            missing.chunked(40).forEach { groep ->
                runCatching { catalog.lookupMany(groep.joinToString(","), countryCode) }
                    .getOrNull()?.results.orEmpty()
                    .forEach { hit ->
                        val id = hit.collectionId?.toString() ?: return@forEach
                        hit.primaryGenreName?.let { genreCache[id] = it }
                    }
            }
        }
        return genreCache
    }

    /** Shows opzoeken op id; geeft wat de winkel van dit land kent. */
    private suspend fun lookup(ids: List<String>, countryCode: String): Map<String, LookupResult> =
        withContext(Dispatchers.IO) {
            ids.filter { it.all(Char::isDigit) }.chunked(40).flatMap { groep ->
                runCatching { catalog.lookupMany(groep.joinToString(","), countryCode) }
                    .getOrNull()?.results.orEmpty()
            }.mapNotNull { hit -> hit.collectionId?.toString()?.let { it to hit } }.toMap()
        }

    private suspend fun chartsFor(
        countryCode: String,
        categories: List<Category>
    ): List<ChartEntry> = coroutineScope {
        val country = Catalog.country(countryCode)
        categories.distinct().map { category ->
            async {
                runCatching {
                    charts.chart(
                        ChartQuery(SourceId.APPLE, country, category, ChartLevel.SHOWS)
                    ).entries.map { entry ->
                        // Eén taal voor genres, zodat het profiel en de lijst elkaar verstaan.
                        entry.copy(genre = normalise(entry.genre) ?: category.takeUnless { it.isAll }?.label ?: entry.genre)
                    }
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()
    }

    private suspend fun byPublisher(publisher: String, countryCode: String): List<ChartEntry> {
        if (publisher.isBlank()) return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                catalog.search(term = publisher, country = countryCode, limit = 12).results
            }.getOrDefault(emptyList()).mapIndexedNotNull { index, hit ->
                val id = hit.collectionId?.toString() ?: return@mapIndexedNotNull null
                hit.toEntry(index + 1, id, normalise(hit.primaryGenreName) ?: hit.primaryGenreName)
            }
        }
    }

    private fun LookupResult.toEntry(rank: Int, id: String, genre: String?) = ChartEntry(
        rank = rank,
        id = id,
        title = collectionName.orEmpty(),
        publisher = artistName.orEmpty(),
        artworkUrl = artworkUrl600 ?: artworkUrl100,
        genre = genre,
        storeUrl = null,
        feedUrl = feedUrl
    )

    /** Een genrenaam in welke taal of vorm ook, naar de naam van onze categorie. */
    private fun normalise(genre: String?): String? =
        genre?.takeIf { it.isNotBlank() }?.let { categoryFor(it)?.label }

    companion object {
        /** Apple noemt zijn genres in het Engels; onze categorieën heten anders. */
        private val APPLE_NAMES = mapOf(
            "comedy" to 1303, "news" to 1489, "true crime" to 1488,
            "society & culture" to 1324, "sports" to 1545, "business" to 1321,
            "science" to 1533, "history" to 1487, "health & fitness" to 1512,
            "arts" to 1301, "education" to 1304, "technology" to 1318,
            "music" to 1310, "fiction" to 1483, "leisure" to 1502,
            "kids & family" to 1305, "religion & spirituality" to 1314,
            "tv & film" to 1309, "government" to 1511
        )

        /**
         * Van een genrenaam naar de categorie die wij kennen. Eerst exact, dan
         * Apple's Engelse naam, dan het eerste woord van ons label in de naam
         * ("Dagelijks nieuws" hoort bij Nieuws).
         */
        fun categoryFor(genre: String): Category? {
            val plat = genre.lowercase().trim()
            val real = Catalog.categories.filterNot { it.isAll }
            real.firstOrNull { it.label.lowercase() == plat }?.let { return it }
            APPLE_NAMES[plat]?.let { id -> return real.firstOrNull { it.appleGenreId == id } }
            return real.firstOrNull { category ->
                val first = category.label.lowercase().substringBefore(" ")
                first.length > 3 && (plat.startsWith(first) || Regex("\\b${Regex.escape(first)}\\b").containsMatchIn(plat))
            }
        }
    }
}
