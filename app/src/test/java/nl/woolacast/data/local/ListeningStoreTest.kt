package nl.woolacast.data.local

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wat Ontdek over je luisteren en je keuzes onthoudt. */
class ListeningStoreTest {

    private val file = File.createTempFile("store", ".json").apply { delete(); deleteOnExit() }

    @Test
    fun `luisteren telt per show, en een aflevering maar een keer`() = runBlocking {
        val store = LocalStore(file).apply { load() }
        store.rememberProgress("e1", 60_000L, 3_600_000L, showId = "s", showTitle = "Show")
        store.rememberProgress("e1", 120_000L, 3_600_000L, showId = "s", showTitle = "Show")
        assertEquals(1, store.listenedShows.value["s"]?.started)
        assertEquals(0, store.listenedShows.value["s"]?.finished)

        store.rememberProgress("e1", 3_590_000L, 3_600_000L, showId = "s")
        store.rememberProgress("e1", 3_595_000L, 3_600_000L, showId = "s")
        assertEquals(1, store.listenedShows.value["s"]?.finished)
        assertEquals("Show", store.listenedShows.value["s"]?.title)
    }

    @Test
    fun `zonder show wordt er niets geteld`() = runBlocking {
        val store = LocalStore(file).apply { load() }
        store.rememberProgress("e1", 60_000L, 3_600_000L)
        assertTrue(store.listenedShows.value.isEmpty())
    }

    @Test
    fun `wegvegen, terugzetten en de omschrijving van een gevolgde show`() = runBlocking {
        val store = LocalStore(file).apply { load() }
        store.dismissReco(DismissedShow("x", "Podimo", "True crime"))
        assertEquals(listOf("x"), store.dismissedReco.value.map { it.id })
        store.undismissReco("x")
        assertTrue(store.dismissedReco.value.isEmpty())

        store.rememberAbout("niet-gevolgd", "Over iets", "Comedy")
        assertTrue(store.follows.value.isEmpty())

        store.toggleFollow(FollowedShow("s", "S", ""))
        store.rememberAbout("s", "Een show over de Romeinen", "History")
        assertEquals("Een show over de Romeinen", store.follows.value.single().about)
        assertEquals("History", store.follows.value.single().genre)
        // Een lege omschrijving wist de bekende niet.
        store.rememberAbout("s", "", null)
        assertEquals("Een show over de Romeinen", store.follows.value.single().about)
    }

    @Test
    fun `genres en tikken blijven bewaard`() = runBlocking {
        val store = LocalStore(file).apply { load() }
        store.setLikedGenres(listOf(1488, 1487, 1488))
        store.countDiscoverTap("abroad")
        store.countDiscoverTap("abroad")
        store.flush()
        val again = LocalStore(file).apply { load() }
        assertEquals(listOf(1488, 1487), again.likedGenres.value)
        assertEquals(2, again.discoverTaps.value["abroad"])
        assertNull(again.discoverTaps.value["tips"])
    }
}
