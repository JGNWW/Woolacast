package nl.woolacast.data.reco

import nl.woolacast.domain.ChartEntry

/**
 * Wat je smaak verraadt: in welke genres je luistert, van welke makers, welke
 * woorden er in de titels en omschrijvingen van jouw podcasts staan, en wat je
 * juist níét wilde zien.
 *
 * Er komt geen server aan te pas en er gaat niets de deur uit. Alles wat hier
 * gebeurt, gebeurt met wat al op het toestel staat: je bibliotheek, wat je
 * luisterde, en de lijsten die de app toch al ophaalt. AntennaPod laat
 * aanbevelingen bewust weg omdat een algoritme meestal een server met een
 * profiel betekent; die afweging vervalt als het profiel je toestel niet verlaat.
 */
data class TasteProfile(
    /** Genre → gewicht, opgeteld over je bibliotheek en wat je zelf aanwees. */
    val genres: Map<String, Int> = emptyMap(),
    /** De makers waar je al iets van hebt. */
    val publishers: Set<String> = emptySet(),
    /** Woorden uit de titels, om verwantschap aan af te meten. */
    val words: Set<String> = emptySet(),
    /** Woorden uit de omschrijvingen: ruimer, dus lichter van gewicht. */
    val aboutWords: Set<String> = emptySet(),
    /** Wat je al volgt, bewaard of beluisterd hebt; dat hoef je niet aanbevolen te krijgen. */
    val known: Set<String> = emptySet(),
    /** Wat je wegveegde: dat komt niet terug. */
    val dismissed: Set<String> = emptySet(),
    /** Makers van wat je wegveegde, met hoe vaak. */
    val avoidPublishers: Map<String, Int> = emptyMap(),
    /** Genres van wat je wegveegde, met hoe vaak. */
    val avoidGenres: Map<String, Int> = emptyMap()
) {
    /** Leeg is: niets in de bibliotheek én geen genre aangewezen. */
    val isEmpty: Boolean get() = known.isEmpty() && genres.isEmpty()

    /** De genres waar je het meest in luistert, zwaarste eerst. */
    fun topGenres(limit: Int): List<String> =
        genres.entries.sortedByDescending { it.value }.take(limit).map { it.key }
}

/** Een aanbeveling met de reden erbij; zonder reden is het een gok. */
data class Suggestion(
    val entry: ChartEntry,
    val score: Double,
    val reason: String
)

/** Waar een kandidaat vandaan komt; dat kleurt zowel de score als de reden. */
enum class Origin {
    /** Uit een hitlijst van jouw land. */
    CHART,
    /** Getipt door een krant, omroep of gids, en vaak in geen lijst te vinden. */
    TIP,
    /** In hetzelfde tipartikel genoemd als iets wat jij al luistert. */
    CO_MENTION,
    /** Apple's redactionele lijst "Nieuwe programma's". */
    NEW
}

/** Een kandidaat met herkomst. [note] is de reden als de herkomst zelf de reden is. */
data class Candidate(
    val entry: ChartEntry,
    val origin: Origin = Origin.CHART,
    val note: String? = null
)

/** Een show uit je bibliotheek, met hoe zwaar hij meetelt. */
data class LibraryShow(
    val id: String,
    val title: String,
    val publisher: String,
    val genre: String? = null,
    /** Volgen weegt zwaarder dan een losse bewaarde aflevering; luisteren nog zwaarder. */
    val weight: Int = 1,
    /** De omschrijving, als die bekend is. */
    val about: String? = null
)

/** Een show die je wegveegde, zoals het profiel hem nodig heeft. */
data class Avoided(
    val id: String,
    val publisher: String = "",
    val genre: String? = null
)

/**
 * Hoe je een show gebruikt, om er een gewicht van te maken. Volgen zegt wat je
 * van plan was; uitluisteren zegt wat je doet.
 */
