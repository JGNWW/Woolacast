package nl.woolacast.ui.discover

/**
 * De blokken op Ontdek die van plek kunnen wisselen. Zoeken staat altijd
 * bovenaan; landen en categorieën altijd onderaan: dat zijn wegwijzers, geen
 * inhoud.
 */
enum class DiscoverSection(val key: String) {
    TASTE("taste"),
    FOR_YOU("forYou"),
    TIPS("tips"),
    EPISODES("episodes"),
    ABROAD("abroad"),
    MY_MOVERS("myMovers"),
    MOVERS("movers")
}

object DiscoverOrder {

    private val WITH_LIBRARY = listOf(
        DiscoverSection.FOR_YOU, DiscoverSection.TIPS, DiscoverSection.EPISODES,
        DiscoverSection.ABROAD, DiscoverSection.MY_MOVERS, DiscoverSection.MOVERS
    )

    /** Wie nog niets heeft, krijgt eerst de vraag naar zijn smaak, dan wat iedereen ziet. */
    private val WITHOUT_LIBRARY = listOf(
        DiscoverSection.TASTE, DiscoverSection.TIPS, DiscoverSection.MOVERS,
        DiscoverSection.FOR_YOU, DiscoverSection.EPISODES, DiscoverSection.ABROAD,
        DiscoverSection.MY_MOVERS
    )

    /** Pas na zoveel tikken in totaal schuift er iets: eerder is het toeval. */
    const val SETTLE_TAPS = 8

    /**
     * De volgorde van de blokken. Zonder bibliotheek staat de smaakvraag
     * bovenaan. Daarna, zodra er genoeg getikt is, schuift wat je het meest
     * gebruikt omhoog; bij gelijke stand blijft de vaste volgorde. Een blok
     * dat je nooit gebruikt verdwijnt niet, het zakt alleen.
     */
    fun order(taps: Map<String, Int>, hasLibrary: Boolean): List<DiscoverSection> {
        if (!hasLibrary) return WITHOUT_LIBRARY
        if (taps.values.sum() < SETTLE_TAPS) return WITH_LIBRARY
        return WITH_LIBRARY.withIndex()
            .sortedWith(compareByDescending<IndexedValue<DiscoverSection>> { taps[it.value.key] ?: 0 }.thenBy { it.index })
            .map { it.value }
    }
}
