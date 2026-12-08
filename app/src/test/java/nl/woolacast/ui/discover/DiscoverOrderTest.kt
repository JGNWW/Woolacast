package nl.woolacast.ui.discover

import org.junit.Assert.assertEquals
import org.junit.Test

class DiscoverOrderTest {

    @Test
    fun `zonder bibliotheek eerst de smaakvraag`() {
        assertEquals(DiscoverSection.TASTE, DiscoverOrder.order(emptyMap(), hasLibrary = false).first())
    }

    @Test
    fun `een paar tikken verschuiven nog niets`() {
        val order = DiscoverOrder.order(mapOf("abroad" to 3), hasLibrary = true)
        assertEquals(DiscoverSection.FOR_YOU, order.first())
    }

    @Test
    fun `wat je het meest gebruikt, schuift omhoog`() {
        val order = DiscoverOrder.order(mapOf("abroad" to 6, "tips" to 3), hasLibrary = true)
        assertEquals(listOf(DiscoverSection.ABROAD, DiscoverSection.TIPS, DiscoverSection.FOR_YOU), order.take(3))
        // Niets verdwijnt.
        assertEquals(6, order.size)
    }
}
