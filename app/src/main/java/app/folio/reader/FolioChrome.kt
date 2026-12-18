package app.folio.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The page frame every full screen shares: backdrop, safe insets and a centred reading column. */
@Composable
internal fun FolioScreen(
    modifier: Modifier = Modifier,
    maxWidth: Int = 540,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().background(FolioBackdrop), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier.widthIn(max = maxWidth.dp).fillMaxSize().safeDrawingPadding(),
                content = content,
            )
        }
    }
}

/** A back affordance plus an optional trailing action, aligned across every screen. */
@Composable
internal fun FolioTopBar(
    back: () -> Unit,
    backLabel: String = "Back",
    backEnabled: Boolean = true,
    modifier: Modifier = Modifier,
    title: String? = null,
    action: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(back, enabled = backEnabled, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            FolioGlyph(FolioIcon.Back, LocalContentColor.current, Modifier.size(17.dp))
            Spacer(Modifier.width(7.dp))
            Text(backLabel, style = MaterialTheme.typography.labelLarge)
        }
        if (title == null) {
            Spacer(Modifier.weight(1f))
        } else {
            Text(
                title, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
        }
        action()
    }
}

/** Small capitalised lead-in used above section headings. */
@Composable
internal fun FolioEyebrow(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Text(
        text, color = color, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.sp),
        modifier = modifier,
    )
}

/** Rounded accent tile that fronts cards, dialogs and headings. */
@Composable
internal fun FolioIconTile(
    icon: FolioIcon,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    size: Int = 44,
) {
    Box(
        modifier.size(size.dp).background(accent.copy(alpha = .13f), RoundedCornerShape((size * .32f).dp)),
        contentAlignment = Alignment.Center,
    ) {
        FolioGlyph(icon, accent, Modifier.size((size * .5f).dp))
    }
}

/** Outlined pill used for counts and short statuses. */
@Composable
internal fun FolioTag(text: String, modifier: Modifier = Modifier, accent: Color = MaterialTheme.colorScheme.primary) {
    Text(
        text, color = accent, style = MaterialTheme.typography.labelSmall,
        modifier = modifier.border(1.dp, accent.copy(alpha = .3f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

/** Raised panel with the shared radius, fill and hairline border. */
@Composable
internal fun FolioCard(
    modifier: Modifier = Modifier,
    accented: Boolean = false,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    val border = BorderStroke(1.dp, if (accented) colors.primary.copy(alpha = .55f) else colors.outline)
    val clickable = if (onClick != null && enabled) {
        Modifier.clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
    } else Modifier
    Surface(
        modifier, shape = shape, color = colors.surfaceContainer,
        border = border, tonalElevation = 1.dp,
    ) {
        Column(Modifier.clip(shape).then(clickable), content = content)
    }
}

/** Inset block used inside cards and dialogs for secondary detail. */
@Composable
internal fun FolioInset(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier, shape = MaterialTheme.shapes.small,
        color = accent?.copy(alpha = .10f) ?: colors.surfaceContainerLowest,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp), content = content)
    }
}

internal enum class FolioNoticeTone { Error, Info, Success }

/** Inline notice for errors and confirmations, matched to the surrounding surfaces. */
@Composable
internal fun FolioNotice(text: String, modifier: Modifier = Modifier, tone: FolioNoticeTone = FolioNoticeTone.Error) {
    val colors = MaterialTheme.colorScheme
    val accent = when (tone) {
        FolioNoticeTone.Error -> colors.error
        FolioNoticeTone.Info -> colors.secondary
        FolioNoticeTone.Success -> colors.primary
    }
    val container = when (tone) {
        FolioNoticeTone.Error -> colors.errorContainer
        else -> colors.surfaceContainerHigh
    }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = container) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
            FolioGlyph(
                if (tone == FolioNoticeTone.Success) FolioIcon.Check else FolioIcon.Sparkle,
                accent, Modifier.padding(top = 1.dp).size(17.dp),
            )
            Text(
                text, color = if (tone == FolioNoticeTone.Error) colors.onErrorContainer else colors.onSurface,
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp),
            )
        }
    }
}

/** Dialog shell with the shared icon tile, serif heading and button layout. */
@Composable
internal fun FolioDialog(
    onDismiss: () -> Unit,
    title: String,
    icon: FolioIcon,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
    accent: Color = MaterialTheme.colorScheme.primary,
    text: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = 12.dp),
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = colors.surfaceContainerHigh,
        tonalElevation = 0.dp,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                FolioIconTile(icon, accent = accent, size = 40)
                Text(
                    title, style = MaterialTheme.typography.headlineSmall, color = colors.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
            }
        },
        text = text,
        confirmButton = confirmButton,
        dismissButton = dismissButton?.let { { it() } },
    )
}
