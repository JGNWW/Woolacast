package nl.woolacast.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.woolacast.data.dataset.DatasetMover
import nl.woolacast.data.dataset.MediaTip
import nl.woolacast.data.reco.Discovery
import nl.woolacast.data.reco.Length
import nl.woolacast.domain.Catalog
import nl.woolacast.domain.Category
import nl.woolacast.domain.Country
import nl.woolacast.ui.common.Artwork
import nl.woolacast.ui.common.Flag
import nl.woolacast.ui.common.IconAction
import nl.woolacast.ui.common.MarkBar
import nl.woolacast.ui.common.PageTitle
import nl.woolacast.ui.common.SectionHeader
import nl.woolacast.ui.common.SuggestionRow
import nl.woolacast.ui.common.WoolIcons
import nl.woolacast.ui.common.minutes
import nl.woolacast.ui.common.shortDate
import nl.woolacast.ui.tips.OutletMark
import nl.woolacast.ui.theme.LocalChartColors

/* De tegelkleuren uit de mockup (de artwork-plaatshouders), rondgedeeld over de categorieën. */
private val TILE_COLORS = listOf(
    Color(0xFFB5482A), Color(0xFF14504E), Color(0xFF332F63), Color(0xFF3C5A2B),
    Color(0xFF7E3149), Color(0xFF2B4C7E), Color(0xFF7E5AA0), Color(0xFF1E1B16),
    Color(0xFFD2825A), Color(0xFFDFA83A)
)
private val TILE_INK = Color(0xFFFBF6EE)
private val TILE_INK_DARK = Color(0xFF211D17)

/**
 * Ontdek is een snelle ingang op de hitlijsten: wie steeg, welke landen er
 * nog meer zijn, en de categorieën — één tik en de lijst staat ingesteld.
 */
