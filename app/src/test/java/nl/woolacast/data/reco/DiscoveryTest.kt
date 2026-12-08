package nl.woolacast.data.reco

import nl.woolacast.data.dataset.MediaTip
import nl.woolacast.domain.ChartEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryTest {

    private fun entry(rank: Int, id: String, title: String = "Show $id", genre: String? = "True crime",
                      publisher: String = "Iemand", showId: String? = null, durationMs: Long? = null) =
        ChartEntry(rank = rank, id = id, title = title, publisher = publisher, artworkUrl = null,
            genre = genre, storeUrl = null, showId = showId, durationMillis = durationMs)

    @Test
    fun `groot elders telt alleen wat hier ontbreekt of veel lager staat`() {
        val home = mapOf("a" to 2, "b" to 80, "c" to 15)
        val foreign = listOf(
            ForeignChart("de", "Duitsland", "True crime", mapOf("a" to 1, "b" to 3, "c" to 3, "d" to 5, "e" to 60))
        )
        val picks = Discovery.abroad(home, foreign, exclude = emptySet())
        // a staat hier al hoog; c ook (15 ≤ 3·4+10); e staat daar te laag.
        assertEquals(listOf("b", "d"), picks.map { it.id })
        assertEquals("Nr. 3 in Duitsland, hier 80", picks.first().reason)
        assertEquals("Nr. 5 in Duitsland · True crime", picks[1].reason)
    }

    @Test
    fun `groot elders wisselt de landen af en slaat over wat je kent`() {
        val foreign = listOf(
            ForeignChart("us", "Verenigde Staten", "Comedy", mapOf("u1" to 1, "u2" to 2, "u3" to 3)),
            ForeignChart("gb", "Verenigd Koninkrijk", "Comedy", mapOf("g1" to 4, "u1" to 9))
        )
        val picks = Discovery.abroad(emptyMap(), foreign, exclude = setOf("u2"))
        assertEquals(listOf("u1", "g1", "u3"), picks.map { it.id })
        // Dezelfde show in twee landen: de beste plek telt.
        assertEquals("us", picks.first().countryCode)
    }

    @Test
    fun `samen getipt koppelt aan wat je al luistert`() {
        val url = "https://vpro.nl/vijf-podcasttips"
        val tips = listOf(
            MediaTip(outlet = "VPRO", url = url, showId = "mijn", showTitle = "De Hippiemoord"),
            MediaTip(outlet = "VPRO", url = url, showId = "nieuw", showTitle = "Zwijgen aan Zee"),
            MediaTip(outlet = "NOS", url = "https://nos.nl/los", showId = "los", showTitle = "Los")
        )
        val found = Discovery.coMentioned(tips, mapOf("mijn" to "De Hippiemoord"))
        assertEquals(listOf("nieuw"), found.map { it.entry.id })
        assertEquals("Samen getipt met De Hippiemoord · VPRO", found.single().note)
        assertEquals(Origin.CO_MENTION, found.single().origin)
    }

    @Test
    fun `afleveringen om de beurt per genre, zonder shows die je al hebt`() {
        val picks = Discovery.episodes(
            listOf(
                "True crime" to listOf(entry(1, "t1", showId = "s1"), entry(2, "t2", showId = "bekend")),
                "Geschiedenis" to listOf(entry(1, "g1", showId = "s3"), entry(2, "g2", showId = "s4"))
            ),
            exclude = setOf("bekend")
        )
        assertEquals(listOf("t1", "g1", "g2"), picks.map { it.entry.id })
        assertEquals("Nr. 1 in Geschiedenis", picks[1].reason)
    }

    @Test
    fun `lengte filtert op duur, en zonder duur alleen bij alles`() {
        assertTrue(Length.SHORT.fits(15 * 60_000L))
        assertFalse(Length.SHORT.fits(25 * 60_000L))
        assertTrue(Length.MEDIUM.fits(25 * 60_000L))
        assertTrue(Length.LONG.fits(90 * 60_000L))
        assertFalse(Length.LONG.fits(null))
        assertTrue(Length.ANY.fits(null))
    }

    @Test
    fun `buurlanden nooit het land zelf`() {
        assertEquals(listOf("be", "gb", "us"), Discovery.neighboursOf("nl"))
        assertFalse("xx" in Discovery.neighboursOf("xx"))
    }

    @Test
    fun `genrenamen in elke vorm komen bij onze categorie uit`() {
        assertEquals("True crime", RecoRepository.categoryFor("True Crime")?.label)
        assertEquals("Nieuws", RecoRepository.categoryFor("Dagelijks nieuws")?.label)
        assertEquals("Maatschappij & cultuur", RecoRepository.categoryFor("Society & Culture")?.label)
        assertEquals(null, RecoRepository.categoryFor("Alle categorieen"))
    }
}
