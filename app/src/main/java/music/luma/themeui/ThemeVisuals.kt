package music.luma.themeui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import music.luma.Art
import music.luma.Song

/** Read the state only inside Canvas/graphicsLayer so frames don't recompose the player. */
@Composable
private fun rememberMotionClock(running: Boolean, speed: Float, initial: Float = 0f): FloatState {
    val phase = remember { mutableFloatStateOf(initial) }
    val safeSpeed = speed.coerceIn(0.5f, 2f)
    LaunchedEffect(running, safeSpeed) {
        if (!running) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    phase.floatValue += dt * safeSpeed
                }
                last = now
            }
        }
    }
    return phase
}

fun Modifier.themeGlass(
    bg: Backdrop?,
    controlId: String,
    colors: ResolvedColors,
    shape: Shape = CircleShape,
    strong: Boolean = false
): Modifier {
    val tint = when (controlId) {
        "aurora" -> if (colors.isDark) {
            lerp(colors.surface, colors.background, 0.34f).copy(alpha = if (strong) 0.80f else 0.56f)
        } else {
            lerp(Color.White, colors.accent, 0.14f).copy(alpha = if (strong) 0.88f else 0.72f)
        }
        "vinyl" -> if (colors.isDark) {
            lerp(colors.surface, Color(0xff140f0c), 0.30f).copy(alpha = if (strong) 0.86f else 0.68f)
        } else {
            lerp(colors.surface, Color(0xfffff8eb), 0.45f).copy(alpha = if (strong) 0.90f else 0.76f)
        }
        else -> if (colors.isDark) {
            lerp(colors.surface, colors.background, 0.28f).copy(alpha = if (strong) 0.80f else 0.60f)
        } else {
            Color.White.copy(alpha = if (strong) 0.86f else 0.78f)
        }
    }
    val rim = when (controlId) {
        "aurora" -> lerp(colors.accent, Color.White, 0.35f).copy(alpha = if (colors.isDark) 0.28f else 0.24f)
        "vinyl" -> lerp(colors.accent, Color(0xfff0c892), 0.35f).copy(alpha = if (colors.isDark) 0.30f else 0.26f)
        else -> if (colors.isDark) Color.White.copy(alpha = 0.16f) else colors.text.copy(alpha = 0.09f)
    }
    val useBackdrop = bg != null && Build.VERSION.SDK_INT >= 31
    return if (!useBackdrop) {
        clip(shape).background(tint).border(1.dp, rim, shape)
    } else {
        border(1.dp, rim, shape).drawBackdrop(
            backdrop = bg,
            shape = { shape },
            effects = {
                vibrancy()
                blur(if (controlId == "vinyl") 9.dp.toPx() else 12.dp.toPx())
                if (Build.VERSION.SDK_INT >= 33 && controlId != "vinyl") {
                    lens(15.dp.toPx(), 22.dp.toPx(), true, true)
                }
            },
            onDrawSurface = { drawRect(tint) }
        ).clip(shape)
    }
}

fun controlCorner(controlId: String): Dp = when (controlId) {
    "vinyl" -> 12.dp
    "aurora" -> 22.dp
    else -> 20.dp
}

