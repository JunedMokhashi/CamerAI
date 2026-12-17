package com.kingjinsight.camerai

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Snowy frosted-glass palette. Every surface colour is opaque; only shadows are translucent. */
object Snow {
    val White = Color(0xFFFFFFFF)
    val Ice = Color(0xFFF4F8FD)
    val PaleBlue = Color(0xFFDDE8F6)
    val SoftGrey = Color(0xFFC3CEDD)
    val Ink = Color(0xFF22304A)
    val Accent = Color(0xFF2F7DF4)
    val AccentLight = Color(0xFF6BA6FF)
    val AccentDeep = Color(0xFF1F63CC)
    val Shade = Color(0xFF34507A)

    /** Screen background. The end colours match the system bar colours in themes.xml. */
    val Backdrop = Brush.verticalGradient(listOf(Ice, PaleBlue))

    /** Surface fills, listed top to bottom: soft highlight, body, lower edge. */
    val Frost = listOf(White, Ice, PaleBlue)
    val Well = listOf(SoftGrey, PaleBlue, Ice)
    val Blue = listOf(AccentLight, Accent, AccentDeep)
}

/** A raised, opaque surface: two stacked shadows, a top highlight and a thin inner rim. */
fun Modifier.snowSurface(
    shape: Shape,
    elevation: Dp = 6.dp,
    colors: List<Color> = Snow.Frost,
): Modifier = this
    // Wide, faint ambient shadow.
    .shadow(
        elevation = elevation,
        shape = shape,
        clip = false,
        ambientColor = Snow.Shade.copy(alpha = 0.5f),
        spotColor = Snow.Shade.copy(alpha = 0.5f),
    )
    // Tight contact shadow.
    .shadow(
        elevation = elevation / 3,
        shape = shape,
        clip = false,
        ambientColor = Snow.Shade,
        spotColor = Snow.Shade,
    )
    .clip(shape)
    .background(Brush.verticalGradient(0f to colors.first(), 0.45f to colors[1], 1f to colors.last()))
    .border(1.dp, Brush.verticalGradient(listOf(Snow.White, colors.last(), Snow.SoftGrey)), shape)

/** Brushes for the glass look, built once. */
private object Glass {
    /** Over the plain background. */
    val Fill = Brush.verticalGradient(
        0f to Snow.White.copy(alpha = 0.72f),
        0.5f to Snow.White.copy(alpha = 0.55f),
        1f to Snow.Ice.copy(alpha = 0.64f),
    )

    /** Over the live camera: stronger, so dark text stays legible on dark scenes. */
    val CameraFill = Brush.verticalGradient(
        0f to Snow.White.copy(alpha = 0.86f),
        0.5f to Snow.Ice.copy(alpha = 0.74f),
        1f to Snow.PaleBlue.copy(alpha = 0.78f),
    )
    val Accent = Brush.verticalGradient(Snow.Blue)
    val Highlight = Brush.verticalGradient(
        0f to Snow.White.copy(alpha = 0.45f),
        0.4f to Snow.White.copy(alpha = 0f),
    )

    /** Bright at the top left, faint at the bottom right. */
    val Rim = Brush.linearGradient(
        listOf(Snow.White, Snow.White.copy(alpha = 0.55f), Snow.White.copy(alpha = 0.2f)),
    )
}

/**
 * Simulated frosted glass: a translucent fill, a top highlight, a rim and a soft blue shadow.
 * Nothing is blurred behind it. [shape] must be a rounded rectangle or circle.
 */
fun Modifier.glassSurface(
    shape: Shape,
    overCamera: Boolean = false,
    accent: Boolean = false,
    shadow: Dp = 8.dp,
): Modifier = this
    .drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val radius = (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
        val inside = Path().apply { addOutline(outline) }
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            setShadowLayer(shadow.toPx(), 0f, shadow.toPx() / 3, Snow.Shade.copy(alpha = 0.3f).toArgb())
        }
        onDrawBehind {
            // Only the shadow outside the shape is kept; an elevation shadow would show through the glass.
            clipPath(inside, ClipOp.Difference) {
                drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, radius, radius, paint) }
            }
        }
    }
    .clip(shape)
    .background(if (accent) Glass.Accent else if (overCamera) Glass.CameraFill else Glass.Fill)
    .background(Glass.Highlight)
    .border(1.dp, Glass.Rim, shape)