data class Usage(
    val followed: Boolean = false,
    val saved: Boolean = false,
    val finished: Int = 0,
    val started: Int = 0,
    /** Volg je de show al meer dan een maand? */
    val followedLongAgo: Boolean = false,
    /** Luister je überhaupt in de app? Zonder luisterdata zegt stilte niets. */
    val listensAtAll: Boolean = false
)

object Recommender {

    /** Woorden die in elke podcasttitel staan en dus niets zeggen. */
    private val NOISE = setOf(
        "podcast", "podcasts", "de", "het", "een", "the", "and", "van", "met",
        "show", "radio", "der", "die", "das", "und", "les", "des", "los",
        "over", "voor", "aflevering", "afleveringen", "episode", "episodes", "season",
        "seizoen", "with", "from", "your", "this", "that", "about", "what", "elke",
        "week", "wekelijks", "iedere", "nieuwe", "door", "naar", "waar", "wordt",
        "worden", "zijn", "heeft", "hebben", "maar", "ook", "nog", "niet", "deze",
        "dit", "wat", "wie", "hoe", "jouw", "onze", "jullie", "they", "their", "will",
        "more", "every", "where", "host", "hosted", "presented", "presenteert", "gast",
        "gasten", "samen", "alles", "everything", "listen", "luister"
    )