@Composable
fun ThemeBackground(
    backgroundId: String,
    colors: ResolvedColors,
    moving: Boolean,
    modifier: Modifier = Modifier,
    speed: Float = 1f,
    intensity: Float = 0.6f
) {
    val t by rememberMotionClock(running = moving && intensity > 0.01f, speed = speed)
    val softBoost = if (moving) 1f else 0.72f
    val ribbon = remember { Path() }
    Canvas(modifier) {
        val phase = t * 0.28f
        val w = size.width
        val h = size.height
        val radius = maxOf(w, h * 0.60f)
        fun glow(color: Color, cx: Float, cy: Float, r: Float) {
            if (radius * r <= 1f) return
            drawRect(
                Brush.radialGradient(
                    listOf(color, color.copy(alpha = 0f)),
                    Offset(w * cx, h * cy),
                    radius * r
                )
            )
        }
        when (backgroundId) {
            "aurora" -> {
                val base = if (colors.isDark) colors.background else lerp(colors.background, Color(0xff0f1c2e), 0.12f)
                drawRect(
                    Brush.verticalGradient(
                        listOf(
                            lerp(base, colors.surface, 0.25f),
                            base,
                            lerp(base, Color(0xff060c16), if (colors.isDark) 0.40f else 0.05f)
                        )
                    )
                )
                val x = sin(phase)
                val y = cos(phase * 0.85f)
                val auraA = colors.accent
                val auraB = lerp(colors.accent, Color(0xff5b8cff), 0.48f)
                val auraC = lerp(colors.surface, Color(0xff38d9a9), 0.36f)
                // Flowing aurora ribbon curtains sweeping diagonally across the sky.
                for (band in 0..2) {
                    val shift = phase * (0.65f + band * 0.18f) + band * 1.9f
                    ribbon.apply {
                        reset()
                        val baseY = h * (0.14f + band * 0.16f)
                        val amp = h * (0.045f + band * 0.012f)
                        moveTo(-w * 0.1f, baseY + sin(shift) * amp)
                        val steps = 10
                        for (s in 0..steps) {
                            val px = w * (-0.1f + 1.2f * s / steps)
                            val wave = sin(shift + s * 0.72f) * amp + cos(shift * 0.6f + s * 1.15f) * amp * 0.35f
                            lineTo(px, baseY + wave)
                        }
                        lineTo(w * 1.1f, baseY + h * 0.30f)
                        lineTo(-w * 0.1f, baseY + h * 0.30f)
                        close()
                    }
                    val bandColor = when (band) {
                        0 -> auraA.copy(alpha = 0.28f * softBoost)
                        1 -> auraB.copy(alpha = 0.22f * softBoost)
                        else -> auraC.copy(alpha = 0.18f * softBoost)
                    }
                    drawPath(
                        ribbon,
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, bandColor, bandColor.copy(alpha = bandColor.alpha * 0.35f), Color.Transparent),
                            startY = h * (0.06f + band * 0.12f),
                            endY = h * (0.48f + band * 0.16f)
                        )
                    )
                }
                glow(auraA.copy(alpha = 0.30f * softBoost), 0.25f + 0.28f * x, 0.16f + 0.08f * y, 0.85f)
                glow(auraB.copy(alpha = 0.28f * softBoost), 0.78f - 0.30f * x, 0.34f - 0.10f * y, 0.80f)
                glow(auraC.copy(alpha = 0.22f * softBoost), 0.50f + 0.26f * y, 0.82f + 0.06f * x, 0.72f)
                // Delicate static starfield speckles in upper atmosphere.
                if (colors.isDark) {
                    for (i in 0 until 26) {
                        val sx = ((i * 73 + 17) % 97) / 97f * w
                        val sy = ((i * 41 + 11) % 61) / 61f * h * 0.58f
                        val twinkle = if (moving) 0.55f + 0.45f * sin(t * (0.9f + (i % 5) * 0.2f) + i * 1.7f) else 0.7f
                        drawCircle(
                            Color.White.copy(alpha = (0.08f + (i % 3) * 0.06f) * twinkle),
                            radius = (0.9f + (i % 3) * 0.5f).dp.toPx(),
                            center = Offset(sx, sy)
                        )
                    }
                }
                // Gentle readability scrim.
                drawRect(colors.background.copy(alpha = if (colors.isDark) 0.22f else 0.38f))
            }

            "vinyl" -> {
                val base = colors.background
                val warmLamp = lerp(colors.accent, Color(0xffffb970), 0.45f)
                val walnut = lerp(base, colors.surface, 0.55f)
                drawRect(
                    Brush.verticalGradient(
                        listOf(
                            lerp(walnut, warmLamp, if (colors.isDark) 0.12f else 0.18f),
                            base,
                            lerp(base, Color(0xff0f0b09), if (colors.isDark) 0.45f else 0.08f)
                        )
                    )
                )
                val x = sin(phase * 0.55f)
                val y = cos(phase * 0.42f)
                // Warm tungsten desk lamp overhead glow.
                glow(warmLamp.copy(alpha = if (colors.isDark) 0.24f * softBoost else 0.30f * softBoost), 0.5f + 0.12f * x, 0.10f + 0.04f * y, 0.92f)
                glow(colors.surface.copy(alpha = 0.42f), 0.16f, 0.78f, 0.85f)
                glow(warmLamp.copy(alpha = 0.12f * softBoost), 0.88f - 0.10f * y, 0.88f, 0.65f)
                // Subtle brushed wood / analog fiber striations (lightweight & deterministic).
                val grainColor = if (colors.isDark) Color(0xffffe6c2).copy(alpha = 0.025f) else colors.text.copy(alpha = 0.03f)
                val stride = 11.dp.toPx()
                val count = (h / stride).toInt().coerceAtMost(90)
                for (i in 0..count) {
                    val py = i * stride + ((i * 19) % 7 - 3).dp.toPx() * 0.4f
                    drawLine(
                        color = grainColor,
                        start = Offset(0f, py),
                        end = Offset(w, py + sin(i * 0.7f) * 3.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                // Corner studio vignette.
                drawRect(
                    Brush.radialGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = if (colors.isDark) 0.36f else 0.08f)),
                        Offset(w * 0.5f, h * 0.42f),
                        maxOf(w, h) * 0.78f
                    )
                )
            }

            else -> {
                // Sakura Glass: signature luminous blush-white floating clouds synced to resolved palette.
                val x = sin(phase)
                val y = cos(phase)
                val isLight = !colors.isDark
                val base = if (isLight) lerp(colors.background, Color(0xfffff8fa), 0.25f) else colors.background
                val primaryGlow = lerp(colors.surface, colors.accent, 0.28f)
                val secondaryGlow = lerp(colors.surface, if (isLight) Color(0xffffc0df) else colors.accent, 0.36f)
                val peachGlow = lerp(colors.surface, if (isLight) Color(0xffffd2c9) else colors.accent, 0.22f)
                val liftGlow = if (isLight) Color.White else lerp(colors.surface, Color.White, 0.14f)
                drawRect(base)
                glow(primaryGlow.copy(alpha = if (isLight) 0.88f else 0.44f), 0.50f + 0.44f * x, 0.09f + 0.12f * y, 0.86f)
                glow(secondaryGlow.copy(alpha = if (isLight) 0.86f else 0.38f), 0.54f - 0.48f * x, 0.59f - 0.16f * y, 0.87f)
                glow(peachGlow.copy(alpha = if (isLight) 0.82f else 0.32f), 0.52f + 0.46f * y, 0.96f + 0.08f * x, 0.79f)
                glow(liftGlow.copy(alpha = if (isLight) 0.92f else 0.16f), 0.46f - 0.40f * y, 0.31f + 0.19f * x, 0.62f)
                glow(liftGlow.copy(alpha = if (isLight) 0.88f else 0.14f), 0.50f + 0.42f * x, 0.78f - 0.08f * y, 0.72f)
            }
        }
    }
}

