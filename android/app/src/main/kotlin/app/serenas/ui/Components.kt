package app.serenas.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.serenas.R
import app.serenas.core.Kind
import app.serenas.core.Segment

val CardShape = RoundedCornerShape(24.dp)
val ScreenPadding = 16.dp
val CardPadding = 20.dp

/**
 * Screen header: large title, optional back arrow and overflow button. Without the arrow the title
 * starts where the cards' content does, so the screen has one left edge.
 */
@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, onMore: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (onBack != null) 4.dp else CardPadding, end = 4.dp, top = 24.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
            }
            Spacer(Modifier.width(4.dp))
        }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (onMore != null) {
            IconButton(onClick = onMore) {
                Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.settings_title))
            }
        }
    }
}

/**
 * A white card with a small grey label: one card per topic. [footer] is a full-width row at the
 * bottom (a [CardAction]): it gets no side padding, so its touch area reaches the card edges.
 */
@Composable
fun SectionCard(
    label: String?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = CardPadding,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth().clip(CardShape).let { if (onClick != null) it.clickable(onClick = onClick) else it },
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column {
            Column(
                Modifier.padding(
                    start = contentPadding, end = contentPadding, top = contentPadding,
                    // The footer row has its own vertical padding.
                    bottom = if (footer != null) 4.dp else contentPadding,
                ),
            ) {
                if (label != null) {
                    Text(label, style = CardLabel)
                    Spacer(Modifier.height(8.dp))
                }
                content()
            }
            if (footer != null) {
                footer()
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

/**
 * A text action at the bottom of a card, the same everywhere: muted body text across the full width,
 * with a chevron only when it opens another screen. Not green (green means lived time) and not
 * louder than the content: showing phone time should stay a quiet option (D89).
 */
@Composable
fun CardAction(text: String, onClick: () -> Unit, opensScreen: Boolean = false) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = CardPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = color)
        if (opensScreen) Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
    }
}

/** Legend row: a colored bar, a label and a right-aligned value. */
@Composable
fun LegendRow(kind: Kind, value: String, label: String = stringResource(kindLabel(kind)), muted: Boolean = false) {
    val color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(kindColor(kind)))
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = color, maxLines = 1)
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = color, maxLines = 1)
    }
}

/**
 * Sleep below the lived kinds, dimmed like phone time: both stay outside the headline number
 * (D51). The caption says where sleep came from (D59).
 */
@Composable
fun SleepRow(sleepMs: Long, fromHealthConnect: Boolean) {
    if (sleepMs < 60_000) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(sleepColor()))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.kind_sleep), style = MaterialTheme.typography.bodyLarge, color = muted)
            val source = if (fromHealthConnect) R.string.sleep_source_hc else R.string.sleep_source_estimate
            Text(stringResource(source), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Spacer(Modifier.width(12.dp))
        Text(duration(sleepMs), style = MaterialTheme.typography.bodyLarge, color = muted)
    }
}

/** Swatch used where a color needs a text label next to it. */
@Composable
fun Swatch(color: Color, size: Dp = 10.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(3.dp)).background(color))
}
