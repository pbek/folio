package app.folio.reader

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Line icons drawn on a shared 24-unit grid so every screen keeps the same weight and feel. */
internal enum class FolioIcon {
    Play, Pause, Previous, Next, SkipBack, SkipForward, Minus, Plus,
    Back, Forward, Bookmark, Book, Books, File, Server, More, Download, Trash,
    Edit, Search, Speaker, Stop, Check, Close, Clipboard, Sparkle, Mark,
}

@Composable
internal fun FolioGlyph(icon: FolioIcon, color: Color, modifier: Modifier = Modifier, label: String? = null) {
    val semantics = if (label == null) {
        Modifier.clearAndSetSemantics {}
    } else {
        Modifier.semantics { contentDescription = label }
    }
    Canvas(modifier.then(semantics)) { drawFolioIcon(icon, color) }
}

internal fun DrawScope.drawFolioIcon(icon: FolioIcon, color: Color) {
    val unit = size.minDimension / 24f
    val origin = Offset((size.width - unit * 24f) / 2f, (size.height - unit * 24f) / 2f)
    val weight = 1.9f * unit

    fun point(x: Float, y: Float) = origin + Offset(x * unit, y * unit)
    fun line(x: Float, y: Float, endX: Float, endY: Float, width: Float = weight) =
        drawLine(color, point(x, y), point(endX, endY), width, StrokeCap.Round)
    fun box(x: Float, y: Float, width: Float, height: Float, radius: Float = 2.5f) = drawRoundRect(
        color, point(x, y), Size(width * unit, height * unit), CornerRadius(radius * unit), style = Stroke(weight),
    )
    fun shape(fill: Boolean = true, block: Path.() -> Unit) {
        val path = Path().apply(block)
        if (fill) drawPath(path, color)
        else drawPath(path, color, style = Stroke(weight, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    fun triangle(left: Boolean, shift: Float = 0f) = shape {
        val tip = if (left) 4.5f else 19.5f
        val base = if (left) 19f else 5f
        moveTo((base + shift) * unit + origin.x, 4.8f * unit + origin.y)
        lineTo((tip + shift) * unit + origin.x, 12f * unit + origin.y)
        lineTo((base + shift) * unit + origin.x, 19.2f * unit + origin.y)
        close()
    }
    fun arrow(left: Boolean) {
        val direction = if (left) -1f else 1f
        val head = 12f + direction * 4.4f
        line(12f - direction * 5.4f, 12f, head, 12f)
        line(head - direction * 5f, 12f - 5f, head, 12f)
        line(head - direction * 5f, 12f + 5f, head, 12f)
    }

    when (icon) {
        FolioIcon.Play -> triangle(left = false, shift = 1f)
        FolioIcon.Pause -> {
            line(9f, 5.5f, 9f, 18.5f, 2.6f * unit)
            line(15f, 5.5f, 15f, 18.5f, 2.6f * unit)
        }
        FolioIcon.Previous -> {
            line(5f, 5.5f, 5f, 18.5f, 2.4f * unit)
            triangle(left = true, shift = 1.5f)
        }
        FolioIcon.Next -> {
            line(19f, 5.5f, 19f, 18.5f, 2.4f * unit)
            triangle(left = false, shift = -1.5f)
        }
        FolioIcon.SkipBack -> for (x in listOf(13.5f, 19f)) {
            line(x, 6.5f, x - 5.5f, 12f)
            line(x - 5.5f, 12f, x, 17.5f)
        }
        FolioIcon.SkipForward -> for (x in listOf(10.5f, 16f)) {
            line(x, 6.5f, x + 5.5f, 12f)
            line(x + 5.5f, 12f, x, 17.5f)
        }
        FolioIcon.Minus -> line(6f, 12f, 18f, 12f)
        FolioIcon.Plus -> {
            line(6f, 12f, 18f, 12f)
            line(12f, 6f, 12f, 18f)
        }
        FolioIcon.Back -> arrow(left = true)
        FolioIcon.Forward -> {
            line(16.4f - 5f, 12f - 5f, 16.4f, 12f)
            line(16.4f - 5f, 12f + 5f, 16.4f, 12f)
        }
        FolioIcon.Bookmark -> shape(fill = false) {
            moveTo(6f * unit + origin.x, 4.5f * unit + origin.y)
            lineTo(18f * unit + origin.x, 4.5f * unit + origin.y)
            lineTo(18f * unit + origin.x, 19.5f * unit + origin.y)
            lineTo(12f * unit + origin.x, 15f * unit + origin.y)
            lineTo(6f * unit + origin.x, 19.5f * unit + origin.y)
            close()
        }
        FolioIcon.Book -> {
            shape(fill = false) {
                moveTo(12f * unit + origin.x, 7f * unit + origin.y)
                cubicTo(9.6f * unit + origin.x, 4.8f * unit + origin.y, 6.6f * unit + origin.x, 4.2f * unit + origin.y,
                    3.6f * unit + origin.x, 4.8f * unit + origin.y)
                lineTo(3.6f * unit + origin.x, 17.2f * unit + origin.y)
                cubicTo(6.6f * unit + origin.x, 16.6f * unit + origin.y, 9.8f * unit + origin.x, 17.2f * unit + origin.y,
                    12f * unit + origin.x, 19.4f * unit + origin.y)
                cubicTo(14.2f * unit + origin.x, 17.2f * unit + origin.y, 17.4f * unit + origin.x, 16.6f * unit + origin.y,
                    20.4f * unit + origin.x, 17.2f * unit + origin.y)
                lineTo(20.4f * unit + origin.x, 4.8f * unit + origin.y)
                cubicTo(17.4f * unit + origin.x, 4.2f * unit + origin.y, 14.4f * unit + origin.x, 4.8f * unit + origin.y,
                    12f * unit + origin.x, 7f * unit + origin.y)
                close()
            }
            line(12f, 7f, 12f, 19.4f, 1.4f * unit)
        }
        FolioIcon.Books -> {
            box(3f, 5f, 5f, 14f, 1.4f)
            box(9f, 7f, 5f, 12f, 1.4f)
            line(17f, 6f, 21f, 18f)
            line(2f, 21.5f, 22f, 21.5f, 1.5f * unit)
        }
        FolioIcon.File -> {
            box(5f, 3f, 14f, 18f, 2.2f)
            line(8.5f, 9f, 15.5f, 9f, 1.5f * unit)
            line(8.5f, 13f, 15.5f, 13f, 1.5f * unit)
            line(8.5f, 17f, 12.5f, 17f, 1.5f * unit)
        }
        FolioIcon.Server -> {
            box(3f, 4.5f, 18f, 6f, 2f)
            box(3f, 13.5f, 18f, 6f, 2f)
            for (y in listOf(7.5f, 16.5f)) {
                drawCircle(color, 1f * unit, point(7f, y))
                line(13f, y, 17f, y, 1.5f * unit)
            }
        }
        FolioIcon.More -> for (y in listOf(6f, 12f, 18f)) drawCircle(color, 1.5f * unit, point(12f, y))
        FolioIcon.Download -> {
            line(12f, 4f, 12f, 14.5f)
            line(7.5f, 10.5f, 12f, 15f)
            line(16.5f, 10.5f, 12f, 15f)
            line(5f, 19.5f, 19f, 19.5f)
        }
        FolioIcon.Trash -> {
            line(4.5f, 6.5f, 19.5f, 6.5f)
            line(9.5f, 6.5f, 10.5f, 3.5f, 1.5f * unit)
            line(14.5f, 6.5f, 13.5f, 3.5f, 1.5f * unit)
            shape(fill = false) {
                moveTo(6.5f * unit + origin.x, 9f * unit + origin.y)
                lineTo(7.4f * unit + origin.x, 20f * unit + origin.y)
                lineTo(16.6f * unit + origin.x, 20f * unit + origin.y)
                lineTo(17.5f * unit + origin.x, 9f * unit + origin.y)
            }
        }
        FolioIcon.Edit -> {
            shape(fill = false) {
                moveTo(4.5f * unit + origin.x, 19.5f * unit + origin.y)
                lineTo(5.2f * unit + origin.x, 15.4f * unit + origin.y)
                lineTo(16f * unit + origin.x, 4.6f * unit + origin.y)
                lineTo(19.4f * unit + origin.x, 8f * unit + origin.y)
                lineTo(8.6f * unit + origin.x, 18.8f * unit + origin.y)
                close()
            }
            line(13.4f, 7.2f, 16.8f, 10.6f, 1.4f * unit)
        }
        FolioIcon.Search -> {
            drawCircle(color, 5.6f * unit, point(10.5f, 10.5f), style = Stroke(weight))
            line(14.8f, 14.8f, 19.5f, 19.5f)
        }
        FolioIcon.Speaker -> {
            shape {
                moveTo(4.5f * unit + origin.x, 9.5f * unit + origin.y)
                lineTo(8f * unit + origin.x, 9.5f * unit + origin.y)
                lineTo(12.5f * unit + origin.x, 5f * unit + origin.y)
                lineTo(12.5f * unit + origin.x, 19f * unit + origin.y)
                lineTo(8f * unit + origin.x, 14.5f * unit + origin.y)
                lineTo(4.5f * unit + origin.x, 14.5f * unit + origin.y)
                close()
            }
            for ((index, radius) in listOf(3.6f, 6.2f).withIndex()) {
                drawArc(
                    color, -55f, 110f, false,
                    topLeft = point(14f - radius, 12f - radius),
                    size = Size(radius * 2 * unit, radius * 2 * unit),
                    style = Stroke((1.7f - index * 0.2f) * unit, cap = StrokeCap.Round),
                )
            }
        }
        FolioIcon.Stop -> drawRoundRect(
            color, point(6f, 6f), Size(12f * unit, 12f * unit), CornerRadius(2.5f * unit),
        )
        FolioIcon.Check -> {
            line(5f, 12.5f, 10f, 17.5f)
            line(10f, 17.5f, 19f, 7f)
        }
        FolioIcon.Close -> {
            line(6.5f, 6.5f, 17.5f, 17.5f)
            line(17.5f, 6.5f, 6.5f, 17.5f)
        }
        FolioIcon.Clipboard -> {
            box(5f, 5f, 14f, 16f, 2.2f)
            drawRoundRect(
                color, point(8.5f, 2.5f), Size(7f * unit, 4.2f * unit), CornerRadius(1.4f * unit),
                style = Stroke(weight),
            )
            line(9f, 12f, 15f, 12f, 1.5f * unit)
            line(9f, 16f, 13f, 16f, 1.5f * unit)
        }
        FolioIcon.Sparkle -> {
            shape {
                moveTo(12f * unit + origin.x, 3f * unit + origin.y)
                cubicTo(13f * unit + origin.x, 9f * unit + origin.y, 15f * unit + origin.x, 11f * unit + origin.y,
                    21f * unit + origin.x, 12f * unit + origin.y)
                cubicTo(15f * unit + origin.x, 13f * unit + origin.y, 13f * unit + origin.x, 15f * unit + origin.y,
                    12f * unit + origin.x, 21f * unit + origin.y)
                cubicTo(11f * unit + origin.x, 15f * unit + origin.y, 9f * unit + origin.x, 13f * unit + origin.y,
                    3f * unit + origin.x, 12f * unit + origin.y)
                cubicTo(9f * unit + origin.x, 11f * unit + origin.y, 11f * unit + origin.x, 9f * unit + origin.y,
                    12f * unit + origin.x, 3f * unit + origin.y)
                close()
            }
        }
        FolioIcon.Mark -> {
            val w = size.width
            val h = size.height
            drawPath(
                Path().apply {
                    moveTo(w * .5f, h * .32f)
                    cubicTo(w * .38f, h * .21f, w * .23f, h * .18f, w * .08f, h * .21f)
                    lineTo(w * .08f, h * .73f)
                    cubicTo(w * .23f, h * .70f, w * .39f, h * .73f, w * .5f, h * .84f)
                    cubicTo(w * .61f, h * .73f, w * .77f, h * .70f, w * .92f, h * .73f)
                    lineTo(w * .92f, h * .21f)
                    cubicTo(w * .77f, h * .18f, w * .62f, h * .21f, w * .5f, h * .32f)
                    lineTo(w * .5f, h * .84f)
                },
                color,
                style = Stroke((w * .027f).coerceAtLeast(1.5.dp.toPx()), cap = StrokeCap.Round),
            )
        }
    }
}