/** Decorative atmospheric overlay rendered exclusively on the player / live preview. */
@Composable
fun ThemeEffectOverlay(
    effectId: String,
    colors: ResolvedColors,
    intensity: Float,
    speed: Float,
    playing: Boolean,
    modifier: Modifier = Modifier
) {
    val clamped = intensity.coerceIn(0f, 1f)
    if (clamped <= 0.01f) return
    val t by rememberMotionClock(running = playing, speed = speed, initial = 3.2f)
    val path = remember { Path() }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        when (effectId) {
            "sakura" -> {
                val count = (6 + clamped * 16).toInt()
                val petalLight = if (colors.isDark) lerp(colors.accent, Color.White, 0.55f) else Color(0xffffdce8)
                val petalDeep = lerp(colors.accent, Color(0xffff8fb8), 0.58f)
                for (i in 0 until count) {
                    val seed = i * 1.618034f
                    val fallSpeed = 0.065f + (i % 5) * 0.018f
                    val progress = ((t * fallSpeed + seed * 0.37f) % 1.24f) - 0.12f
                    val sway = sin(t * (0.9f + (i % 4) * 0.25f) + seed * 5f) * (18.dp.toPx() + (i % 3) * 9.dp.toPx())
                    val px = (((i * 67 + 29) % 100) / 100f) * w + sway
                    val py = progress * h
                    val r = (5.5f + (i % 4) * 2.1f).dp.toPx()
                    val rot = (t * (38f + (i % 5) * 14f) * (if (i % 2 == 0) 1f else -1f) + i * 47f) % 360f
                    val alpha = (0.34f + (i % 3) * 0.14f) * clamped
                    val c = if (i % 2 == 0) petalLight else petalDeep
                    rotate(degrees = rot, pivot = Offset(px, py)) {
                        // Delicate notched cherry blossom petal silhouette.
                        path.reset()
                        path.moveTo(px, py - r * 0.56f)
                        path.lineTo(px + r * 0.24f, py - r * 0.90f)
                        path.cubicTo(px + r * 0.92f, py - r * 0.72f, px + r * 0.92f, py + r * 0.36f, px, py + r * 0.96f)
                        path.cubicTo(px - r * 0.92f, py + r * 0.36f, px - r * 0.92f, py - r * 0.72f, px - r * 0.24f, py - r * 0.90f)
                        path.close()
                        drawPath(path, c.copy(alpha = alpha))
                        // Subtle translucent inner highlight vein.
                        drawCircle(
                            Color.White.copy(alpha = alpha * 0.45f),
                            radius = r * 0.28f,
                            center = Offset(px - r * 0.14f, py - r * 0.12f)
                        )
                    }
                }
            }

            "aurora" -> {
                // Rising bioluminescent motes + shimmering horizontal veil.
                val veilY = h * (0.34f + 0.14f * sin(t * 0.42f))
                drawRect(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            colors.accent.copy(alpha = 0.11f * clamped),
                            Color.Transparent
                        ),
                        startY = veilY - h * 0.12f,
                        endY = veilY + h * 0.14f
                    )
                )
                val count = (8 + clamped * 18).toInt()
                for (i in 0 until count) {
                    val rise = 0.04f + (i % 5) * 0.015f
                    val progress = 1f - (((t * rise + i * 0.23f) % 1.15f) - 0.08f)
                    val sway = sin(t * 0.65f + i * 2.1f) * 14.dp.toPx()
                    val px = (((i * 83 + 13) % 97) / 97f) * w + sway
                    val py = progress * h
                    val r = (2.2f + (i % 4) * 1.4f).dp.toPx()
                    val pulse = 0.5f + 0.5f * sin(t * 1.5f + i * 1.3f)
                    val tint = if (i % 3 == 0) Color.White else lerp(colors.accent, Color(0xff74c0fc), (i % 3) * 0.35f)
                    drawCircle(
                        Brush.radialGradient(
                            listOf(tint.copy(alpha = 0.38f * clamped * pulse), Color.Transparent),
                            center = Offset(px, py),
                            radius = r * 3.2f
                        ),
                        radius = r * 3.2f,
                        center = Offset(px, py)
                    )
                }
            }

            "vinyl" -> {
                // Decorative warm acoustic ripples + analog floating dust motes (NOT audio-reactive spectrum).
                val centerPt = Offset(w * 0.5f, h * 0.36f)
                val baseR = min(w, h) * 0.26f
                val maxR = maxOf(w, h) * 0.56f
                val warm = lerp(colors.accent, Color(0xffffcf94), 0.35f)
                for (i in 0..2) {
                    val p = ((t * 0.24f + i / 3f) % 1f)
                    val rad = baseR + p * (maxR - baseR)
                    val ringAlpha = (1f - p) * (1f - p) * 0.19f * clamped
                    drawCircle(
                        color = warm.copy(alpha = ringAlpha),
                        radius = rad,
                        center = centerPt,
                        style = Stroke(width = 1.25.dp.toPx())
                    )
                }
                val motes = (6 + clamped * 14).toInt()
                for (i in 0 until motes) {
                    val px = (((i * 59 + 19) % 97) / 97f) * w + sin(t * 0.3f + i) * 10.dp.toPx()
                    val py = (((i * 43 + 7) % 89) / 89f) * h + cos(t * 0.25f + i * 1.4f) * 8.dp.toPx()
                    val twinkle = 0.35f + 0.65f * ((sin(t * 1.1f + i * 2.7f) + 1f) * 0.5f)
                    drawCircle(
                        color = warm.copy(alpha = 0.22f * clamped * twinkle),
                        radius = (1.1f + (i % 3) * 0.6f).dp.toPx(),
                        center = Offset(px, py)
                    )
                }
            }
        }
    }
}

