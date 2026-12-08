package nl.woolacast.data.reco

import nl.woolacast.data.dataset.MediaTip
import nl.woolacast.domain.ChartEntry

/**
 * Een show die in een ander land hoog staat in een genre dat je luistert, en
 * hier niet of veel lager. Dat is wat alleen deze app kan zien: hij legt de
 * lijsten van achttien landen al naast elkaar.
 */
data class AbroadPick(
    val id: String,
    val countryCode: String,
    val countryLabel: String,
    val rank: Int,
    val categoryLabel: String,
    /** Waar hij hier staat in dezelfde lijst; null als hij er niet in staat. */
    val homeRank: Int?
) {
    val reason: String
        get() = buildString {
            append("Nr. $rank in $countryLabel")
            if (homeRank != null) append(", hier $homeRank") else append(" · $categoryLabel")
        }
}

/** De ranglijst van één genre in één ander land: id → plaats. */
data class ForeignChart(
    val countryCode: String,
    val countryLabel: String,
    val categoryLabel: String,
    val ranks: Map<String, Int>
)

object Discovery {

    /**
     * Bij welke landen je over de grens kijkt. Eerst wat taal of luisteraars
     * deelt, dan de grote Engelstalige lijsten: die luistert vrijwel iedereen.
     */
    private val NEIGHBOURS = mapOf(
        "nl" to listOf("be", "gb", "us", "de"),
        "be" to listOf("nl", "fr", "gb", "us"),
        "de" to listOf("gb", "us", "nl", "se"),
        "fr" to listOf("be", "ca", "gb", "us"),
        "gb" to listOf("us", "ie", "au", "ca"),
        "us" to listOf("gb", "ca", "au", "ie"),
        "ie" to listOf("gb", "us", "au", "ca"),
        "ca" to listOf("us", "gb", "fr", "au"),
        "au" to listOf("gb", "us", "ca", "ie"),
        "es" to listOf("mx", "us", "gb", "fr"),
        "mx" to listOf("es", "us", "br", "gb"),
        "br" to listOf("mx", "es", "us", "gb"),
        "it" to listOf("es", "fr", "gb", "us"),
        "se" to listOf("no", "dk", "gb", "us"),
        "no" to listOf("se", "dk", "gb", "us"),
        "dk" to listOf("se", "no", "gb", "us"),
        "jp" to listOf("us", "gb", "au", "ca"),
        "in" to listOf("gb", "us", "au", "ca")
    )

    fun neighboursOf(countryCode: String, limit: Int = 3): List<String> =
        (NEIGHBOURS[countryCode] ?: listOf("us", "gb", "au")).filter { it != countryCode }.take(limit)

    /**
     * Wat elders hoog staat en hier niet. Telt mee: in de top [maxRank] daar,
     * en hier afwezig of minstens vier keer zo laag (plus tien, zodat 2 tegen 9
     * nog niet telt). De landen wisselen elkaar af, anders vult het grootste
     * land de hele rij.
     */
    fun abroad(
        home: Map<String, Int>,
        foreign: List<ForeignChart>,
        exclude: Set<String>,
        maxRank: Int = 30,
        limit: Int = 12
    ): List<AbroadPick> {
        val best = mutableMapOf<String, AbroadPick>()
        for (chart in foreign) {
            for ((id, rank) in chart.ranks) {
                if (rank > maxRank || id.isBlank() || id in exclude) continue
                val homeRank = home[id]
                if (homeRank != null && homeRank <= rank * 4 + 10) continue
                val pick = AbroadPick(id, chart.countryCode, chart.countryLabel, rank, chart.categoryLabel, homeRank)
                val earlier = best[id]
                if (earlier == null || rank < earlier.rank) best[id] = pick
            }
        }
        val perCountry = best.values.sortedBy { it.rank }.groupBy { it.countryCode }
        val order = foreign.map { it.countryCode }.distinct().filter { it in perCountry }
        val queues = order.map { perCountry.getValue(it).toMutableList() }
        val result = mutableListOf<AbroadPick>()
        while (result.size < limit && queues.any { it.isNotEmpty() }) {
            for (queue in queues) {
                if (queue.isNotEmpty() && result.size < limit) result += queue.removeAt(0)
            }
        }
        return result
    }

