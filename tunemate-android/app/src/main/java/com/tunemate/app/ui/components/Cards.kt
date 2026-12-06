package com.tunemate.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemate.app.ui.theme.BrowseTileColors
import com.tunemate.app.ui.theme.NumeralStyle
import com.tunemate.app.ui.theme.Spacing
import com.tunemate.app.ui.theme.TuneColors
import com.tunemate.app.ui.theme.TuneShapes
import kotlin.math.abs

/** Section title, optional subtitle, optional "See all". */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null, onSeeAll: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = Spacing.gutter), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = TuneColors.Navy)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onSeeAll != null) {
            Text(
                "See all",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                color = TuneColors.Navy,
                modifier = Modifier.clip(TuneShapes.pill).clickable(onClick = onSeeAll).padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/** Horizontal row of cards with 12 dp gaps and gutter padding. */
@Composable
fun HorizontalRail(
    modifier: Modifier = Modifier,
    state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        state = state,
        contentPadding = PaddingValues(horizontal = Spacing.gutter),
        horizontalArrangement = Arrangement.spacedBy(Spacing.railGap),
        content = content,
    )
}

/** Level-1 card: surface fill, optional taupe hairline. */
@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    outlined: Boolean = false,
    padding: Dp = 16.dp,
    color: Color = TuneColors.Surface,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    // A Column, not a Box: cards with several children (text, then a button) used to draw them on
    // top of each other (the Home "Describe my routine" card overlapped its text).
    Column(
        modifier
            .pressScale(interaction)
            .clip(TuneShapes.md)
            .background(color)
            .then(if (outlined) Modifier.border(BorderStroke(1.dp, TuneColors.Taupe.copy(alpha = 0.6f)), TuneShapes.md) else Modifier)
            .then(if (onClick != null) Modifier.clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick) else Modifier)
            .padding(padding)
    ) { content() }
}

/** 148 dp cover + title + meta (playlists, hobby playlists, daily mixes). */
@Composable
fun SquareCard(
    title: String,
    coverUrl: String?,
    seedId: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    size: Dp = 148.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.width(size).pressScale(interaction).clickable(interaction, null, onClick = onClick)) {
        Artwork(coverUrl, seedId, Modifier.size(size), shape = TuneShapes.md)
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Hero mix card: 280 × 180, tinted background, fanned covers, cream play circle. */
@Composable
fun MixCard(
    title: String,
    subtitle: String,
    covers: List<Pair<String?, Long>>,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = TuneColors.Navy,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(280.dp, 180.dp)
            .pressScale(interaction)
            .clip(TuneShapes.lg)
            .background(tint)
            .clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick)
    ) {
        covers.take(3).forEachIndexed { i, (url, seed) ->
            val angle = listOf(-6f, 0f, 6f)[i]
            Artwork(
                url, seed,
                Modifier.align(Alignment.TopEnd).offset(x = (-16 - i * 28).dp, y = (16 + i * 6).dp).size(92.dp).rotate(angle),
                shape = TuneShapes.sm,
            )
        }
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp).fillMaxWidth(0.7f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = TuneColors.OnNavy, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Full OnNavy: the muted tone fell to 3.2:1 on the Ocean tint (WCAG AA needs 4.5).
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = TuneColors.OnNavy, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(14.dp).size(48.dp).clip(TuneShapes.circle).background(TuneColors.Cream)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onPlay),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.PlayArrow, "Play", tint = TuneColors.Navy) }
    }
}

/** Artist circle (photo or generated art) with the name below. */
@Composable
fun ArtistCard(name: String, onClick: () -> Unit, modifier: Modifier = Modifier, imageUrl: String? = null, size: Dp = 112.dp) {
    Column(modifier.width(size).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Artwork(imageUrl, name.hashCode().toLong(), Modifier.size(size), shape = TuneShapes.circle)
        Spacer(Modifier.height(8.dp))
        Text(name, style = MaterialTheme.typography.titleMedium, color = TuneColors.Navy, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** Browse grid tile: solid fill from the fixed set, rotated cover breaking out of the corner. */
@Composable
fun BrowseTile(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, coverUrl: String? = null, seedId: Long = title.hashCode().toLong()) {
    val (fill, text) = BrowseTileColors[(abs(title.hashCode()) % BrowseTileColors.size)]
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .height(96.dp)
            .pressScale(interaction)
            .clip(TuneShapes.md)
            .background(fill)
            .clickable(interaction, androidx.compose.material3.ripple(), onClick = onClick)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = text, modifier = Modifier.padding(14.dp).fillMaxWidth(0.7f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Artwork(coverUrl, seedId, Modifier.align(Alignment.BottomEnd).offset(x = 14.dp, y = 10.dp).size(64.dp).rotate(20f), shape = TuneShapes.sm)
    }
}

/** Big numeral + label (Insights, Profile). */
@Composable
fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    SurfaceCard(modifier) {
        Column {
            Text(value, style = NumeralStyle, color = TuneColors.Navy)
            Text(label, style = MaterialTheme.typography.labelMedium, color = TuneColors.TextSecondary)
        }
    }
}

/** 36 dp pill chip. Selected = navy with a check. */
@Composable
fun TuneChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null) {
    Row(
        modifier
            .height(36.dp)
            .clip(TuneShapes.pill)
            .background(if (selected) TuneColors.Primary else TuneColors.Surface)
            .then(if (selected) Modifier else Modifier.border(1.dp, TuneColors.Taupe, TuneShapes.pill))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Icon(Icons.Rounded.Check, null, tint = TuneColors.OnNavy, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        } else if (leading != null) {
            leading()
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (selected) TuneColors.OnNavy else TuneColors.Navy, maxLines = 1)
    }
}