/** Signature cover presentations: sakura frosted frame, aurora halo ring, vinyl spinning turntable. */
@Composable
fun ThemeArtwork(
    coverId: String,
    song: Song,
    colors: ResolvedColors,
    size: Dp,
    playing: Boolean,
    speed: Float,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick
        )
    } else Modifier

    when (coverId) {
        "vinyl" -> {
            val spinPhase by rememberMotionClock(running = playing, speed = speed)
            val armAngle by animateFloatAsState(
                targetValue = if (playing) -8f else -23f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 120f),
                label = "tonearm"
            )
            val discSize = size * 0.94f
            val labelSize = discSize * 0.44f
            val brass = lerp(colors.accent, Color(0xffe7c083), 0.52f)
            Box(
                modifier = modifier.size(size).then(clickMod),
                contentAlignment = Alignment.Center
            ) {
                // Grounded platter shadow.
                Canvas(Modifier.size(size)) {
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color.Black.copy(alpha = 0.52f), Color.Transparent),
                            center = Offset(center.x, center.y + 8.dp.toPx()),
                            radius = this.size.minDimension * 0.52f
                        ),
                        radius = this.size.minDimension * 0.52f,
                        center = Offset(center.x, center.y + 8.dp.toPx())
                    )
                }
                // Rotating vinyl disc with micro-grooves + circular center label.
                Box(
                    modifier = Modifier
                        .size(discSize)
                        .graphicsLayer { rotationZ = (spinPhase * 34f) % 360f },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val r = this.size.minDimension / 2f
                        drawCircle(
                            Brush.radialGradient(
                                listOf(Color(0xff100e0d), Color(0xff1d1816), Color(0xff13100f), Color(0xff231e1b)),
                                center = center,
                                radius = r
                            ),
                            radius = r
                        )
                        // Subtle concentric vinyl grooves.
                        for (g in 1..15) {
                            val gr = r * (0.49f + g * 0.032f)
                            if (gr >= r * 0.985f) break
                            val alpha = if (g % 3 == 0) 0.14f else 0.065f
                            drawCircle(
                                color = Color.White.copy(alpha = alpha),
                                radius = gr,
                                style = Stroke(width = 0.7.dp.toPx())
                            )
                        }
                        // Outer beveled lip & inner run-out brass ring.
                        drawCircle(
                            color = brass.copy(alpha = 0.30f),
                            radius = r * 0.985f,
                            style = Stroke(width = 1.4.dp.toPx())
                        )
                        drawCircle(
                            color = brass.copy(alpha = 0.48f),
                            radius = r * 0.455f,
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }
                    Art(
                        song,
                        Modifier
                            .size(labelSize)
                            .clip(CircleShape)
                            .border(1.5.dp, brass.copy(alpha = 0.65f), CircleShape)
                    )
                    // Precision center spindle pin.
                    Box(
                        Modifier
                            .size((size * 0.048f).coerceAtLeast(8.dp))
                            .clip(CircleShape)
                            .background(Color(0xff161210))
                            .border(1.5.dp, brass, CircleShape)
                    )
                }
                // Non-rotating anisotropic specular reflection strictly clipped inside the vinyl grooves.
                Canvas(Modifier.size(discSize)) {
                    val r = this.size.minDimension / 2f
                    drawCircle(
                        Brush.sweepGradient(
                            0.00f to Color.Transparent,
                            0.08f to Color.White.copy(alpha = 0.14f),
                            0.18f to Color.Transparent,
                            0.48f to Color.Transparent,
                            0.58f to Color.White.copy(alpha = 0.11f),
                            0.68f to Color.Transparent,
                            1.00f to Color.Transparent
                        ),
                        radius = r * 0.72f,
                        style = Stroke(width = r * 0.48f)
                    )
                }
                // Articulated brushed-brass tonearm mounted top-right, landing squarely on the outer grooves.
                Canvas(
                    Modifier
                        .size(size)
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0.89f, 0.12f)
                            rotationZ = armAngle
                        }
                ) {
                    val s = this.size.minDimension
                    val pivot = Offset(s * 0.89f, s * 0.12f)
                    val counterweight = Offset(s * 0.93f, s * 0.05f)
                    val elbow = Offset(s * 0.84f, s * 0.42f)
                    val tip = Offset(s * 0.74f, s * 0.56f)
                    // Subtle arm shadow.
                    drawLine(
                        Color.Black.copy(alpha = 0.36f),
                        pivot + Offset(2.dp.toPx(), 4.dp.toPx()),
                        elbow + Offset(2.dp.toPx(), 4.dp.toPx()),
                        strokeWidth = (s * 0.022f).coerceAtLeast(2.5.dp.toPx()),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        Color.Black.copy(alpha = 0.36f),
                        elbow + Offset(2.dp.toPx(), 4.dp.toPx()),
                        tip + Offset(2.dp.toPx(), 4.dp.toPx()),
                        strokeWidth = (s * 0.020f).coerceAtLeast(2.2.dp.toPx()),
                        cap = StrokeCap.Round
                    )
                    // Counterweight cylinder behind pivot.
                    drawLine(
                        Brush.linearGradient(listOf(Color(0xff50443b), brass, Color(0xff2c241e))),
                        pivot,
                        counterweight,
                        strokeWidth = (s * 0.044f).coerceAtLeast(6.dp.toPx()),
                        cap = StrokeCap.Round
                    )
                    // Main arm tube.
                    drawLine(
                        Brush.linearGradient(listOf(Color(0xffe7d5b8), brass, Color(0xff9f825b))),
                        pivot,
                        elbow,
                        strokeWidth = (s * 0.020f).coerceAtLeast(2.4.dp.toPx()),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        Brush.linearGradient(listOf(Color(0xffe7d5b8), brass)),
                        elbow,
                        tip,
                        strokeWidth = (s * 0.018f).coerceAtLeast(2.dp.toPx()),
                        cap = StrokeCap.Round
                    )
                    // Headshell cartridge aligned tangent to the groove.
                    rotate(degrees = 32f, pivot = tip) {
                        drawRoundRect(
                            color = Color(0xff231c18),
                            topLeft = tip - Offset(s * 0.024f, s * 0.030f),
                            size = Size(s * 0.048f, s * 0.068f),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )
                        drawCircle(brass, radius = s * 0.009f, center = tip + Offset(0f, s * 0.02f))
                    }
                    // Gimbal pivot housing.
                    drawCircle(Color(0xff2a221d), radius = s * 0.064f, center = pivot)
                    drawCircle(brass.copy(alpha = 0.85f), radius = s * 0.064f, center = pivot, style = Stroke(width = 1.6.dp.toPx()))
                    drawCircle(
                        Brush.radialGradient(listOf(Color(0xfff7e6c9), brass, Color(0xff6b5338)), pivot, s * 0.032f),
                        radius = s * 0.032f,
                        center = pivot
                    )
                }
            }
        }

        "aurora" -> {
            val spinPhase by rememberMotionClock(running = playing, speed = speed)
            val shape = RoundedCornerShape(24.dp)
            val glowColorA = colors.accent
            val glowColorB = lerp(colors.accent, Color(0xff748ffc), 0.55f)
            val glowColorC = lerp(colors.accent, Color(0xff63e6be), 0.55f)
            Box(
                modifier = modifier.size(size).then(clickMod),
                contentAlignment = Alignment.Center
            ) {
                // Rotating iridescent aurora halo behind the floating cover.
                Canvas(
                    Modifier
                        .size(size)
                        .graphicsLayer { rotationZ = (spinPhase * 24f) % 360f }
                ) {
                    val strokeW = (this.size.minDimension * 0.06f).coerceIn(5.dp.toPx(), 16.dp.toPx())
                    drawRoundRect(
                        brush = Brush.sweepGradient(
                            listOf(
                                glowColorA.copy(alpha = 0.55f),
                                glowColorB.copy(alpha = 0.45f),
                                Color.Transparent,
                                glowColorC.copy(alpha = 0.52f),
                                glowColorA.copy(alpha = 0.55f)
                            )
                        ),
                        topLeft = Offset(strokeW * 0.4f, strokeW * 0.4f),
                        size = Size(this.size.width - strokeW * 0.8f, this.size.height - strokeW * 0.8f),
                        cornerRadius = CornerRadius(26.dp.toPx()),
                        style = Stroke(width = strokeW)
                    )
                }
                Box(
                    Modifier
                        .size(size * 0.92f)
                        .shadow(
                            elevation = 20.dp,
                            shape = shape,
                            ambientColor = glowColorA.copy(alpha = 0.45f),
                            spotColor = glowColorB.copy(alpha = 0.55f)
                        )
                        .clip(shape)
                        .border(
                            1.3.dp,
                            Brush.linearGradient(
                                listOf(Color.White.copy(alpha = 0.45f), glowColorA.copy(alpha = 0.28f), Color.White.copy(alpha = 0.12f))
                            ),
                            shape
                        )
                ) {
                    Art(song, Modifier.fillMaxSize())
                }
            }
        }

        else -> {
            // Sakura Glass: airy rounded square with delicate frosted rim & soft rose halo.
            val breathPhase by rememberMotionClock(running = playing, speed = speed)
            val shape = RoundedCornerShape(18.dp)
            Box(
                modifier = modifier.size(size).then(clickMod),
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.size(size)) {
                    val breathe = if (playing) 0.5f + 0.5f * sin(breathPhase * 1.4f) else 0.35f
                    val haloRadius = this.size.minDimension * 0.68f
                    drawCircle(
                        Brush.radialGradient(
                            listOf(
                                colors.accent.copy(alpha = 0.12f + breathe * 0.10f),
                                colors.surface.copy(alpha = 0.08f + breathe * 0.06f),
                                Color.Transparent
                            ),
                            center = Offset(center.x, center.y + 10.dp.toPx()),
                            radius = haloRadius
                        ),
                        radius = haloRadius,
                        center = Offset(center.x, center.y + 10.dp.toPx())
                    )
                }
                Art(
                    song,
                    Modifier
                        .fillMaxSize()
                        .shadow(
                            elevation = 16.dp,
                            shape = shape,
                            ambientColor = colors.accent.copy(alpha = 0.24f),
                            spotColor = colors.accent.copy(alpha = 0.22f)
                        )
                        .clip(shape)
                        .border(
                            1.dp,
                            Brush.linearGradient(
                                listOf(Color.White.copy(alpha = 0.65f), colors.accent.copy(alpha = 0.18f))
                            ),
                            shape
                        )
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeProgressBar(
    value: Float,
    controlId: String,
    colors: ResolvedColors,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = colors.accent
    val trackBg = if (colors.isDark) Color.White.copy(alpha = 0.20f) else colors.text.copy(alpha = 0.18f)
    Slider(
        value = value.coerceIn(0f, 1f),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        thumb = {
            when (controlId) {
                "aurora" -> Box(contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(20.dp)
                            .background(active.copy(alpha = 0.28f), CircleShape)
                    )
                    Box(
                        Modifier
                            .size(11.dp)
                            .background(Color.White, CircleShape)
                            .border(2.dp, active, CircleShape)
                    )
                }
                "vinyl" -> Box(
                    Modifier
                        .size(14.dp)
                        .shadow(3.dp, CircleShape)
                        .background(lerp(active, Color(0xfff5dfb8), 0.40f), CircleShape)
                        .border(2.dp, if (colors.isDark) Color(0xff1e1612) else Color.White, CircleShape)
                )
                else -> Box(Modifier.size(10.dp).background(active, CircleShape))
            }
        },
        track = { state ->
            when (controlId) {
                "aurora" -> Box(
                    Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(trackBg)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(state.value.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(lerp(active, Color(0xff5b8cff), 0.42f), active, Color.White.copy(alpha = 0.92f))
                                )
                            )
                    )
                }
                "vinyl" -> Box(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(trackBg)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(state.value.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(lerp(active, Color(0xff8c5a32), 0.35f), active)
                                )
                            )
                    )
                    // Subtle analog dial calibration ticks.
                    Canvas(Modifier.fillMaxSize()) {
                        for (i in 1..11) {
                            val tx = size.width * i / 12f
                            drawLine(
                                color = if (colors.isDark) Color.Black.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.35f),
                                start = Offset(tx, 0f),
                                end = Offset(tx, size.height),
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                    }
                }
                else -> Box(
                    Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(trackBg)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(state.value.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(active)
                    )
                }
            }
        },
        colors = SliderDefaults.colors(
            thumbColor = active,
            activeTrackColor = active,
            inactiveTrackColor = trackBg
        ),
        modifier = modifier.fillMaxWidth().height(36.dp)
    )
}

