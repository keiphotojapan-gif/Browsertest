package com.example.ui.icons

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.motion.SafariPhysics
import com.example.ui.theme.LocalSafariTokens

enum class SafariIconType {
    Back,
    Forward,
    Reload,
    Stop,
    Share,
    Tabs,
    Search,
    Bookmarks,
    BookmarkAdd,
    ReadingList,
    History,
    Reader,
    Lock,
    Shield,
    Plus,
    Close,
    Sliders,
    FindUp,
    FindDown,
    ArrowUp,
    ArrowDown,
    Globe,
    Check,
    Sun,
    Moon,
    Copy,
    Trash,
    Pin,
    Edit,
    Download,
    ExternalLink,
    Home,
    Grid,
    Stack,
    PrivateMode,
    Alert,
    More,
    DockBottom,
    DockTop,
    DockCompact,
    Calendar,
    Keyboard,
}

/**
 * Unified iOS Safari-style vector icon system rendered on a 24x24 viewBox,
 * strokeWidth = 1.75, round caps & joins, with optional subtle specular highlight layer.
 */
@Composable
fun SafariGlyph(
    icon: SafariIconType,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    glassReflection: Boolean = true,
    reflectionColor: Color = Color.White,
) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val scale = minOf(sx, sy)
        val mainStroke = Stroke(
            width = 1.8f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val highlightStroke = Stroke(
            width = 0.68f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )

        withTransform({ scale(scale, scale, pivot = Offset.Zero) }) {
            drawSafariPath(icon, tint, mainStroke)
        }

        if (glassReflection) {
            withTransform({
                translate(left = -0.35f * scale, top = -0.50f * scale)
                scale(scale, scale, pivot = Offset.Zero)
            }) {
                drawSafariHighlight(icon, reflectionColor.copy(alpha = 0.28f), highlightStroke)
            }
        }
    }
}

