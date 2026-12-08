package nl.woolacast.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.woolacast.data.reco.Suggestion
import nl.woolacast.ui.theme.LocalChartColors

/**
 * Een rij voorgestelde podcasts, met onder elke tegel de reden waarom hij er
 * staat. Die reden is geen sier: een voorstel zonder uitleg is een gok, en de
 * lezer hoort te kunnen zien waar hij vandaan komt.
 */
@Composable
fun SuggestionRow(
    title: String,
    suggestions: List<Suggestion>,
    onOpen: (showId: String, feedUrl: String?, title: String) -> Unit,
    modifier: Modifier = Modifier,
    /** Gezet: een tik geeft het hele voorstel, voor tegels die geen show zijn (een aflevering). */
    onOpenEntry: ((Suggestion) -> Unit)? = null,
    subtitle: String? = null,
    /** Gezet: elke tegel krijgt een kruisje om hem weg te vegen. */
    onDismiss: ((Suggestion) -> Unit)? = null,
    /** Een woordje rechts naast de titel, zoals "Pas aan". */
    action: String? = null,
    onAction: (() -> Unit)? = null,
    /** De tekst onder een tegel; standaard de reden. */
    caption: (Suggestion) -> String = { it.reason },
    /** Iets tussen de kop en de tegels, zoals een filter. */
    between: (@Composable () -> Unit)? = null,
    /** Gezet: bij een lege rij blijft de kop staan, met deze tekst eronder. */
    emptyText: String? = null
) {
    if (suggestions.isEmpty() && emptyText == null) return
    Column(modifier = modifier) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = if (subtitle == null) 10.dp else 2.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 16.sp, fontWeight = FontWeight.Bold
                ),
                modifier = Modifier.weight(1f)
            )
            if (action != null) {
                Text(
                    action,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.5.sp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                        .clickable(enabled = onAction != null) { onAction?.invoke() }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
        if (subtitle != null) {
            Text(
                subtitle,
                fontSize = 11.5.sp,
                color = LocalChartColors.current.muted,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp)
            )
        }
        between?.invoke()
        if (suggestions.isEmpty() && emptyText != null) {
            Text(
                emptyText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            return@Column
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Een sleutel moet uniek zijn, anders valt Compose om. Een voorstel
            // zonder id zou er twee lege sleutels van maken.
            items(suggestions.filter { it.entry.id.isNotBlank() }.distinctBy { it.entry.id },
                  key = { it.entry.id }) { suggestion ->
                val entry = suggestion.entry
                Column(
                    modifier = Modifier
                        .width(116.dp)
                        .clickable {
                            if (onOpenEntry != null) onOpenEntry(suggestion)
                            else onOpen(entry.id, entry.feedUrl, entry.title)
                        }
                ) {
                    Box {
                        Artwork(entry.artworkUrl, 116.dp, corner = 14.dp)
                        if (onDismiss != null) {
                            // Klein, maar met een vinger te raken: het vlak is groter dan het teken.
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(36.dp)
                                    .clickable { onDismiss(suggestion) }
                                    .semantics { contentDescription = "Niet voor mij: ${entry.title}" },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.55f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(WoolIcons.Close, null, tint = Color.White, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(
                        entry.title,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 16.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        caption(suggestion),
                        fontSize = 11.sp,
                        color = LocalChartColors.current.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