    /** Van een tip een vermelding, zodat hij als kandidaat mee kan. */
    fun tipEntry(tip: MediaTip, rank: Int = 100): ChartEntry? {
        val id = tip.showId?.takeIf { it.isNotBlank() } ?: return null
        return ChartEntry(
            rank = rank, id = id, title = tip.showTitle.orEmpty(), publisher = tip.publisher,
            artworkUrl = tip.artworkUrl, genre = tip.genre, storeUrl = null, feedUrl = tip.feedUrl
        )
    }

    /**
     * Getipte shows als kandidaat. In een lijst staan ze vaak niet: dat zijn de
     * verborgen parels.
     */
    fun tipCandidates(tips: List<MediaTip>): List<Candidate> =
        tips.mapNotNull { tip ->
            tipEntry(tip)?.let { Candidate(it, Origin.TIP, "Getipt door ${tip.outlet}") }
        }

    /**
     * Shows die in hetzelfde tipartikel staan als iets wat jij luistert. Een
     * redactie die "vijf podcasts over vroeger" kiest, legt een verband dat geen
     * genre vangt.
     */
    fun coMentioned(tips: List<MediaTip>, known: Map<String, String>): List<Candidate> =
        tips.filter { it.url.isNotBlank() && !it.showId.isNullOrBlank() }
            .groupBy { it.url }
            .values
            .filter { article -> article.map { it.showId }.distinct().size > 1 }
            .flatMap { article ->
                val mine = article.firstOrNull { it.showId in known } ?: return@flatMap emptyList()
                val title = known[mine.showId].orEmpty().ifBlank { mine.showTitle.orEmpty() }
                article.filter { it.showId !in known }.mapNotNull { tip ->
                    tipEntry(tip)?.let { Candidate(it, Origin.CO_MENTION, "Samen getipt met $title · ${tip.outlet}") }
                }
            }

    /** Voor de pagina van één show: wat er samen mee getipt werd. */
    fun coMentionedWith(showId: String, title: String, tips: List<MediaTip>): List<Candidate> =
        coMentioned(tips, mapOf(showId to title))

    /**
     * Afleveringen uit de lijsten van jouw genres, om de beurt per genre. Wat
     * van shows komt die je al hebt of wegveegde, valt af: die afleveringen
     * zie je toch al, of wil je niet.
     */
    fun episodes(
        perCategory: List<Pair<String, List<ChartEntry>>>,
        exclude: Set<String>,
        perGenre: Int = 10
    ): List<Suggestion> {
        val queues = perCategory.map { (label, entries) ->
            entries.sortedBy { it.rank }
                .filter { it.id.isNotBlank() && it.showId !in exclude }
                .take(perGenre)
                .map { Suggestion(it, 0.0, "Nr. ${it.rank} in $label") }
                .toMutableList()
        }
        val seen = mutableSetOf<String>()
        val result = mutableListOf<Suggestion>()
        while (queues.any { it.isNotEmpty() }) {
            for (queue in queues) {
                val next = queue.removeFirstOrNull() ?: continue
                if (seen.add(next.entry.id)) result += next
            }
        }
        return result
    }
}

/** Lengte van een aflevering, zoals je die kiest op Ontdek. */
enum class Length(val label: String, private val minMs: Long, private val maxMs: Long) {
    ANY("Alles", 0L, Long.MAX_VALUE),
    SHORT("Kort, < 20 min", 0L, 20 * 60_000L),
    MEDIUM("20–45 min", 20 * 60_000L, 45 * 60_000L),
    LONG("Lang, > 45 min", 45 * 60_000L, Long.MAX_VALUE);

    /** Zonder bekende duur hoort een aflevering alleen bij "Alles". */
    fun fits(durationMs: Long?): Boolean =
        this == ANY || (durationMs != null && durationMs >= minMs && durationMs < maxMs)
}
