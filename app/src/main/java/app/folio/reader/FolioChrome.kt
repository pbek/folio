package app.folio.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The page frame every full screen shares: backdrop, safe insets and a centred reading column. */
@Composable
internal fun FolioScreen(
    modifier: Modifier = Modifier,
    maxWidth: Int? = 540,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().background(FolioBackdrop), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier.widthIn(max = maxWidth?.dp ?: Dp.Infinity).fillMaxSize().safeDrawingPadding(),
                content = content,
            )
        }
    }
}

/** Horizontal inset shared by every screen's content column. */
internal val FolioGutter = 22.dp

/**
 * A back affordance plus an optional trailing action, aligned across every screen.
 * The row is inset so the back glyph lines up with the content gutter below it.
 */
@Composable
internal fun FolioTopBar(
    back: () -> Unit,
    modifier: Modifier = Modifier,
    backLabel: String = "Back",
    backEnabled: Boolean = true,
    title: String? = null,
    compactBack: Boolean = false,
    action: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = FolioGutter - 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (compactBack) {
            IconButton(back, enabled = backEnabled) {
                FolioGlyph(FolioIcon.Back, LocalContentColor.current, Modifier.size(20.dp), label = backLabel)
            }
        } else {
            TextButton(back, enabled = backEnabled, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                FolioButtonLabel(backLabel, FolioIcon.Back, iconSize = 17)
            }
        }
        if (title == null) {
            Spacer(Modifier.weight(1f))
        } else {
            Text(
                title, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
        }
        action()
    }
}

/** Glyph and label laid out the same way inside every Folio button. */
@Composable
internal fun FolioButtonLabel(
    text: String,
    icon: FolioIcon? = null,
    iconAfter: Boolean = false,
    iconSize: Int = 16,
    style: TextStyle = MaterialTheme.typography.labelLarge,
) {
    if (icon != null && !iconAfter) {
        FolioGlyph(icon, LocalContentColor.current, Modifier.size(iconSize.dp))
        Spacer(Modifier.width(8.dp))
    }
    Text(text, style = style)
    if (icon != null && iconAfter) {
        Spacer(Modifier.width(8.dp))
        FolioGlyph(icon, LocalContentColor.current, Modifier.size(iconSize.dp))
    }
}

/** Pill-shaped secondary action with the shared hairline outline. */
@Composable
internal fun FolioOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val outline = MaterialTheme.colorScheme.outline
    OutlinedButton(
        onClick, modifier, enabled = enabled, shape = CircleShape,
        border = BorderStroke(1.dp, if (enabled) outline else outline.copy(alpha = .5f)),
        contentPadding = contentPadding, content = content,
    )
}

/** Small capitalised lead-in used above section headings. */
@Composable
internal fun FolioEyebrow(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    letterSpacing: Int = 2,
) {
    Text(
        text, color = color, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = letterSpacing.sp),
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
    FolioTile(modifier, accent, size) { FolioGlyph(icon, accent, Modifier.size((size * .5f).dp)) }
}

/** Accent tile carrying a title's initial, used where a book has no artwork. */
@Composable
internal fun FolioMonogram(
    title: String,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    size: Int = 44,
) {
    FolioTile(modifier, accent, size) {
        Text(
            title.trim().firstOrNull()?.uppercase().orEmpty(), color = accent,
            style = MaterialTheme.typography.titleLarge,
        )
    }
}

@Composable
private fun FolioTile(modifier: Modifier, accent: Color, size: Int, content: @Composable () -> Unit) {
    Box(
        modifier.size(size.dp).background(accent.copy(alpha = .13f), RoundedCornerShape((size * .32f).dp)),
        contentAlignment = Alignment.Center,
    ) { content() }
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
    Surface(modifier, shape = shape, color = colors.surfaceContainer, border = border) {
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
    val (icon, accent) = when (tone) {
        FolioNoticeTone.Error -> FolioIcon.Alert to colors.error
        FolioNoticeTone.Info -> FolioIcon.Info to colors.secondary
        FolioNoticeTone.Success -> FolioIcon.Check to colors.primary
    }
    val container = when (tone) {
        FolioNoticeTone.Error -> colors.errorContainer
        else -> colors.surfaceContainerHigh
    }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = container) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
            FolioGlyph(icon, accent, Modifier.padding(top = 2.dp).size(17.dp))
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
        dismissButton = dismissButton,
    )
}

@Composable
internal fun ImportOption(
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (checked && enabled) colors.primary.copy(alpha = .08f) else colors.surfaceContainerLow,
    ) {
        Row(
            Modifier.fillMaxWidth()
                .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
                .heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked, onCheckedChange = null, enabled = enabled)
            Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title, style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
                )
                Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}