@Composable
fun ThemePlayButton(
    playing: Boolean,
    controlId: String,
    colors: ResolvedColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (controlId) {
        "aurora" -> Box(
            modifier = modifier
                .size(64.dp)
                .shadow(16.dp, CircleShape, ambientColor = colors.accent, spotColor = colors.accent)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(colors.accent, lerp(colors.accent, Color(0xff5b8cff), 0.35f))
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = "播放或暂停",
                tint = colors.onAccent,
                modifier = Modifier.size(36.dp)
            )
        }

        "vinyl" -> {
            val brass = lerp(colors.accent, Color(0xffe7c288), 0.38f)
            Box(
                modifier = modifier
                    .size(64.dp)
                    .shadow(10.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.45f))
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(lerp(brass, Color.White, 0.28f), brass, lerp(brass, Color(0xff5b3f22), 0.48f))
                        )
                    )
                    .border(1.5.dp, Color(0xffffecd2).copy(alpha = 0.55f), CircleShape)
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "播放或暂停",
                    tint = Color(0xff201610),
                    modifier = Modifier.size(36.dp)
                )
            }
        }

        else -> Box(
            modifier = modifier
                .size(64.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = "播放或暂停",
                tint = colors.text,
                modifier = Modifier.size(56.dp)
            )
        }
    }
}

