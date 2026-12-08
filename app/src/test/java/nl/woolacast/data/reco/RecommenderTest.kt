package nl.woolacast.data.reco

import nl.woolacast.domain.ChartEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommenderTest {

    private fun entry(
        rank: Int,
        id: String,
        title: String,
        publisher: String = "Iemand",
        genre: String? = "True crime"
    ) = ChartEntry(
        rank = rank, id = id, title = title, publisher = publisher,
        artworkUrl = null, genre = genre, storeUrl = null
    )

    private val bibliotheek = listOf(
        LibraryShow("1", "De Hippiemoord", "Podimo", "True crime", weight = 3),
        LibraryShow("2", "Zwijgen aan Zee", "NPO Luister", "True crime", weight = 3),
        LibraryShow("3", "Bandsplain", "The Ringer", "Muziek", weight = 1)
    )

    @Test
    fun `het profiel weegt volgen zwaarder dan bewaren`() {
        val profiel = Recommender.profile(bibliotheek)
        assertEquals(listOf("True crime", "Muziek"), profiel.topGenres(2))
        assertTrue("podimo" in profiel.publishers)
        assertTrue("hippiemoord" in profiel.words)
    }

    @Test
    fun `een lege bibliotheek levert geen voorstellen`() {
        val leeg = Recommender.profile(emptyList())
        assertTrue(leeg.isEmpty)
        assertTrue(Recommender.rank(leeg, listOf(entry(1, "9", "Wat dan ook"))).isEmpty())
    }

    @Test
    fun `wat je al hebt wordt niet voorgesteld`() {
        val profiel = Recommender.profile(bibliotheek)
        val voorstellen = Recommender.rank(profiel, listOf(entry(1, "1", "De Hippiemoord")))
        assertTrue(voorstellen.isEmpty())
    }

    @Test
    fun `het zwaarste genre komt bovenaan`() {
        val profiel = Recommender.profile(bibliotheek)
        val voorstellen = Recommender.rank(
            profiel,
            listOf(
                entry(1, "10", "Een muziekverhaal", genre = "Muziek"),
                entry(2, "11", "Een moordzaak", genre = "True crime")
            )
        )
        assertEquals("11", voorstellen.first().entry.id)
    }

    @Test
    fun `dezelfde maker weegt mee en staat in de reden`() {
        val profiel = Recommender.profile(bibliotheek)
        val voorstellen = Recommender.rank(
            profiel,
            listOf(
                entry(1, "20", "Iets anders", publisher = "Onbekend", genre = "Muziek"),
                entry(9, "21", "Nog een reeks", publisher = "Podimo", genre = "Muziek")
            )
        )
        assertEquals("21", voorstellen.first().entry.id)
        assertEquals("Ook van Podimo", voorstellen.first().reason)
    }

    @Test
    fun `verwant aan een podcast zet dezelfde maker vooraan`() {
        val voorstellen = Recommender.similarTo(
            title = "De Hippiemoord",
            publisher = "Podimo",
            genre = "True crime",
            description = "Een moord in een jongerencentrum in de jaren zeventig",
            showId = "1",
            candidates = listOf(
                entry(1, "30", "Populaire show", publisher = "Anders"),
                entry(40, "31", "Andere reeks", publisher = "Podimo"),
                entry(5, "1", "De Hippiemoord", publisher = "Podimo")
            )
        )
        assertEquals("31", voorstellen.first().entry.id)
        assertEquals("Van dezelfde maker", voorstellen.first().reason)
        // De show zelf hoort er niet bij te staan.
        assertFalse(voorstellen.any { it.entry.id == "1" })
    }

    @Test
    fun `woorden uit een titel tellen mee, loze woorden niet`() {
        val woorden = Recommender.words("De podcast over de Zwarte Dood")
        assertTrue("zwarte" in woorden)
        assertTrue("dood" in woorden)
        assertFalse("podcast" in woorden)
        assertFalse("over" in woorden)
    }
}

class TasteTest {

    private fun entry(rank: Int, id: String, title: String = "Show $id", publisher: String = "Iemand",
                      genre: String? = "True crime") =
        ChartEntry(rank = rank, id = id, title = title, publisher = publisher, artworkUrl = null,
            genre = genre, storeUrl = null)

    @Test
    fun `uitluisteren weegt zwaarder dan alleen volgen`() {
        assertEquals(3, Recommender.weight(Usage(followed = true)))
        assertEquals(8, Recommender.weight(Usage(followed = true, finished = 5, started = 5)))
        // Een maand gevolgd, nooit aangezet, terwijl je wel luistert: een voornemen.
        assertEquals(1, Recommender.weight(Usage(followed = true, followedLongAgo = true, listensAtAll = true)))
        // Zonder luisterdata zegt stilte niets.
        assertEquals(3, Recommender.weight(Usage(followed = true, followedLongAgo = true)))
        // Alleen geluisterd, niet gevolgd of bewaard.
        assertEquals(2, Recommender.weight(Usage(finished = 2, started = 2)))
        assertEquals(0, Recommender.weight(Usage()))
    }