private fun DrawScope.drawSafariPath(icon: SafariIconType, color: Color, stroke: Stroke) {
    when (icon) {
        SafariIconType.Back -> {
            val p = Path().apply {
                moveTo(15f, 5f)
                lineTo(8f, 12f)
                lineTo(15f, 19f)
            }
            drawPath(p, color = color, style = stroke)
        }
        SafariIconType.Forward -> {
            val p = Path().apply {
                moveTo(9f, 5f)
                lineTo(16f, 12f)
                lineTo(9f, 19f)
            }
            drawPath(p, color = color, style = stroke)
        }
        SafariIconType.Reload -> {
            drawArc(
                color = color,
                startAngle = -55f,
                sweepAngle = 290f,
                useCenter = false,
                topLeft = Offset(4.5f, 4.5f),
                size = Size(15f, 15f),
                style = stroke,
            )
            val arrow = Path().apply {
                moveTo(16.2f, 3.8f)
                lineTo(16.8f, 8.1f)
                lineTo(12.5f, 8.1f)
            }
            drawPath(arrow, color = color, style = stroke)
        }
        SafariIconType.Stop -> {
            drawLine(color, Offset(6.5f, 6.5f), Offset(17.5f, 17.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(17.5f, 6.5f), Offset(6.5f, 17.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.Share -> {
            val box = Path().apply {
                moveTo(8.5f, 10.5f)
                lineTo(6.5f, 10.5f)
                quadraticTo(5f, 10.5f, 5f, 12f)
                lineTo(5f, 18.5f)
                quadraticTo(5f, 20f, 6.5f, 20f)
                lineTo(17.5f, 20f)
                quadraticTo(19f, 20f, 19f, 18.5f)
                lineTo(19f, 12f)
                quadraticTo(19f, 10.5f, 17.5f, 10.5f)
                lineTo(15.5f, 10.5f)
            }
            drawPath(box, color = color, style = stroke)
            val arrow = Path().apply {
                moveTo(12f, 14.5f)
                lineTo(12f, 4.2f)
                moveTo(8.4f, 7.6f)
                lineTo(12f, 4f)
                lineTo(15.6f, 7.6f)
            }
            drawPath(arrow, color = color, style = stroke)
        }
        SafariIconType.Tabs -> {
            val back = Path().apply {
                moveTo(8.5f, 5.8f)
                lineTo(17.6f, 5.8f)
                quadraticTo(19.5f, 5.8f, 19.5f, 7.7f)
                lineTo(19.5f, 15.6f)
            }
            drawPath(back, color = color.copy(alpha = color.alpha * 0.72f), style = stroke)
            drawRoundRect(
                color = color,
                topLeft = Offset(4.5f, 8.8f),
                size = Size(11.8f, 10.8f),
                cornerRadius = CornerRadius(2.8f, 2.8f),
                style = stroke,
            )
        }
        SafariIconType.Search -> {
            drawCircle(
                color = color,
                radius = 6.2f,
                center = Offset(10.6f, 10.6f),
                style = stroke,
            )
            drawLine(
                color = color,
                start = Offset(15.2f, 15.2f),
                end = Offset(19.5f, 19.5f),
                strokeWidth = stroke.width,
                cap = StrokeCap.Round,
            )
        }
        SafariIconType.Bookmarks -> {
            val book = Path().apply {
                moveTo(12f, 6.6f)
                quadraticTo(8.8f, 4.8f, 4.2f, 5.6f)
                lineTo(4.2f, 18.2f)
                quadraticTo(8.8f, 17.5f, 12f, 19.2f)
                quadraticTo(15.2f, 17.5f, 19.8f, 18.2f)
                lineTo(19.8f, 5.6f)
                quadraticTo(15.2f, 4.8f, 12f, 6.6f)
                close()
                moveTo(12f, 6.6f)
                lineTo(12f, 19.2f)
            }
            drawPath(book, color = color, style = stroke)
        }
        SafariIconType.BookmarkAdd -> {
            val ribbon = Path().apply {
                moveTo(6.5f, 4.8f)
                quadraticTo(6.5f, 4f, 7.5f, 4f)
                lineTo(16.5f, 4f)
                quadraticTo(17.5f, 4f, 17.5f, 4.8f)
                lineTo(17.5f, 19.8f)
                lineTo(12f, 16.0f)
                lineTo(6.5f, 19.8f)
                close()
            }
            drawPath(ribbon, color = color, style = stroke)
            drawLine(color, Offset(12f, 7.8f), Offset(12f, 12.6f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(9.6f, 10.2f), Offset(14.4f, 10.2f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.ReadingList -> {
            // Classic Safari eyeglasses reading list glyph
            drawCircle(color, radius = 3.4f, center = Offset(7.2f, 13.8f), style = stroke)
            drawCircle(color, radius = 3.4f, center = Offset(16.8f, 13.8f), style = stroke)
            val bridge = Path().apply {
                moveTo(10.6f, 13.2f)
                quadraticTo(12f, 11.4f, 13.4f, 13.2f)
                moveTo(3.8f, 13.2f)
                lineTo(5.8f, 7.2f)
                quadraticTo(6.2f, 6.2f, 7.4f, 6.2f)
                moveTo(20.2f, 13.2f)
                lineTo(18.2f, 7.2f)
                quadraticTo(17.8f, 6.2f, 16.6f, 6.2f)
            }
            drawPath(bridge, color = color, style = stroke)
        }
        SafariIconType.History -> {
            drawCircle(color, radius = 8.0f, center = Offset(12f, 12f), style = stroke)
            val hand = Path().apply {
                moveTo(12f, 7.4f)
                lineTo(12f, 12.2f)
                lineTo(15.4f, 14.2f)
            }
            drawPath(hand, color = color, style = stroke)
        }
        SafariIconType.Reader -> {
            drawLine(color, Offset(4.5f, 6.5f), Offset(19.5f, 6.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(4.5f, 10.5f), Offset(16.5f, 10.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(4.5f, 14.5f), Offset(19.5f, 14.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(4.5f, 18.5f), Offset(13.0f, 18.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.Lock -> {
            drawRoundRect(
                color = color,
                topLeft = Offset(6.2f, 10.8f),
                size = Size(11.6f, 8.8f),
                cornerRadius = CornerRadius(2.2f, 2.2f),
                style = stroke,
            )
            val shackle = Path().apply {
                moveTo(8.5f, 10.8f)
                lineTo(8.5f, 7.8f)
                quadraticTo(8.5f, 4.6f, 12f, 4.6f)
                quadraticTo(15.5f, 4.6f, 15.5f, 7.8f)
                lineTo(15.5f, 10.8f)
            }
            drawPath(shackle, color = color, style = stroke)
        }
        SafariIconType.Shield -> {
            val shield = Path().apply {
                moveTo(12f, 3.8f)
                lineTo(19f, 6.6f)
                lineTo(19f, 11.6f)
                cubicTo(19f, 16.0f, 16.0f, 18.9f, 12f, 20.4f)
                cubicTo(8.0f, 18.9f, 5f, 16.0f, 5f, 11.6f)
                lineTo(5f, 6.6f)
                close()
            }
            drawPath(shield, color = color, style = stroke)
            val check = Path().apply {
                moveTo(9.0f, 12.1f)
                lineTo(11.2f, 14.3f)
                lineTo(15.2f, 9.8f)
            }
            drawPath(check, color = color, style = stroke)
        }
        SafariIconType.Plus -> {
            drawLine(color, Offset(12f, 5.2f), Offset(12f, 18.8f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(5.2f, 12f), Offset(18.8f, 12f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.Close -> {
            drawLine(color, Offset(7f, 7f), Offset(17f, 17f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(17f, 7f), Offset(7f, 17f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.Sliders -> {
            drawLine(color, Offset(4.5f, 7.5f), Offset(19.5f, 7.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(4.5f, 12f), Offset(19.5f, 12f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(4.5f, 16.5f), Offset(19.5f, 16.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawCircle(color, radius = 2.1f, center = Offset(9f, 7.5f))
            drawCircle(color, radius = 2.1f, center = Offset(15.5f, 12f))
            drawCircle(color, radius = 2.1f, center = Offset(10.5f, 16.5f))
        }
        SafariIconType.FindUp -> {
            val p = Path().apply {
                moveTo(6.5f, 14.5f)
                lineTo(12f, 9f)
                lineTo(17.5f, 14.5f)
            }
            drawPath(p, color = color, style = stroke)
        }
        SafariIconType.FindDown -> {
            val p = Path().apply {
                moveTo(6.5f, 9.5f)
                lineTo(12f, 15f)
                lineTo(17.5f, 9.5f)
            }
            drawPath(p, color = color, style = stroke)
        }
        SafariIconType.ArrowUp -> {
            drawLine(color, Offset(12f, 18.5f), Offset(12f, 5.8f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            val p = Path().apply {
                moveTo(7.5f, 10.2f)
                lineTo(12f, 5.6f)
                lineTo(16.5f, 10.2f)
            }
            drawPath(p, color = color, style = stroke)
        }
        SafariIconType.ArrowDown -> {
            drawLine(color, Offset(12f, 5.5f), Offset(12f, 18.2f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            val p = Path().apply {
                moveTo(7.5f, 13.8f)
                lineTo(12f, 18.4f)
                lineTo(16.5f, 13.8f)
            }
            drawPath(p, color = color, style = stroke)
        }
        SafariIconType.Globe -> {
            drawCircle(color, radius = 8f, center = Offset(12f, 12f), style = stroke)
            drawLine(color, Offset(4.2f, 12f), Offset(19.8f, 12f), strokeWidth = stroke.width * 0.85f)
            drawOval(color, topLeft = Offset(8.5f, 4f), size = Size(7f, 16f), style = stroke)
        }
        SafariIconType.Check -> {
            val p = Path().apply {
                moveTo(5.5f, 12.6f)
                lineTo(10f, 17f)
                lineTo(18.6f, 7.4f)
            }
            drawPath(p, color = color, style = stroke)
        }
        SafariIconType.Sun -> {
            drawCircle(color, radius = 4.2f, center = Offset(12f, 12f), style = stroke)
            drawLine(color, Offset(12f, 3.6f), Offset(12f, 5.4f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(12f, 18.6f), Offset(12f, 20.4f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(3.6f, 12f), Offset(5.4f, 12f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(18.6f, 12f), Offset(20.4f, 12f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.Moon -> {
            val moon = Path().apply {
                moveTo(19f, 14.2f)
                cubicTo(15.2f, 15.8f, 10.6f, 13.8f, 9.6f, 9.6f)
                cubicTo(9.1f, 7.6f, 9.8f, 5.6f, 11.2f, 4.2f)
                cubicTo(6.8f, 4.7f, 3.8f, 8.7f, 4.4f, 13.2f)
                cubicTo(5.0f, 17.6f, 9.1f, 20.6f, 13.5f, 19.9f)
                cubicTo(16.0f, 19.5f, 18.1f, 17.6f, 19f, 14.2f)
                close()
            }
            drawPath(moon, color = color, style = stroke)
        }
        SafariIconType.Copy -> {
            drawRoundRect(
                color = color,
                topLeft = Offset(8.6f, 8.6f),
                size = Size(10.6f, 10.6f),
                cornerRadius = CornerRadius(2.2f, 2.2f),
                style = stroke,
            )
            val back = Path().apply {
                moveTo(15.2f, 8.6f)
                lineTo(15.2f, 6.4f)
                quadraticTo(15.2f, 4.8f, 13.6f, 4.8f)
                lineTo(6.4f, 4.8f)
                quadraticTo(4.8f, 4.8f, 4.8f, 6.4f)
                lineTo(4.8f, 13.6f)
                quadraticTo(4.8f, 15.2f, 6.4f, 15.2f)
                lineTo(8.6f, 15.2f)
            }
            drawPath(back, color = color.copy(alpha = color.alpha * 0.72f), style = stroke)
        }
        SafariIconType.Trash -> {
            drawLine(color, Offset(5f, 7f), Offset(19f, 7f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            val body = Path().apply {
                moveTo(7.2f, 7f)
                lineTo(8.2f, 18.6f)
                quadraticTo(8.3f, 19.8f, 9.6f, 19.8f)
                lineTo(14.4f, 19.8f)
                quadraticTo(15.7f, 19.8f, 15.8f, 18.6f)
                lineTo(16.8f, 7f)
            }
            drawPath(body, color = color, style = stroke)
            val handle = Path().apply {
                moveTo(9.8f, 7f)
                lineTo(9.8f, 5f)
                lineTo(14.2f, 5f)
                lineTo(14.2f, 7f)
            }
            drawPath(handle, color = color, style = stroke)
        }
        SafariIconType.Pin -> {
            val pin = Path().apply {
                moveTo(9.2f, 4.6f)
                lineTo(14.8f, 4.6f)
                lineTo(14.2f, 9.6f)
                lineTo(17.2f, 12.6f)
                lineTo(17.2f, 14.0f)
                lineTo(6.8f, 14.0f)
                lineTo(6.8f, 12.6f)
                lineTo(9.8f, 9.6f)
                close()
            }
            drawPath(pin, color = color, style = stroke)
            drawLine(color, Offset(12f, 14.0f), Offset(12f, 20.0f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.Edit -> {
            val pencil = Path().apply {
                moveTo(15.6f, 4.8f)
                lineTo(19.2f, 8.4f)
                lineTo(9.4f, 18.2f)
                lineTo(5.0f, 19.0f)
                lineTo(5.8f, 14.6f)
                close()
            }
            drawPath(pencil, color = color, style = stroke)
            drawLine(color, Offset(13.6f, 6.8f), Offset(17.2f, 10.4f), strokeWidth = stroke.width * 0.85f)
        }
        SafariIconType.Download -> {
            drawLine(color, Offset(12f, 4.4f), Offset(12f, 14.6f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            val arrow = Path().apply {
                moveTo(8.2f, 11.2f)
                lineTo(12f, 15.0f)
                lineTo(15.8f, 11.2f)
            }
            drawPath(arrow, color = color, style = stroke)
            val tray = Path().apply {
                moveTo(5f, 15.2f)
                lineTo(5f, 18.0f)
                quadraticTo(5f, 19.6f, 6.6f, 19.6f)
                lineTo(17.4f, 19.6f)
                quadraticTo(19f, 19.6f, 19f, 18.0f)
                lineTo(19f, 15.2f)
            }
            drawPath(tray, color = color, style = stroke)
        }
        SafariIconType.ExternalLink -> {
            val box = Path().apply {
                moveTo(11.4f, 6.0f)
                lineTo(6.6f, 6.0f)
                quadraticTo(5.0f, 6.0f, 5.0f, 7.6f)
                lineTo(5.0f, 17.4f)
                quadraticTo(5.0f, 19.0f, 6.6f, 19.0f)
                lineTo(16.4f, 19.0f)
                quadraticTo(18.0f, 19.0f, 18.0f, 17.4f)
                lineTo(18.0f, 12.6f)
            }
            drawPath(box, color = color, style = stroke)
            drawLine(color, Offset(10.8f, 13.2f), Offset(19.2f, 4.8f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            val corner = Path().apply {
                moveTo(13.8f, 4.8f)
                lineTo(19.2f, 4.8f)
                lineTo(19.2f, 10.2f)
            }
            drawPath(corner, color = color, style = stroke)
        }
        SafariIconType.Home -> {
            val roof = Path().apply {
                moveTo(4.4f, 11.4f)
                lineTo(12f, 4.8f)
                lineTo(19.6f, 11.4f)
            }
            drawPath(roof, color = color, style = stroke)
            val walls = Path().apply {
                moveTo(6.4f, 10.6f)
                lineTo(6.4f, 18.4f)
                quadraticTo(6.4f, 19.6f, 7.6f, 19.6f)
                lineTo(16.4f, 19.6f)
                quadraticTo(17.6f, 19.6f, 17.6f, 18.4f)
                lineTo(17.6f, 10.6f)
            }
            drawPath(walls, color = color, style = stroke)
        }
        SafariIconType.Grid -> {
            drawRoundRect(color, topLeft = Offset(4.8f, 4.8f), size = Size(6.0f, 6.0f), cornerRadius = CornerRadius(1.6f, 1.6f), style = stroke)
            drawRoundRect(color, topLeft = Offset(13.2f, 4.8f), size = Size(6.0f, 6.0f), cornerRadius = CornerRadius(1.6f, 1.6f), style = stroke)
            drawRoundRect(color, topLeft = Offset(4.8f, 13.2f), size = Size(6.0f, 6.0f), cornerRadius = CornerRadius(1.6f, 1.6f), style = stroke)
            drawRoundRect(color, topLeft = Offset(13.2f, 13.2f), size = Size(6.0f, 6.0f), cornerRadius = CornerRadius(1.6f, 1.6f), style = stroke)
        }
        SafariIconType.Stack -> {
            drawRoundRect(color, topLeft = Offset(5.2f, 11.2f), size = Size(13.6f, 8.2f), cornerRadius = CornerRadius(2.0f, 2.0f), style = stroke)
            val mid = Path().apply {
                moveTo(6.8f, 8.2f)
                lineTo(17.2f, 8.2f)
                moveTo(8.8f, 5.2f)
                lineTo(15.2f, 5.2f)
            }
            drawPath(mid, color = color.copy(alpha = color.alpha * 0.78f), style = stroke)
        }
        SafariIconType.PrivateMode -> {
            val brim = Path().apply {
                moveTo(3.8f, 12.2f)
                lineTo(20.2f, 12.2f)
            }
            drawPath(brim, color = color, style = stroke)
            val hat = Path().apply {
                moveTo(6.4f, 12.2f)
                lineTo(8.2f, 6.0f)
                quadraticTo(12f, 4.8f, 15.8f, 6.0f)
                lineTo(17.6f, 12.2f)
            }
            drawPath(hat, color = color, style = stroke)
            drawCircle(color, radius = 2.6f, center = Offset(8.6f, 16.8f), style = stroke)
            drawCircle(color, radius = 2.6f, center = Offset(15.4f, 16.8f), style = stroke)
            drawLine(color, Offset(11.2f, 16.4f), Offset(12.8f, 16.4f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.Alert -> {
            val tri = Path().apply {
                moveTo(12f, 4.2f)
                lineTo(20.0f, 18.6f)
                lineTo(4.0f, 18.6f)
                close()
            }
            drawPath(tri, color = color, style = stroke)
            drawLine(color, Offset(12f, 9.8f), Offset(12f, 14.0f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawCircle(color, radius = 0.9f, center = Offset(12f, 16.2f))
        }
        SafariIconType.More -> {
            drawCircle(color, radius = 1.6f, center = Offset(6.0f, 12.0f))
            drawCircle(color, radius = 1.6f, center = Offset(12.0f, 12.0f))
            drawCircle(color, radius = 1.6f, center = Offset(18.0f, 12.0f))
        }
        SafariIconType.DockBottom -> {
            drawRoundRect(color, topLeft = Offset(4.5f, 4.5f), size = Size(15f, 15f), cornerRadius = CornerRadius(3.0f, 3.0f), style = stroke)
            drawRoundRect(color, topLeft = Offset(7.0f, 14.0f), size = Size(10f, 3.0f), cornerRadius = CornerRadius(1.5f, 1.5f), style = stroke)
        }
        SafariIconType.DockTop -> {
            drawRoundRect(color, topLeft = Offset(4.5f, 4.5f), size = Size(15f, 15f), cornerRadius = CornerRadius(3.0f, 3.0f), style = stroke)
            drawRoundRect(color, topLeft = Offset(7.0f, 7.0f), size = Size(10f, 3.0f), cornerRadius = CornerRadius(1.5f, 1.5f), style = stroke)
        }
        SafariIconType.DockCompact -> {
            drawRoundRect(color, topLeft = Offset(4.5f, 4.5f), size = Size(15f, 15f), cornerRadius = CornerRadius(3.0f, 3.0f), style = stroke)
            drawLine(color, Offset(7.2f, 15.8f), Offset(16.8f, 15.8f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.Calendar -> {
            drawRoundRect(color, topLeft = Offset(4.5f, 6.2f), size = Size(15f, 13.5f), cornerRadius = CornerRadius(2.4f, 2.4f), style = stroke)
            drawLine(color, Offset(4.5f, 10.6f), Offset(19.5f, 10.6f), strokeWidth = stroke.width * 0.9f)
            drawLine(color, Offset(8.5f, 4.2f), Offset(8.5f, 7.2f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(color, Offset(15.5f, 4.2f), Offset(15.5f, 7.2f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawCircle(color, radius = 1.1f, center = Offset(9.2f, 14.4f))
            drawCircle(color, radius = 1.1f, center = Offset(14.8f, 14.4f))
        }
        SafariIconType.Keyboard -> {
            drawRoundRect(color, topLeft = Offset(3.5f, 6.5f), size = Size(17f, 11f), cornerRadius = CornerRadius(2.2f, 2.2f), style = stroke)
            drawCircle(color, radius = 0.85f, center = Offset(7.2f, 10.2f))
            drawCircle(color, radius = 0.85f, center = Offset(10.4f, 10.2f))
            drawCircle(color, radius = 0.85f, center = Offset(13.6f, 10.2f))
            drawCircle(color, radius = 0.85f, center = Offset(16.8f, 10.2f))
            drawLine(color, Offset(7.8f, 14.2f), Offset(16.2f, 14.2f), strokeWidth = stroke.width * 0.9f, cap = StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawSafariHighlight(icon: SafariIconType, color: Color, stroke: Stroke) {
    when (icon) {
        SafariIconType.Back -> {
            val p = Path().apply {
                moveTo(15f, 5f)
                lineTo(8f, 12f)
            }
            drawPath(p, color = color, style = stroke)
        }
        SafariIconType.Forward -> {
            val p = Path().apply {
                moveTo(9f, 5f)
                lineTo(16f, 12f)
            }
            drawPath(p, color = color, style = stroke)
        }
        SafariIconType.Reload -> {
            drawArc(
                color = color,
                startAngle = -140f,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(4.5f, 4.5f),
                size = Size(15f, 15f),
                style = stroke,
            )
        }
        SafariIconType.Share -> {
            val p = Path().apply {
                moveTo(8.4f, 7.6f)
                lineTo(12f, 4f)
                lineTo(15.6f, 7.6f)
            }
            drawPath(p, color = color, style = stroke)
        }
        SafariIconType.Tabs -> {
            drawLine(color, Offset(5.8f, 8.8f), Offset(14.5f, 8.8f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.Search -> {
            drawArc(
                color = color,
                startAngle = -160f,
                sweepAngle = 100f,
                useCenter = false,
                topLeft = Offset(4.4f, 4.4f),
                size = Size(12.4f, 12.4f),
                style = stroke,
            )
        }
        SafariIconType.Bookmarks -> {
            drawLine(color, Offset(5.2f, 5.8f), Offset(11.6f, 6.6f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.Shield -> {
            drawLine(color, Offset(7.2f, 6.0f), Offset(12f, 4.1f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        SafariIconType.Reader -> {
            drawLine(color, Offset(4.5f, 6.5f), Offset(17.5f, 6.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        else -> Unit
    }
}

/**
 * Tactile Safari button enforcing 48.dp minimum touch target and whileTap spring rebound.
 */
@Composable
fun SpringGlassIconButton(
    icon: SafariIconType,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
    iconSize: Dp = 21.dp,
    stiffnessScale: Float = 1f,
    reducedMotion: Boolean = false,
) {
    val tokens = LocalSafariTokens.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.91f else 1f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TapRebound, stiffnessScale, reducedMotion),
        label = "tap_scale_$testTag",
    )

    val highlightAlpha by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.12f else 0f,
        animationSpec = SafariPhysics.floatSpec(SafariPhysics.TapRebound, stiffnessScale, reducedMotion),
        label = "touch_highlight_$testTag",
    )
    val effectiveTint = (tint ?: tokens.inkPrimary).let {
        if (enabled) it else it.copy(alpha = 0.30f)
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
            .clip(CircleShape)
            .background(effectiveTint.copy(alpha = highlightAlpha.coerceIn(0f, 0.14f)))
            .testTag(testTag)
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .graphicsLayer {
                scaleX = scale.coerceIn(0.88f, 1.06f)
                scaleY = scaleX
            },
        contentAlignment = Alignment.Center,
    ) {
        SafariGlyph(
            icon = icon,
            tint = effectiveTint,
            size = iconSize,
            glassReflection = false,
            reflectionColor = Color.White,
        )
    }
}