@Composable
fun ThemeDock(
    bg: Backdrop,
    tab: Int,
    playing: Boolean,
    song: Song,
    onSelectTab: (Int) -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = luma
    val colors = tokens.global
    val controlId = tokens.style.controlId
    val dockShape = when (controlId) {
        "vinyl" -> RoundedCornerShape(26.dp)
        else -> CircleShape
    }
    Row(
        modifier
            .navigationBarsPadding()
            .padding(horizontal = 25.dp, vertical = 14.dp)
            .height(62.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .themeGlass(bg, controlId, colors, dockShape, strong = true)
        ) {
            val w = maxWidth / 3
            val x by animateDpAsState(w * tab, spring(stiffness = 430f), label = "dockIndicator")
            val pillTint = when (controlId) {
                "aurora" -> if (colors.isDark) colors.accent.copy(alpha = 0.24f) else lerp(Color.White, colors.accent, 0.16f).copy(alpha = 0.94f)
                "vinyl" -> if (colors.isDark) lerp(colors.accent, Color(0xffb5834b), 0.3f).copy(alpha = 0.28f) else lerp(Color.White, colors.accent, 0.18f).copy(alpha = 0.92f)
                else -> if (colors.isDark) colors.accent.copy(alpha = 0.26f) else lerp(Color(0xf2ffd7e6.toInt()), colors.accent, 0.04f)
            }
            Box(
                Modifier
                    .offset { IntOffset(x.roundToPx(), 0) }
                    .width(w)
                    .fillMaxHeight()
                    .padding(3.dp)
                    .clip(dockShape)
                    .background(pillTint)
                    .border(
                        width = if (colors.isDark || controlId == "vinyl") 1.dp else 0.dp,
                        color = if (colors.isDark || controlId == "vinyl") colors.accent.copy(alpha = 0.36f) else Color.Transparent,
                        shape = dockShape
                    )
            )
            Row {
                listOf(
                    Icons.Rounded.Explore to "发现",
                    Icons.Rounded.Search to "搜索",
                    Icons.Rounded.PersonOutline to "我的"
                ).forEachIndexed { i, (icon, title) ->
                    val color by animateColorAsState(
                        if (i == tab) colors.accent else colors.text,
                        tween(220),
                        label = "dockTabColor"
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable { onSelectTab(i) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(icon, title, tint = color, modifier = Modifier.size(23.dp))
                        Text(
                            title,
                            color = color,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 14.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        val rotation = remember { Animatable(0f) }
        LaunchedEffect(playing) {
            while (playing) {
                rotation.animateTo(rotation.value + 360f, tween(20000, easing = LinearEasing))
            }
        }
        Box(
            Modifier
                .size(60.dp)
                .themeGlass(bg, controlId, colors, CircleShape, strong = true)
                .clickable(onClick = onOpenPlayer)
                .padding(6.dp),
            contentAlignment = Alignment.Center
        ) {
            if (controlId == "vinyl") {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(Color(0xff161210))
                    drawCircle(colors.accent.copy(alpha = 0.45f), style = Stroke(1.2.dp.toPx()))
                }
                Art(
                    song,
                    Modifier
                        .fillMaxSize(0.76f)
                        .graphicsLayer { rotationZ = rotation.value }
                        .clip(CircleShape)
                )
            } else {
                Art(
                    song,
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { rotationZ = rotation.value }
                        .clip(CircleShape)
                )
            }
        }
    }
}

/** Miniature authentic theme preview artwork used on theme cards in Appearance & Theme hub. */
@Composable
fun ThemeCardPreview(
    backgroundId: String,
    coverId: String,
    controlId: String,
    colors: ResolvedColors,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
    ) {
        ThemeBackground(
            backgroundId = backgroundId,
            colors = colors,
            moving = false,
            intensity = 0.8f,
            modifier = Modifier.fillMaxSize()
        )
        // Mini decorative representation of the theme's signature cover & controls.
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                when (coverId) {
                    "vinyl" -> Canvas(Modifier.fillMaxSize()) {
                        val r = size.minDimension / 2f
                        drawCircle(Color(0xff171311), r)
                        drawCircle(Color.White.copy(alpha = 0.14f), r * 0.82f, style = Stroke(0.8.dp.toPx()))
                        drawCircle(Color.White.copy(alpha = 0.12f), r * 0.66f, style = Stroke(0.8.dp.toPx()))
                        drawCircle(colors.accent, r * 0.44f)
                        drawCircle(Color(0xff171311), r * 0.10f)
                        drawLine(
                            Color(0xffe7c288),
                            Offset(size.width * 0.9f, size.height * 0.1f),
                            Offset(size.width * 0.68f, size.height * 0.44f),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                    "aurora" -> Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(
                                2.dp,
                                Brush.sweepGradient(listOf(colors.accent, Color(0xff748ffc), Color(0xff63e6be), colors.accent)),
                                RoundedCornerShape(12.dp)
                            )
                            .background(Brush.linearGradient(listOf(colors.surface, colors.accent.copy(alpha = 0.45f))))
                    )
                    else -> Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(11.dp))
                            .background(Brush.linearGradient(listOf(colors.surface, colors.accent.copy(alpha = 0.35f))))
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth(0.72f)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(colors.text.copy(alpha = 0.78f))
                )
                Box(
                    Modifier
                        .fillMaxWidth(0.45f)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.text.copy(alpha = 0.38f))
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(if (controlId == "vinyl") RoundedCornerShape(1.dp) else CircleShape)
                        .background(colors.text.copy(alpha = 0.20f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(0.58f)
                            .fillMaxHeight()
                            .background(colors.accent)
                    )
                }
            }
            // Palette swatch dots.
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                listOf(colors.accent, colors.surface, colors.text).forEach { swatch ->
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(0.6.dp, Color.White.copy(alpha = 0.55f), CircleShape)
                    )
                }
            }
        }
    }
}