    @Test
    fun `wat je luistert verschuift je zwaartepunt`() {
        val profiel = Recommender.profile(
            listOf(
                LibraryShow("1", "Gevolgd", "A", "True crime", weight = Recommender.weight(Usage(followed = true))),
                LibraryShow("2", "Geluisterd", "B", "Geschiedenis", weight = Recommender.weight(Usage(finished = 6, started = 6)))
            )
        )
        assertEquals("Geschiedenis", profiel.topGenres(1).single())
    }

    @Test
    fun `zelf gekozen genres geven voorstellen zonder bibliotheek`() {
        val profiel = Recommender.profile(emptyList(), liked = listOf("Geschiedenis"))
        assertFalse(profiel.isEmpty)
        val voorstellen = Recommender.rank(profiel, listOf(entry(1, "9", genre = "Geschiedenis"), entry(2, "8", genre = "Comedy")))
        assertEquals(listOf("9"), voorstellen.map { it.entry.id })
        assertEquals("Veel geluisterd in Geschiedenis", voorstellen.single().reason)
    }

    @Test
    fun `weggeveegd komt niet terug en zijn maker zakt`() {
        val profiel = Recommender.profile(
            listOf(LibraryShow("1", "Iets", "X", "True crime", weight = 3)),
            avoided = listOf(Avoided("weg", "Podimo", "True crime"))
        )
        val voorstellen = Recommender.rank(
            profiel,
            listOf(entry(1, "weg"), entry(2, "zelfde-maker", publisher = "Podimo"), entry(30, "ander"))
        )
        assertFalse(voorstellen.any { it.entry.id == "weg" })
        assertEquals("ander", voorstellen.first().entry.id)
    }

    @Test
    fun `woorden uit de omschrijving tellen licht mee`() {
        val profiel = Recommender.profile(
            listOf(LibraryShow("1", "Het Uur", "X", "Geschiedenis", weight = 3, about = "Verhalen over de Romeinen en het oude Egypte"))
        )
        assertTrue("romeinen" in profiel.aboutWords)
        val voorstellen = Recommender.rank(
            profiel,
            listOf(entry(5, "a", "Een reeks", genre = "Geschiedenis"), entry(6, "b", "De Romeinen", genre = "Geschiedenis"))
        )
        assertEquals("b", voorstellen.first().entry.id)
        assertEquals("Lijkt op wat je luistert", voorstellen.first().reason)
    }

    @Test
    fun `herkomst bepaalt de reden`() {
        val profiel = Recommender.profile(listOf(LibraryShow("1", "Iets", "X", "True crime", weight = 3)))
        val voorstellen = Recommender.rankCandidates(
            profiel,
            listOf(
                Candidate(entry(100, "tip", genre = "Comedy"), Origin.TIP, "Getipt door NOS"),
                Candidate(entry(100, "samen", genre = "Comedy"), Origin.CO_MENTION, "Samen getipt met Iets · VPRO"),
                Candidate(entry(100, "nieuw"), Origin.NEW)
            )
        )
        assertEquals(listOf("nieuw", "samen", "tip"), voorstellen.map { it.entry.id })
        assertEquals("Nieuw in True crime", voorstellen[0].reason)
        assertEquals("Samen getipt met Iets · VPRO", voorstellen[1].reason)
        assertEquals("Getipt door NOS", voorstellen[2].reason)
    }

    @Test
    fun `verkenners komen uit andere genres en staan op plek vier`() {
        val profiel = Recommender.profile(listOf(LibraryShow("1", "Iets", "X", "True crime", weight = 3)))
        val verken = Recommender.explore(
            profiel,
            listOf(entry(1, "tc", genre = "True crime"), entry(2, "c1", genre = "Comedy"),
                entry(3, "c2", genre = "Comedy"), entry(4, "s", genre = "Sport"))
        )
        assertEquals(listOf("c1", "s"), verken.map { it.entry.id })
        assertEquals("Eens iets anders: Comedy", verken.first().reason)

        val gewoon = (1..10).map { Suggestion(entry(it, "r$it"), 10.0 - it, "x") }
        val samen = Recommender.withExploration(gewoon, verken)
        assertEquals("c1", samen[3].entry.id)
        assertEquals("s", samen[8].entry.id)
        assertEquals(12, samen.size)
    }
}
