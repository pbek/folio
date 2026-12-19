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
    Back, Forward, Expand, FullScreen, ExitFullScreen, Bookmark, BookmarkAdd, Book, Books, File, Server, More, Download, Trash,
    Edit, Search, Speaker, Headphones, Stop, Check, Close, Clipboard, Sparkle, Star, StarFilled, Alert, Info, Clock, Mark,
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
    val hairline = 1.5f * unit

    fun point(x: Float, y: Float) = origin + Offset(x * unit, y * unit)
    fun Path.move(x: Float, y: Float) = point(x, y).let { moveTo(it.x, it.y) }
    fun Path.edge(x: Float, y: Float) = point(x, y).let { lineTo(it.x, it.y) }
    fun Path.curve(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        val a = point(x1, y1)
        val b = point(x2, y2)
        val c = point(x3, y3)
        cubicTo(a.x, a.y, b.x, b.y, c.x, c.y)
    }

    fun line(x: Float, y: Float, endX: Float, endY: Float, width: Float = weight) =
        drawLine(color, point(x, y), point(endX, endY), width, StrokeCap.Round)
    fun box(x: Float, y: Float, width: Float, height: Float, radius: Float = 2.5f) = drawRoundRect(
        color, point(x, y), Size(width * unit, height * unit), CornerRadius(radius * unit), style = Stroke(weight),
    )
    fun ring(x: Float, y: Float, radius: Float) = drawCircle(color, radius * unit, point(x, y), style = Stroke(weight))
    fun dot(x: Float, y: Float, radius: Float) = drawCircle(color, radius * unit, point(x, y))
    fun shape(fill: Boolean = true, width: Float = weight, block: Path.() -> Unit) {
        val path = Path().apply(block)
        if (fill) drawPath(path, color)
        else drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    fun chevron(fromX: Float, fromY: Float, tipX: Float, tipY: Float, toX: Float, toY: Float) = shape(fill = false) {
        move(fromX, fromY)
        edge(tipX, tipY)
        edge(toX, toY)
    }
    fun triangle(left: Boolean, shift: Float = 0f) = shape {
        val tip = (if (left) 4.5f else 19.5f) + shift
        val base = (if (left) 19f else 5f) + shift
        move(base, 4.8f)
        edge(tip, 12f)
        edge(base, 19.2f)
        close()
    }
    fun bookmark() = shape(fill = false) {
        move(6f, 4.5f)
        edge(18f, 4.5f)
        edge(18f, 19.5f)
        edge(12f, 15f)
        edge(6f, 19.5f)
        close()
    }

    when (icon) {
        FolioIcon.Headphones -> {
            shape(fill = false) {
                move(4f, 14f)
                edge(4f, 12f)
                curve(4f, 1.5f, 20f, 1.5f, 20f, 12f)
                edge(20f, 14f)
            }
            box(4f, 12f, 4.5f, 7f, radius = 1.5f)
            box(15.5f, 12f, 4.5f, 7f, radius = 1.5f)
        }
        FolioIcon.Clock -> {
            ring(12f, 12f, 8.5f)
            line(12f, 7.5f, 12f, 12f)
            line(12f, 12f, 15.5f, 14f)
        }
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
        FolioIcon.SkipBack -> for (x in listOf(13.5f, 19f)) chevron(x, 6.5f, x - 5.5f, 12f, x, 17.5f)
        FolioIcon.SkipForward -> for (x in listOf(10.5f, 16f)) chevron(x, 6.5f, x + 5.5f, 12f, x, 17.5f)
        FolioIcon.Minus -> line(6f, 12f, 18f, 12f)
        FolioIcon.Plus -> {
            line(6f, 12f, 18f, 12f)
            line(12f, 6f, 12f, 18f)
        }
        FolioIcon.Back -> {
            line(17.4f, 12f, 7.6f, 12f)
            chevron(12.6f, 7f, 7.6f, 12f, 12.6f, 17f)
        }
        FolioIcon.Forward -> chevron(9.5f, 6.5f, 15f, 12f, 9.5f, 17.5f)
        FolioIcon.Expand -> chevron(6.5f, 9.5f, 12f, 15f, 17.5f, 9.5f)
        FolioIcon.FullScreen -> {
            chevron(4.5f, 9f, 4.5f, 4.5f, 9f, 4.5f)
            chevron(15f, 4.5f, 19.5f, 4.5f, 19.5f, 9f)
            chevron(19.5f, 15f, 19.5f, 19.5f, 15f, 19.5f)
            chevron(9f, 19.5f, 4.5f, 19.5f, 4.5f, 15f)
        }
        FolioIcon.ExitFullScreen -> {
            chevron(4.5f, 9f, 9f, 9f, 9f, 4.5f)
            chevron(15f, 4.5f, 15f, 9f, 19.5f, 9f)
            chevron(19.5f, 15f, 15f, 15f, 15f, 19.5f)
            chevron(9f, 19.5f, 9f, 15f, 4.5f, 15f)
        }
        FolioIcon.Bookmark -> bookmark()
        FolioIcon.BookmarkAdd -> {
            bookmark()
            line(9.5f, 9.8f, 14.5f, 9.8f, hairline)
            line(12f, 7.3f, 12f, 12.3f, hairline)
        }
        FolioIcon.Book -> {
            shape(fill = false) {
                move(12f, 7f)
                curve(9.6f, 4.8f, 6.6f, 4.2f, 3.6f, 4.8f)
                edge(3.6f, 17.2f)
                curve(6.6f, 16.6f, 9.8f, 17.2f, 12f, 19.4f)
                curve(14.2f, 17.2f, 17.4f, 16.6f, 20.4f, 17.2f)
                edge(20.4f, 4.8f)
                curve(17.4f, 4.2f, 14.4f, 4.8f, 12f, 7f)
                close()
            }
            line(12f, 7f, 12f, 19.4f, 1.4f * unit)
        }
        FolioIcon.Books -> {
            box(3f, 5f, 5f, 14f, 1.4f)
            box(9f, 7f, 5f, 12f, 1.4f)
            line(17f, 6f, 21f, 18f)
            line(2f, 21.5f, 22f, 21.5f, hairline)
        }
        FolioIcon.File -> {
            box(5f, 3f, 14f, 18f, 2.2f)
            line(8.5f, 9f, 15.5f, 9f, hairline)
            line(8.5f, 13f, 15.5f, 13f, hairline)
            line(8.5f, 17f, 12.5f, 17f, hairline)
        }
        FolioIcon.Server -> {
            box(3f, 4.5f, 18f, 6f, 2f)
            box(3f, 13.5f, 18f, 6f, 2f)
            for (y in listOf(7.5f, 16.5f)) {
                dot(7f, y, 1f)
                line(13f, y, 17f, y, hairline)
            }
        }
        FolioIcon.More -> for (y in listOf(6f, 12f, 18f)) dot(12f, y, 1.5f)
        FolioIcon.Download -> {
            line(12f, 4f, 12f, 14.5f)
            chevron(7.5f, 10.5f, 12f, 15f, 16.5f, 10.5f)
            line(5f, 19.5f, 19f, 19.5f)
        }
        FolioIcon.Trash -> {
            line(4.5f, 6.5f, 19.5f, 6.5f)
            line(9.5f, 6.5f, 10.5f, 3.5f, hairline)
            line(14.5f, 6.5f, 13.5f, 3.5f, hairline)
            shape(fill = false) {
                move(6.5f, 9f)
                edge(7.4f, 20f)
                edge(16.6f, 20f)
                edge(17.5f, 9f)
            }
        }
        FolioIcon.Edit -> {
            shape(fill = false) {
                move(4.5f, 19.5f)
                edge(5.2f, 15.4f)
                edge(16f, 4.6f)
                edge(19.4f, 8f)
                edge(8.6f, 18.8f)
                close()
            }
            line(13.4f, 7.2f, 16.8f, 10.6f, 1.4f * unit)
        }
        FolioIcon.Search -> {
            ring(10.5f, 10.5f, 5.6f)
            line(14.8f, 14.8f, 19.5f, 19.5f)
        }
        FolioIcon.Speaker -> {
            shape {
                move(4.5f, 9.5f)
                edge(8f, 9.5f)
                edge(12.5f, 5f)
                edge(12.5f, 19f)
                edge(8f, 14.5f)
                edge(4.5f, 14.5f)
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
        FolioIcon.Check -> chevron(5f, 12.5f, 10f, 17.5f, 19f, 7f)
        FolioIcon.Close -> {
            line(6.5f, 6.5f, 17.5f, 17.5f)
            line(17.5f, 6.5f, 6.5f, 17.5f)
        }
        FolioIcon.Clipboard -> {
            box(5f, 5f, 14f, 16f, 2.2f)
            box(8.5f, 2.5f, 7f, 4.2f, 1.4f)
            line(9f, 12f, 15f, 12f, hairline)
            line(9f, 16f, 13f, 16f, hairline)
        }
        FolioIcon.Sparkle -> shape {
            move(12f, 3f)
            curve(13f, 9f, 15f, 11f, 21f, 12f)
            curve(15f, 13f, 13f, 15f, 12f, 21f)
            curve(11f, 15f, 9f, 13f, 3f, 12f)
            curve(9f, 11f, 11f, 9f, 12f, 3f)
            close()
        }
        FolioIcon.Star, FolioIcon.StarFilled -> shape(fill = icon == FolioIcon.StarFilled) {
            move(12f, 3f)
            edge(14.8f, 8.7f)
            edge(21.1f, 9.6f)
            edge(16.6f, 14f)
            edge(17.7f, 20.3f)
            edge(12f, 17.3f)
            edge(6.3f, 20.3f)
            edge(7.4f, 14f)
            edge(2.9f, 9.6f)
            edge(9.2f, 8.7f)
            close()
        }
        FolioIcon.Alert -> {
            ring(12f, 12f, 8.6f)
            line(12f, 7.6f, 12f, 12.6f)
            dot(12f, 16.2f, 1.2f)
        }
        FolioIcon.Info -> {
            ring(12f, 12f, 8.6f)
            dot(12f, 7.9f, 1.2f)
            line(12f, 11f, 12f, 16.4f)
        }
        FolioIcon.Mark -> shape(fill = false, width = (.65f * unit).coerceAtLeast(1.5.dp.toPx())) {
            move(12f, 7.7f)
            curve(9.1f, 5f, 5.5f, 4.3f, 1.9f, 5f)
            edge(1.9f, 17.5f)
            curve(5.5f, 16.8f, 9.4f, 17.5f, 12f, 20.2f)
            curve(14.6f, 17.5f, 18.5f, 16.8f, 22.1f, 17.5f)
            edge(22.1f, 5f)
            curve(18.5f, 4.3f, 14.9f, 5f, 12f, 7.7f)
            edge(12f, 20.2f)
        }
    }
}