/** Soft pastel blobs for the glass to sit on. [centerY] is their height as a fraction of the area. */
fun Modifier.glassBackdrop(centerY: Float): Modifier = drawWithCache {
    fun blob(color: Color, x: Float, y: Float, radius: Float) = Brush.radialGradient(
        listOf(color, color.copy(alpha = 0f)),
        center = Offset(size.width * x, size.height * y),
        radius = size.width * radius,
    )
    val blobs = listOf(
        blob(Color(0xB3BFE3FF), 0.1f, centerY - 0.02f, 0.65f),
        blob(Color(0x99D9CCFF), 0.9f, centerY, 0.6f),
        blob(Color(0xCCFFFFFF), 0.5f, centerY + 0.05f, 0.45f),
    )
    onDrawBehind { blobs.forEach { drawRect(it) } }
}

/**
 * Tap handling with a press-down scale and haptic feedback. Put it before [snowSurface] in the
 * chain, so the shadows shrink together with the control.
 */
fun Modifier.pressable(
    enabled: Boolean = true,
    role: Role = Role.Button,
    onClick: () -> Unit,
): Modifier = tappable(0.92f, null, enabled, role, onClick)

/** [pressable] for glass: a gentler dip and a slight brightening of [shape]. Put it before [glassSurface]. */
fun Modifier.glassPressable(
    shape: Shape,
    role: Role = Role.Button,
    onClick: () -> Unit,
): Modifier = tappable(0.96f, shape, true, role, onClick)

private fun Modifier.tappable(
    pressedScale: Float,
    liftShape: Shape?,
    enabled: Boolean,
    role: Role,
    onClick: () -> Unit,
): Modifier = composed {
    val view = LocalView.current
    val interactions = remember { MutableInteractionSource() }
    val scale = remember { Animatable(1f) }

    // Handled one at a time, so even a very quick tap dips before it springs back.
    LaunchedEffect(interactions) {
        interactions.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> scale.animateTo(pressedScale, tween(70))
                is PressInteraction.Release, is PressInteraction.Cancel ->
                    scale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
            }
        }
    }

    graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }.drawWithContent {
        drawContent()
        if (liftShape != null) {
            // Read in the draw phase, so pressing does not recompose.
            val pressed = ((1f - scale.value) / (1f - pressedScale)).coerceIn(0f, 1f)
            if (pressed > 0f) {
                drawOutline(liftShape.createOutline(size, layoutDirection, this), Color.White.copy(alpha = 0.2f * pressed))
            }
        }
    }.clickable(
        interactionSource = interactions,
        indication = null,
        enabled = enabled,
        role = role,
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            onClick()
        },
    )
}

/** Rounded gear for the settings button. */
@Composable
fun SettingsIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val c = Offset(s / 2, s / 2)
        // Eight stubby teeth around a ring, one every 45 degrees.
        for (i in 0 until 8) {
            val angle = i * PI.toFloat() / 4
            val dir = Offset(cos(angle), sin(angle))
            drawLine(color, c + dir * (s * 0.32f), c + dir * (s * 0.41f), s * 0.15f, cap = StrokeCap.Round)
        }
        drawCircle(color, s * 0.27f, c, style = Stroke(s * 0.11f))
        drawCircle(color, s * 0.08f, c)
    }
}

/** Crossed circle for turning the AI guidance off. */
@Composable
fun CrossedCircleIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        drawCircle(color, s * 0.38f, Offset(s / 2, s / 2), style = Stroke(s * 0.11f))
        drawLine(color, Offset(s * 0.23f, s * 0.23f), Offset(s * 0.77f, s * 0.77f), s * 0.11f, cap = StrokeCap.Round)
    }
}

/** Magic wand with sparkles for auto zoom. */
@Composable
fun WandIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        drawLine(color, Offset(s * 0.16f, s * 0.84f), Offset(s * 0.60f, s * 0.40f), s * 0.13f, cap = StrokeCap.Round)
        fun sparkle(x: Float, y: Float, r: Float) {
            drawLine(color, Offset(s * (x - r), s * y), Offset(s * (x + r), s * y), s * 0.08f, cap = StrokeCap.Round)
            drawLine(color, Offset(s * x, s * (y - r)), Offset(s * x, s * (y + r)), s * 0.08f, cap = StrokeCap.Round)
        }
        sparkle(0.74f, 0.24f, 0.15f)
        sparkle(0.34f, 0.22f, 0.08f)
        sparkle(0.80f, 0.66f, 0.08f)
    }
}

/** Rounded square or 3:4 portrait frame. */
@Composable
fun AspectIcon(square: Boolean, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val w = s * if (square) 0.76f else 0.63f
        val h = s * if (square) 0.76f else 0.84f
        drawRoundRect(
            color,
            topLeft = Offset((s - w) / 2, (s - h) / 2),
            size = Size(w, h),
            cornerRadius = CornerRadius(s * 0.18f),
            style = Stroke(s * 0.11f),
        )
    }
}