    fun words(text: String?): Set<String> =
        text.orEmpty().lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 3 && it !in NOISE }
            .toSet()

    /**
     * Het gewicht van één show in je profiel. Volgen telt drie, bewaren één.
     * Elke uitgeluisterde aflevering telt er één bij (tot zes), begonnen maar
     * niet uitgeluisterd een halve (tot drie). Een show die je al een maand
     * volgt maar nooit aanzet, terwijl je wél luistert, zakt naar één: dat is
     * een voornemen, geen smaak.
     */
    fun weight(usage: Usage): Int {
        val idle = usage.followed && usage.followedLongAgo && usage.started == 0 && usage.listensAtAll
        val base = when {
            idle -> 1
            usage.followed -> 3
            usage.saved -> 1
            else -> 0
        }
        val finished = usage.finished.coerceIn(0, 6)
        val partly = (usage.started - usage.finished).coerceIn(0, 6) / 2
        return (base + finished + partly).coerceAtLeast(if (usage.followed || usage.saved) 1 else 0)
    }

    /**
     * Bouwt het profiel uit je bibliotheek. [genreOf] levert het genre van een
     * show; dat weet de app pas na een opzoeking, dus dat komt van buiten.
     * [liked] zijn genres die je zelf aanwees; die tellen als twee gevolgde
     * shows, zodat ze er ook toe doen als je al wat volgt.
     */
    fun profile(
        shows: List<LibraryShow>,
        genreOf: (String) -> String? = { null },
        liked: List<String> = emptyList(),
        avoided: List<Avoided> = emptyList()
    ): TasteProfile {
        val genres = mutableMapOf<String, Int>()
        val publishers = mutableSetOf<String>()
        val bag = mutableSetOf<String>()
        val about = mutableSetOf<String>()
        val known = mutableSetOf<String>()
        for (show in shows) {
            known += show.id
            if (show.weight <= 0) continue
            val genre = show.genre ?: genreOf(show.id)
            if (!genre.isNullOrBlank()) {
                genres[genre] = (genres[genre] ?: 0) + show.weight
            }
            if (show.publisher.isNotBlank()) publishers += show.publisher.lowercase()
            bag += words(show.title)
            about += words(show.about).take(ABOUT_WORDS)
        }
        for (genre in liked) genres[genre] = (genres[genre] ?: 0) + LIKED_WEIGHT
        val avoidPublishers = avoided.filter { it.publisher.isNotBlank() }
            .groupingBy { it.publisher.lowercase() }.eachCount()
        val avoidGenres = avoided.mapNotNull { it.genre }.groupingBy { it }.eachCount()
        return TasteProfile(
            genres = genres,
            publishers = publishers,
            words = bag,
            aboutWords = about - bag,
            known = known,
            dismissed = avoided.map { it.id }.toSet(),
            avoidPublishers = avoidPublishers,
            avoidGenres = avoidGenres
        )
    }

    /** Rangschikt hitlijstvermeldingen tegen een profiel. */
    fun rank(
        profile: TasteProfile,
        candidates: List<ChartEntry>,
        limit: Int = 12
    ): List<Suggestion> = rankCandidates(profile, candidates.map { Candidate(it) }, limit)

    /**
     * Rangschikt kandidaten tegen een profiel. De volgorde komt tot stand uit:
     * hoe zwaar het genre in jouw bibliotheek weegt, of je de maker al kent,
     * hoeveel woorden de titel deelt met wat je luistert, en waar de kandidaat
     * vandaan komt. Wat je wegveegde trekt er iets af. De plek in de hitlijst
     * telt licht mee, als scheidsrechter bij gelijke stand.
     */
    fun rankCandidates(
        profile: TasteProfile,
        candidates: List<Candidate>,
        limit: Int = 12
    ): List<Suggestion> {
        if (profile.isEmpty) return emptyList()
        val zwaarste = profile.genres.values.maxOrNull()?.toDouble()?.coerceAtLeast(1.0) ?: 1.0
        // Dezelfde show kan uit meer bronnen komen; de rijkste herkomst wint.
        val best = candidates
            .filter { it.entry.id.isNotBlank() && it.entry.id !in profile.known && it.entry.id !in profile.dismissed }
            .groupBy { it.entry.id }
            .map { (_, same) -> same.maxBy { originBonus(it.origin) } }
        return best
            .map { candidate -> score(profile, candidate, zwaarste) }
            .filter { it.score > 0.3 }
            .sortedByDescending { it.score }
            .take(limit)
    }

    private fun score(profile: TasteProfile, candidate: Candidate, zwaarste: Double): Suggestion {
        val entry = candidate.entry
        val genreScore = (profile.genres[entry.genre] ?: 0) / zwaarste
        val publisher = entry.publisher.lowercase()
        val zelfdeMaker = publisher.isNotBlank() && publisher in profile.publishers
        val overlap = words(entry.title).intersect(profile.words).size
        val aboutOverlap = (words(entry.title) + words(entry.description))
            .intersect(profile.aboutWords).size.coerceAtMost(3)
        val lijst = (100 - entry.rank).coerceAtLeast(0) / 400.0
        val penalty = (profile.avoidPublishers[publisher] ?: 0) * 1.5 +
            ((profile.avoidGenres[entry.genre] ?: 0) * 0.4).coerceAtMost(1.2)
        val score = genreScore * 2 + (if (zelfdeMaker) 1.5 else 0.0) + overlap * 0.8 +
            aboutOverlap * 0.35 + lijst + originBonus(candidate.origin) - penalty
        return Suggestion(entry, score, reason(candidate, genreScore > 0, zelfdeMaker, overlap + aboutOverlap))
    }

    private fun originBonus(origin: Origin): Double = when (origin) {
        Origin.CO_MENTION -> 1.2
        Origin.TIP -> 0.4
        Origin.NEW -> 0.3
        Origin.CHART -> 0.0
    }

    private fun reason(
        candidate: Candidate,
        genre: Boolean,
        zelfdeMaker: Boolean,
        overlap: Int
    ): String {
        val entry = candidate.entry
        return when {
            zelfdeMaker -> "Ook van ${entry.publisher}"
            candidate.origin == Origin.CO_MENTION && candidate.note != null -> candidate.note
            overlap > 0 -> "Lijkt op wat je luistert"
            candidate.origin == Origin.TIP && candidate.note != null -> candidate.note
            candidate.origin == Origin.NEW -> if (genre) "Nieuw in ${entry.genre}" else "Nieuw bij Apple"
            genre -> "Veel geluisterd in ${entry.genre}"
            else -> "Populair in jouw land"
        }
    }

    /**
     * Iets buiten je vaste genres, zodat de voorstellen niet steeds smaller
     * worden. Komt uit de lijst over alles: wat daar hoog staat in een genre dat
     * je niet luistert en niet wegveegde.
     */
    fun explore(
        profile: TasteProfile,
        overall: List<ChartEntry>,
        limit: Int = 2
    ): List<Suggestion> {
        if (profile.isEmpty) return emptyList()
        val usedGenres = mutableSetOf<String>()
        return overall
            .sortedBy { it.rank }
            .filter { entry ->
                val genre = entry.genre
                entry.id.isNotBlank() && !genre.isNullOrBlank() &&
                    entry.id !in profile.known && entry.id !in profile.dismissed &&
                    genre !in profile.genres && genre !in profile.avoidGenres &&
                    entry.publisher.lowercase() !in profile.avoidPublishers &&
                    usedGenres.add(genre)
            }
            .take(limit)
            .map { Suggestion(it, 0.0, "Eens iets anders: ${it.genre}") }
    }

    /**
     * Zet de verkenners tussen de gewone voorstellen: op plek vier en negen,
     * niet bovenaan (dat blijft voor wat het best past) en niet achteraan
     * (daar kijkt niemand).
     */
    fun withExploration(ranked: List<Suggestion>, explore: List<Suggestion>): List<Suggestion> {
        if (explore.isEmpty() || ranked.size < 3) return ranked
        val result = ranked.filterNot { r -> explore.any { it.entry.id == r.entry.id } }.toMutableList()
        explore.zip(listOf(3, 8)).forEach { (suggestion, at) ->
            result.add(at.coerceAtMost(result.size), suggestion)
        }
        return result
    }

    /**
     * Verwant aan één podcast. Hier is geen bibliotheek in het spel: alleen deze
     * show, zijn genre, zijn maker en de woorden uit zijn titel en omschrijving.
     * [extra] zijn kandidaten met een eigen herkomst, zoals shows die in
     * hetzelfde tipartikel genoemd werden; [dismissed] komt niet terug.
     */
    fun similarTo(
        title: String,
        publisher: String,
        genre: String?,
        description: String?,
        showId: String,
        candidates: List<ChartEntry>,
        limit: Int = 8,
        extra: List<Candidate> = emptyList(),
        dismissed: Set<String> = emptySet()
    ): List<Suggestion> {
        val bag = words(title) + words(description).take(40)
        val gezien = mutableSetOf<String>()
        val all = extra + candidates.map { Candidate(it) }
        return all
            .asSequence()
            .filter { it.entry.id != showId && it.entry.id.isNotBlank() && it.entry.id !in dismissed && gezien.add(it.entry.id) }
            .map { candidate ->
                val entry = candidate.entry
                val zelfdeMaker = entry.publisher.isNotBlank() &&
                    entry.publisher.equals(publisher, ignoreCase = true)
                val zelfdeGenre = genre != null && entry.genre == genre
                val overlap = words(entry.title).intersect(bag).size
                val lijst = (100 - entry.rank).coerceAtLeast(0) / 300.0
                val samen = candidate.origin == Origin.CO_MENTION
                val score = (if (zelfdeMaker) 3.0 else 0.0) + (if (samen) 2.0 else 0.0) +
                    (if (zelfdeGenre) 1.0 else 0.0) + overlap * 0.9 + lijst
                val reden = when {
                    zelfdeMaker -> "Van dezelfde maker"
                    samen && candidate.note != null -> candidate.note
                    overlap > 0 -> "Zelfde onderwerpen"
                    zelfdeGenre -> "Zelfde categorie"
                    else -> "Ook populair"
                }
                Suggestion(entry, score, reden)
            }
            .filter { it.score > 0.4 }
            .sortedByDescending { it.score }
            .take(limit)
            .toList()
    }

    /** Zoveel woorden uit een omschrijving tellen mee; de rest is vulsel. */
    private const val ABOUT_WORDS = 25

    /** Een zelf aangewezen genre weegt als twee gevolgde shows. */
    private const val LIKED_WEIGHT = 6
}
