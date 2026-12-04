package com.hush.whitenoise

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val Night = Color(0xFF07080A)
internal val Panel = Color(0xFF15181D)
internal val Raised = Color(0xFF1D2127)
internal val TextPrimary = Color(0xFFEFEBE3)
internal val TextSecondary = Color(0xFF9B9CA3)
internal val TextDim = Color(0xFF85878F)
internal val Amber = Color(0xFFEBC292)
internal val AmberDeep = Color(0xFFD19A5C)
internal val Clay = Color(0xFFC97A66)
internal val Border = Color.White.copy(alpha = 0.085f)

@Composable
internal fun HushTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Amber, onPrimary = Night, background = Night, onBackground = TextPrimary,
        surface = Panel, onSurface = TextPrimary, surfaceVariant = Raised, onSurfaceVariant = TextSecondary,
        outline = Border, error = Clay,
    ),
    content = content,
)

private val paths = mapOf(
    "rain" to "M4 14a4 4 0 0 1 1-8 6 6 0 0 1 11-1 4.5 4.5 0 0 1 1.5 9H4 M8 17l-1 3 M12 17l-1 3 M16 17l-1 3",
    "noise" to "M3 12h2l2-5 3 11 3-13 3 12 2-5h3",
    "wave" to "M2 10c3 0 3-3 5-3s3 3 5 3 3-3 5-3 3 3 5 3 M2 16c3 0 3-3 5-3s3 3 5 3 3-3 5-3 3 3 5 3",
    "fan" to "M3 8h12a2 2 0 1 0-2-2 M3 12h16a2 2 0 1 1 0 4h-2 M3 16h7a2 2 0 1 1-2 2",
    "file" to "M6 3h8l4 4v14H6Z M14 3v5h4 M9 13h6 M9 17h4",
    "video" to "M4 5h16v14H4Z M8 5v14 M16 5v14 M4 10h4 M4 14h4 M16 10h4 M16 14h4",
    "settings" to "M3 6h8 M14 6h7 M3 12h2 M8 12h13 M3 18h12 M18 18h3 M11 4v4 M5 10v4 M15 16v4",
    "add" to "M12 5v14 M5 12h14",
    "chevron" to "M6 9l6 6 6-6",
    "right" to "M9 6l6 6-6 6",
    "back" to "M14 6l-6 6 6 6",
    "close" to "M6 6l12 12 M18 6L6 18",
    "trash" to "M4 7h16 M9 7V4h6v3 M6 7l1 13h10l1-13 M10 11v5 M14 11v5",
    "timer" to "M12 6a8 8 0 1 0 0 16 8 8 0 0 0 0-16 M9 2h6 M12 10v4l3 2 M18 6l2-2",
    "fade" to "M3 6c5 0 6 3 9 6s6 5 9 5 M3 20h18",
    "play" to "M8 5l12 7-12 7Z",
    "pause" to "M8 6v12 M16 6v12",
    "previous" to "M6 6v12 M18 6l-9 6 9 6Z",
    "next" to "M18 6v12 M6 6l9 6-9 6Z",
    "grip" to "M9 6h.1 M15 6h.1 M9 12h.1 M15 12h.1 M9 18h.1 M15 18h.1",
    "moon" to "M20 15A8 8 0 1 1 9 4a8 8 0 0 0 11 11Z",
    "storage" to "M4 5h16v14H4Z M4 14h16 M7 17h1 M11 17h1",
)

@Composable
internal fun Glyph(name: String, tint: Color = TextSecondary, size: Dp = 21.dp) {
    val path = remember(name) { PathParser().parsePathString(paths[name] ?: paths.getValue("file")).toPath() }
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24, this.size.height / 24, pivot = Offset.Zero) {
            drawPath(path, tint, style = Stroke(if (name == "grip") 2.3f else 1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