/** Circular arrow for the reframe chip. */
@Composable
fun ReframeIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val line = Stroke(s * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            color, -30f, 300f, false,
            topLeft = Offset(s * 0.14f, s * 0.14f),
            size = Size(s * 0.72f, s * 0.72f),
            style = line,
        )
        // Arrow head at the end of the arc (270 degrees, the top of the circle).
        val head = Path().apply {
            moveTo(s * 0.38f, 0f)
            lineTo(s * 0.54f, s * 0.14f)
            lineTo(s * 0.38f, s * 0.30f)
        }
        drawPath(head, color, style = line)
    }
}

/** Placeholder picture for the thumbnail before the first photo. */
@Composable
fun PhotoIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val line = Stroke(s * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color,
            topLeft = Offset(s * 0.08f, s * 0.14f),
            size = Size(s * 0.84f, s * 0.72f),
            cornerRadius = CornerRadius(s * 0.2f),
            style = line,
        )
        drawCircle(color, s * 0.08f, Offset(s * 0.34f, s * 0.38f))
        val hills = Path().apply {
            moveTo(s * 0.20f, s * 0.72f)
            lineTo(s * 0.42f, s * 0.54f)
            lineTo(s * 0.54f, s * 0.64f)
            lineTo(s * 0.68f, s * 0.48f)
            lineTo(s * 0.82f, s * 0.66f)
        }
        drawPath(hills, color, style = line)
    }
}

/** Rounded camera for the permission screen. */
@Composable
fun CameraIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val line = Stroke(s * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color,
            topLeft = Offset(s * 0.06f, s * 0.26f),
            size = Size(s * 0.88f, s * 0.60f),
            cornerRadius = CornerRadius(s * 0.18f),
            style = line,
        )
        val hump = Path().apply {
            moveTo(s * 0.32f, s * 0.26f)
            lineTo(s * 0.40f, s * 0.14f)
            lineTo(s * 0.60f, s * 0.14f)
            lineTo(s * 0.68f, s * 0.26f)
        }
        drawPath(hump, color, style = line)
        drawCircle(color, s * 0.16f, Offset(s * 0.5f, s * 0.56f), style = line)
    }
}

/** Three joined dots for sharing. */
@Composable
fun ShareIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val left = Offset(s * 0.24f, s * 0.50f)
        val top = Offset(s * 0.74f, s * 0.20f)
        val bottom = Offset(s * 0.74f, s * 0.80f)
        drawLine(color, left, top, s * 0.09f, cap = StrokeCap.Round)
        drawLine(color, left, bottom, s * 0.09f, cap = StrokeCap.Round)
        for (dot in listOf(left, top, bottom)) drawCircle(color, s * 0.14f, dot)
    }
}

/** Rounded bin for deleting. */
@Composable
fun TrashIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val line = Stroke(s * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(color, Offset(s * 0.14f, s * 0.25f), Offset(s * 0.86f, s * 0.25f), s * 0.09f, cap = StrokeCap.Round)
        drawLine(color, Offset(s * 0.40f, s * 0.11f), Offset(s * 0.60f, s * 0.11f), s * 0.09f, cap = StrokeCap.Round)
        val bin = Path().apply {
            moveTo(s * 0.24f, s * 0.25f)
            lineTo(s * 0.30f, s * 0.88f)
            lineTo(s * 0.70f, s * 0.88f)
            lineTo(s * 0.76f, s * 0.25f)
        }
        drawPath(bin, color, style = line)
    }
}

/** Circled "i" for photo details. */
@Composable
fun InfoIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        drawCircle(color, s * 0.40f, Offset(s / 2, s / 2), style = Stroke(s * 0.09f))
        drawLine(color, Offset(s * 0.5f, s * 0.46f), Offset(s * 0.5f, s * 0.70f), s * 0.11f, cap = StrokeCap.Round)
        drawCircle(color, s * 0.065f, Offset(s * 0.5f, s * 0.31f))
    }
}

/** Arrow leaving a box, for opening in another app. */
@Composable
fun OpenIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val line = Stroke(s * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val box = Path().apply {
            moveTo(s * 0.40f, s * 0.20f)
            lineTo(s * 0.14f, s * 0.20f)
            lineTo(s * 0.14f, s * 0.86f)
            lineTo(s * 0.80f, s * 0.86f)
            lineTo(s * 0.80f, s * 0.60f)
        }
        drawPath(box, color, style = line)
        val arrow = Path().apply {
            moveTo(s * 0.58f, s * 0.14f)
            lineTo(s * 0.86f, s * 0.14f)
            lineTo(s * 0.86f, s * 0.42f)
            moveTo(s * 0.86f, s * 0.14f)
            lineTo(s * 0.46f, s * 0.54f)
        }
        drawPath(arrow, color, style = line)
    }
}