@Composable
fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    countryCode: String,
    sourceCount: (Country) -> Int,
    onPick: (Country?, Category?) -> Unit,
    onSearch: () -> Unit,
    onAlerts: () -> Unit,
    onTips: () -> Unit,
    onOpenPodcast: (showId: String, feedUrl: String?, title: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(countryCode) { viewModel.load(countryCode) }
    // Het land waar de categorietegels op slaan. Begint bij het land van de
    // hitlijsten en blijft staan zolang je op Ontdek bent.
    var tileCountry by rememberSaveable(countryCode) { mutableStateOf(countryCode) }
    // Wat je opent, telt mee voor de volgorde van de blokken.
    val openFrom: (DiscoverSection, String, String?, String) -> Unit = { section, id, feed, title ->
        viewModel.opened(section)
        onOpenPodcast(id, feed, title)
    }
    val countryLabel = Catalog.country(countryCode).label
    // Wie in een genre van jou steeg, staat al in die rij; niet twee keer tonen.
    val mineIds = state.myMovers.map { it.source + it.id }.toSet()

    Column(modifier = modifier.fillMaxSize()) {
        MarkBar {
            IconAction(WoolIcons.Bell, "Chart-alerts", onAlerts)
        }

        LazyColumn(contentPadding = PaddingValues(bottom = 20.dp)) {
            item {
                PageTitle("Ontdek", modifier = Modifier.padding(bottom = 0.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 14.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                        .clickable(onClick = onSearch)
                        .height(50.dp)
                        .padding(horizontal = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(WoolIcons.Search, null, tint = LocalChartColors.current.muted, modifier = Modifier.size(20.dp))
                    Text(
                        "Zoek podcasts en afleveringen",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp),
                        color = LocalChartColors.current.muted
                    )
                }
            }

            for (section in state.order) when (section) {
                DiscoverSection.TASTE -> if (!state.hasLibrary) item(key = "taste") {
                    TasteCard(
                        chosen = state.likedGenres,
                        hasLibrary = false,
                        onSave = viewModel::saveTaste,
                        onClose = null,
                        modifier = Modifier.padding(bottom = 20.dp)
                    )
                }

                DiscoverSection.TIPS -> if (state.tips.isNotEmpty()) item(key = "tips") {
                    SectionHeader(
                        "Tips van de media",
                        action = if (state.tipCount > state.tips.size) "Alle ${state.tipCount}" else "Alles",
                        onAction = onTips
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // De plek in de lijst hoort in de sleutel: twee media kunnen
                        // hetzelfde artikel over dezelfde show tippen, en dan zijn
                        // adres en show-id gelijk.
                        itemsIndexed(state.tips) { index, tip ->
                            TipCard(tip) {
                                tip.showId?.let { openFrom(DiscoverSection.TIPS, it, tip.feedUrl, tip.showTitle.orEmpty()) }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }

                DiscoverSection.FOR_YOU -> {
                    if (state.editingTaste && state.hasLibrary) item(key = "taste-edit") {
                        TasteCard(
                            chosen = state.likedGenres,
                            hasLibrary = true,
                            onSave = viewModel::saveTaste,
                            onClose = { viewModel.editTaste(false) },
                            modifier = Modifier.padding(bottom = 20.dp)
                        )
                    }
                    if (state.forYou.isNotEmpty() || state.lastDismissed != null) item(key = "forYou") {
                        SuggestionRow(
                            title = "Misschien vind je dit leuk",
                            subtitle = if (state.hasLibrary) "Op grond van wat je volgt, luistert en bewaart, berekend op je toestel"
                            else "Op grond van de genres die je koos, berekend op je toestel",
                            suggestions = state.forYou,
                            onOpen = { id, feed, title -> openFrom(DiscoverSection.FOR_YOU, id, feed, title) },
                            onDismiss = viewModel::dismiss,
                            action = if (state.editingTaste) null else "Pas aan",
                            onAction = { viewModel.editTaste(true) },
                            emptyText = "Alles weggeveegd. Hierna rekent Ontdek opnieuw.",
                            modifier = Modifier.padding(bottom = if (state.lastDismissed == null) 20.dp else 6.dp)
                        )
                        state.lastDismissed?.let { gone ->
                            UndoLine(
                                title = gone.entry.title,
                                onUndo = viewModel::undoDismiss,
                                onClose = viewModel::forgetDismissed,
                                modifier = Modifier.padding(bottom = 14.dp)
                            )
                        }
                    }
                }

                DiscoverSection.EPISODES -> if (state.episodes.isNotEmpty()) item(key = "episodes") {
                    SuggestionRow(
                        title = "Afleveringen voor jou",
                        subtitle = "Uit Apple's afleveringenlijsten van ${state.myGenres.take(2).joinToString(" en ")}",
                        suggestions = state.episodesShown,
                        onOpen = { _, _, _ -> },
                        onOpenEntry = { suggestion ->
                            val entry = suggestion.entry
                            entry.showId?.let { openFrom(DiscoverSection.EPISODES, it, entry.feedUrl, entry.publisher) }
                        },
                        caption = { suggestion ->
                            val entry = suggestion.entry
                            listOfNotNull(
                                entry.publisher.takeIf { it.isNotBlank() },
                                listOfNotNull(suggestion.reason, minutes(entry.durationMillis)).joinToString(" · ")
                            ).joinToString("\n")
                        },
                        between = {
                            LengthChips(
                                chosen = state.length,
                                onChoose = viewModel::setLength,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                        },
                        emptyText = "Geen afleveringen van deze lengte in jouw lijsten.",
                        modifier = Modifier.padding(bottom = 20.dp)
                    )
                }

                DiscoverSection.ABROAD -> if (state.abroad.isNotEmpty()) item(key = "abroad") {
                    SuggestionRow(
                        title = "Groot elders, nog niet hier",
                        subtitle = "Hoog in de lijsten van ${Discovery.neighboursOf(countryCode).joinToString(", ") { Catalog.country(it).label }} " +
                            "in jouw genres; in $countryLabel niet of veel lager",
                        suggestions = state.abroad,
                        onOpen = { id, feed, title -> openFrom(DiscoverSection.ABROAD, id, feed, title) },
                        onDismiss = viewModel::dismiss,
                        modifier = Modifier.padding(bottom = 20.dp)
                    )
                }

                DiscoverSection.MY_MOVERS -> if (state.myMovers.isNotEmpty()) item(key = "myMovers") {
                    SectionHeader(
                        "Stijgers in jouw genres",
                        action = state.myGenres.take(2).joinToString(" · ")
                    )
                    MoverRow(
                        movers = state.myMovers.take(20),
                        onOpen = { mover ->
                            mover.showId?.let { openFrom(DiscoverSection.MY_MOVERS, it, mover.feedUrl, mover.title) }
                        },
                        onOpenGenre = { category -> onPick(Catalog.country(countryCode), category) }
                    )
                    Spacer(Modifier.height(16.dp))
                }

                DiscoverSection.MOVERS -> item(key = "movers") {
                    SectionHeader(
                        "Grootste stijgers",
                        action = "$countryLabel \u00b7 sinds gisteren"
                    )
                    val movers = state.movers.filterNot { it.source + it.id in mineIds }
                    if (movers.isEmpty()) {
                        Text(
                            if (state.loading) "Stijgers laden…"
                            else "Nog geen stijgers voor $countryLabel: daarvoor zijn twee vastgelegde dagen nodig.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    } else {
                        MoverRow(
                            movers = movers.take(20),
                            onOpen = { mover ->
                                mover.showId?.let { openFrom(DiscoverSection.MOVERS, it, mover.feedUrl, mover.title) }
                            },
                            // Het merkje opent de lijst waarin hij steeg, voor
                            // dit land: dat is de lijst die het cijfer verklaart.
                            onOpenGenre = { category -> onPick(Catalog.country(countryCode), category) }
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }

            item {
                SectionHeader("Lijsten uit andere landen")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(Catalog.countries.filterNot { it.code == countryCode }, key = { it.code }) { country ->
                        val sources = sourceCount(country)
                        Column(
                            modifier = Modifier
                                .width(136.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                .clickable { onPick(country, null) }
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Flag(country.code, width = 30.dp, height = 21.dp, corner = 5.dp)
                            Column {
                                Text(
                                    country.label,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.1).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "$sources ${if (sources == 1) "bron" else "bronnen"}",
                                    fontSize = 11.5.sp,
                                    color = LocalChartColors.current.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            item {
                SectionHeader("Categorie\u00ebn", action = Catalog.country(tileCountry).label)
                // Een categorie bestaat alleen binnen een land. Welk land dat is
                // stond alleen in het tabblad Hitlijsten; nu kies je het hier.
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    items(Catalog.countries, key = { it.code }) { country ->
                        val chosen = country.code == tileCountry
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (chosen) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceContainerLowest
                                )
                                .border(
                                    1.dp,
                                    if (chosen) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline,
                                    RoundedCornerShape(999.dp)
                                )
                                .clickable { tileCountry = country.code }
                                .padding(start = 8.dp, end = 13.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Flag(country.code, width = 20.dp, height = 14.dp, corner = 3.dp)
                            Text(
                                country.label,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (chosen) MaterialTheme.colorScheme.onPrimary
                                else LocalChartColors.current.muted,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            val categories = Catalog.categories.filterNot { it.isAll }
            items(categories.chunked(2)) { pair ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEach { category ->
                        val colour = TILE_COLORS[categories.indexOf(category) % TILE_COLORS.size]
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(62.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colour)
                                .clickable { onPick(Catalog.country(tileCountry), category) }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            val ink = if (colour.luminance() > 0.45f) TILE_INK_DARK else TILE_INK
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                WoolIcons.genre(category.appleGenreId)?.let { teken ->
                                    Icon(teken, null, tint = ink, modifier = Modifier.size(21.dp))
                                }
                                Text(
                                    category.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.15).sp,
                                    color = ink,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
    }
}

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

/** Een rij stijgers; dezelfde voor alle stijgers en voor die in jouw genres. */
@Composable
private fun MoverRow(
    movers: List<DatasetMover>,
    onOpen: (DatasetMover) -> Unit,
    onOpenGenre: (Category) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(movers, key = { it.source + it.id }) { mover ->
            MoverCard(mover = mover, onOpen = { onOpen(mover) }, onOpenGenre = onOpenGenre)
        }
    }
}

/**
 * De vraag naar je smaak: een paar genres aanwijzen. Voor wie nog niets volgt
 * is dat de enige manier om iets op maat te krijgen; wie al volgt, kan er zijn
 * profiel mee bijsturen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TasteCard(
    chosen: List<Int>,
    hasLibrary: Boolean,
    onSave: (List<Int>) -> Unit,
    onClose: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val colors = LocalChartColors.current
    val picked = remember(chosen) { mutableStateListOf<Int>().apply { addAll(chosen) } }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (hasLibrary) "Stuur je voorstellen bij" else "Waar luister je graag naar?",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold)
                )
                Text(
                    if (hasLibrary) "Deze genres tellen mee naast wat je volgt en luistert."
                    else "Kies een paar genres. Ontdek rekent op je toestel; er gaat niets naar buiten.",
                    fontSize = 12.sp,
                    color = colors.muted,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            if (onClose != null) IconAction(WoolIcons.Close, "Sluiten", onClose)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Catalog.categories.filterNot { it.isAll }.forEach { category ->
                val id = category.appleGenreId ?: return@forEach
                val on = id in picked
                Chip(
                    label = category.label,
                    selected = on,
                    icon = WoolIcons.genre(id),
                    onClick = { if (on) picked.remove(id) else picked.add(id) }
                )
            }
        }
        val changed = picked.toSet() != chosen.toSet()
        Text(
            when {
                picked.isEmpty() && chosen.isEmpty() -> "Kies er minstens één"
                changed -> "Klaar"
                else -> "Opgeslagen"
            },
            style = MaterialTheme.typography.labelLarge,
            color = if (changed) MaterialTheme.colorScheme.onPrimary else colors.muted,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (changed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(enabled = changed) { onSave(picked.toList()) }
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

/** De lengtekeuze boven "Afleveringen voor jou". */
@Composable
private fun LengthChips(chosen: Length, onChoose: (Length) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
    ) {
        items(Length.entries.toList(), key = { it.name }) { length ->
            Chip(label = length.label, selected = length == chosen, icon = null, onClick = { onChoose(length) })
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector?, onClick: () -> Unit) {
    val isOn = selected
    val ink = if (isOn) MaterialTheme.colorScheme.onPrimary else LocalChartColors.current.muted
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(999.dp)
            )
            .clickable(onClick = onClick)
            .semantics { this.selected = isOn }
            .padding(start = if (icon != null) 9.dp else 13.dp, end = 13.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        icon?.let { Icon(it, null, tint = ink, modifier = Modifier.size(15.dp)) }
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
    }
}

/** Na het wegvegen: wat er wegging, met de weg terug. */
@Composable
private fun UndoLine(title: String, onUndo: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Weggehaald: $title. Je krijgt hierna minder van dit soort.",
            fontSize = 12.sp,
            color = LocalChartColors.current.muted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            "Terugzetten",
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onUndo)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        )
        IconAction(WoolIcons.Close, "Melding sluiten", onClose)
    }
}

/** Een tip als kaart: de podcast, het citaat uit het artikel, en wie het schreef. */
@Composable
private fun TipCard(tip: MediaTip, onClick: () -> Unit) {
    val colors = LocalChartColors.current
    Column(
        modifier = Modifier
            .width(236.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            Artwork(tip.artworkUrl, 48.dp, corner = 11.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    tip.showTitle.orEmpty(),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    tip.publisher,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            tip.headline,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            OutletMark(tip.outlet, size = 18.dp, logoUrl = tip.logo, host = tip.host)
            Text(
                listOfNotNull(tip.outlet, shortDate(tip.date)).joinToString(" · "),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MoverCard(
    mover: DatasetMover,
    onOpen: () -> Unit,
    onOpenGenre: (Category) -> Unit
) {
    val colors = LocalChartColors.current
    // Uit welke lijst dit cijfer komt. Het genre-id staat in de gegevens; voor
    // wat er al lag valt het nog uit de naam te halen.
    val category = Catalog.categoryOrNull(mover.genreId)
        ?: Catalog.categories.firstOrNull { it.label == mover.genreLabel && !it.isAll }
    Column(
        modifier = Modifier
            .width(124.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpen)
    ) {
        Artwork(mover.artworkUrl, 124.dp, corner = 14.dp)
        Spacer(Modifier.height(9.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(WoolIcons.Up, null, tint = colors.onRiseContainer, modifier = Modifier.size(10.dp))
            Text(
                "${mover.move} → #${mover.rank} ${if (mover.source == "spotify") "Spotify" else "Apple"}",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = colors.onRiseContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            mover.title,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 17.sp,
            letterSpacing = (-0.1).sp,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            mover.publisher,
            fontSize = 11.5.sp,
            color = colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp)
        )
        // De lijst waarin hij steeg, als merkje op een eigen regel. Achter de
        // maker viel hij er bijna altijd af, en zonder die lijst zegt een sprong
        // van tachtig plaatsen niet veel.
        Spacer(Modifier.height(6.dp))
        val teken = category?.let { WoolIcons.genre(it.appleGenreId) }
        val ink = if (category != null) MaterialTheme.colorScheme.onPrimaryContainer else colors.muted
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(
                    if (category != null) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                )
                .clickable(enabled = category != null) { category?.let(onOpenGenre) }
                .padding(start = if (teken != null) 6.dp else 9.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            teken?.let { Icon(it, null, tint = ink, modifier = Modifier.size(14.dp)) }
            Text(
                category?.label ?: "Alle categorieën",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
