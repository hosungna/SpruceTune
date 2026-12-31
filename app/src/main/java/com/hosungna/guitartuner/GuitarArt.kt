package com.hosungna.guitartuner

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Acoustic guitar geometry in a 300 × 380 virtual canvas (centre x = 150, visible x 50..250).
 * Tuning pegs sit OUTSIDE the headstock — left column: E2/A2/D3 (strings 6·5·4),
 * right column: G3/B3/E4 (strings 3·2·1) — so no peg ever overlaps a string.
 */
object GuitarGeometry {
    const val VIEW_X0 = 50f
    const val VIEW_W = 200f
    const val VH = 380f
    const val CX = 150f
    const val NUT_Y = 72f
    const val SADDLE_Y = 338f
    const val PEG_DX = 52f
    val PEG_ROWS = floatArrayOf(22f, 42f, 62f)
    val STRING_WIDTHS = floatArrayOf(2.7f, 2.3f, 1.9f, 1.5f, 1.15f, 0.85f)

    /** Peg centre for string [i] (0 = low E2 left-top … 5 = high E4 right-bottom). */
    fun pegCenter(i: Int): Offset {
        val left = i < 3
        val row = i % 3
        return Offset(if (left) CX - PEG_DX else CX + PEG_DX, PEG_ROWS[row])
    }

    fun nutX(i: Int): Float = CX + (i - 2.5f) * 4.2f
    fun saddleX(i: Int): Float = CX + (i - 2.5f) * 7.2f

    fun stringX(i: Int, y: Float): Float {
        val t = ((y - NUT_Y) / (SADDLE_Y - NUT_Y)).coerceIn(0f, 1f)
        return nutX(i) + (saddleX(i) - nutX(i)) * t
    }

    class Transform(val scale: Float, val ox: Float, val oy: Float) {
        fun x(vx: Float): Float = ox + (vx - VIEW_X0) * scale
        fun y(vy: Float): Float = oy + vy * scale
        fun toVirtual(p: Offset): Offset = Offset((p.x - ox) / scale + VIEW_X0, (p.y - oy) / scale)
    }

    fun transform(width: Float, height: Float): Transform {
        val s = min(width / VIEW_W, height / VH)
        return Transform(s, (width - VIEW_W * s) / 2f, (height - VH * s) / 2f)
    }

    /** Returns the string index (0..5) hit at virtual point (vx, vy), or null. */
    fun hitTest(vx: Float, vy: Float): Int? {
        for (i in 0 until 6) {
            val c = pegCenter(i)
            if (hypot(vx - c.x, vy - c.y) <= 15f) return i
        }
        if (vy >= NUT_Y - 12f && vy <= SADDLE_Y + 8f) {
            var best = -1
            var bestD = Float.MAX_VALUE
            for (i in 0 until 6) {
                val d = abs(vx - stringX(i, vy))
                if (d < bestD) {
                    bestD = d
                    best = i
                }
            }
            if (bestD <= 12f) return best
        }
        return null
    }
}

@Composable
fun GuitarGraphic(
    selectedIndex: Int,
    tunedMask: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(270.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val t = GuitarGeometry.transform(size.width.toFloat(), size.height.toFloat())
                    val v = t.toVirtual(offset)
                    GuitarGeometry.hitTest(v.x, v.y)?.let(onSelect)
                }
            }
    ) {
        val t = GuitarGeometry.transform(size.width, size.height)
        val s = t.scale

        fun gx(vx: Float) = t.x(vx)
        fun gy(vy: Float) = t.y(vy)
        fun rad(v: Float) = v * s

        // ── Neck (behind the body top) ───────────────────────────────────────
        val neckPath = Path().apply {
            moveTo(gx(129f), gy(70f))
            lineTo(gx(171f), gy(70f))
            lineTo(gx(176f), gy(216f))
            lineTo(gx(124f), gy(216f))
            close()
        }
        drawPath(neckPath, color = p.rosewoodDark)
        // Frets 1..12 (equal-tempered positions along the scale length)
        for (n in 1..12) {
            val fy = GuitarGeometry.NUT_Y + (GuitarGeometry.SADDLE_Y - GuitarGeometry.NUT_Y) *
                (1f - Math.pow(2.0, -n / 12.0).toFloat())
            val halfW = 21f + (fy - 70f) / (216f - 70f) * 5f
            drawLine(
                color = p.cream.copy(alpha = 0.5f),
                start = Offset(gx(GuitarGeometry.CX - halfW), gy(fy)),
                end = Offset(gx(GuitarGeometry.CX + halfW), gy(fy)),
                strokeWidth = rad(1.1f),
            )
            if (n in intArrayOf(3, 5, 7, 9, 12)) {
                val prev = GuitarGeometry.NUT_Y + (GuitarGeometry.SADDLE_Y - GuitarGeometry.NUT_Y) *
                    (1f - Math.pow(2.0, -(n - 1) / 12.0).toFloat())
                drawCircle(color = p.cream.copy(alpha = 0.55f), radius = rad(2.2f), center = Offset(gx(GuitarGeometry.CX), gy((fy + prev) / 2f)))
            }
        }

        // ── Body (warm spruce top) ───────────────────────────────────────────
        val body = Path().apply {
            moveTo(gx(150f), gy(200f))
            cubicTo(gx(196f), gy(200f), gx(214f), gy(212f), gx(212f), gy(240f))
            cubicTo(gx(211f), gy(264f), gx(196f), gy(272f), gx(193f), gy(288f))
            cubicTo(gx(190f), gy(304f), gx(232f), gy(312f), gx(230f), gy(340f))
            cubicTo(gx(228f), gy(362f), gx(190f), gy(374f), gx(150f), gy(374f))
            cubicTo(gx(110f), gy(374f), gx(72f), gy(362f), gx(70f), gy(340f))
            cubicTo(gx(68f), gy(312f), gx(110f), gy(304f), gx(107f), gy(288f))
            cubicTo(gx(104f), gy(272f), gx(89f), gy(264f), gx(88f), gy(240f))
            cubicTo(gx(86f), gy(212f), gx(104f), gy(200f), gx(150f), gy(200f))
            close()
        }
        drawPath(
            body,
            brush = Brush.verticalGradient(
                colors = listOf(p.spruceHi, p.spruceLo, Color(0xFF9A6230)),
                startY = gy(200f),
                endY = gy(374f),
            )
        )
        drawPath(body, color = p.rosewoodDark, style = Stroke(width = rad(2.4f), join = StrokeJoin.Round))
        // Soft sheen on the upper bout
        drawArc(
            color = Color.White.copy(alpha = 0.10f),
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(gx(94f), gy(210f)),
            size = Size(rad(112f), rad(82f)),
            style = Stroke(width = rad(3f), cap = StrokeCap.Round),
        )

        // Soundhole + rosette
        val holeCenter = Offset(gx(150f), gy(296f))
        drawCircle(color = p.cream.copy(alpha = 0.32f), radius = rad(26f), center = holeCenter, style = Stroke(width = rad(1.5f)))
        drawCircle(color = p.cream.copy(alpha = 0.5f), radius = rad(23f), center = holeCenter, style = Stroke(width = rad(1.3f)))
        drawCircle(color = Color(0xFF150D0A), radius = rad(19f), center = holeCenter)
        // Pickguard (teardrop, lower-left of soundhole)
        val guard = Path().apply {
            moveTo(gx(126f), gy(304f))
            cubicTo(gx(102f), gy(300f), gx(98f), gy(326f), gx(120f), gy(344f))
            cubicTo(gx(136f), gy(356f), gx(148f), gy(350f), gx(146f), gy(322f))
            cubicTo(gx(144f), gy(308f), gx(136f), gy(306f), gx(126f), gy(304f))
            close()
        }
        drawPath(guard, color = p.rosewood.copy(alpha = 0.78f))

        // Bridge (rosewood) + pins
        drawRoundRect(
            color = p.rosewoodDark,
            topLeft = Offset(gx(117f), gy(331f)),
            size = Size(rad(66f), rad(16f)),
            cornerRadius = CornerRadius(rad(5f), rad(5f)),
        )
        for (i in 0 until 6) {
            drawCircle(color = p.cream, radius = rad(2.1f), center = Offset(gx(GuitarGeometry.saddleX(i)), gy(342f)))
        }

        // ── Strings (bridge → nut) ───────────────────────────────────────────
        for (i in 0 until 6) {
            val tuned = ((tunedMask shr i) and 1) == 1
            val selected = i == selectedIndex
            val start = Offset(gx(GuitarGeometry.saddleX(i)), gy(GuitarGeometry.SADDLE_Y))
            val end = Offset(gx(GuitarGeometry.nutX(i)), gy(GuitarGeometry.NUT_Y))
            val w = rad(GuitarGeometry.STRING_WIDTHS[i])
            if (selected && !tuned) {
                drawLine(p.mint.copy(alpha = 0.28f), start, end, strokeWidth = w * 3.4f, cap = StrokeCap.Round)
            }
            val color = when {
                tuned -> p.mint
                selected -> Color(0xFFF7FFF6)
                else -> Color(0xFFC9C4B6).copy(alpha = 0.68f)
            }
            drawLine(color, start, end, strokeWidth = if (selected || tuned) w * 1.25f else w, cap = StrokeCap.Round)
        }

        // ── Nut ──────────────────────────────────────────────────────────────
        drawRoundRect(
            color = p.cream,
            topLeft = Offset(gx(128f), gy(68f)),
            size = Size(rad(44f), rad(5.5f)),
            cornerRadius = CornerRadius(rad(2f), rad(2f)),
        )

        // ── Headstock (rosewood) ─────────────────────────────────────────────
        val head = Path().apply {
            moveTo(gx(126f), gy(68f))
            lineTo(gx(174f), gy(68f))
            lineTo(gx(169f), gy(14f))
            cubicTo(gx(169f), gy(8f), gx(163f), gy(6f), gx(157f), gy(6f))
            lineTo(gx(143f), gy(6f))
            cubicTo(gx(137f), gy(6f), gx(131f), gy(8f), gx(131f), gy(14f))
            close()
        }
        drawPath(
            head,
            brush = Brush.verticalGradient(listOf(p.rosewood, p.rosewoodDark), startY = gy(6f), endY = gy(68f)),
        )
        drawPath(head, color = p.rosewoodDark, style = Stroke(width = rad(2f), join = StrokeJoin.Round))
        drawCircle(color = p.cream.copy(alpha = 0.5f), radius = rad(3.2f), center = Offset(gx(150f), gy(36f)))

        // ── Tuning pegs OUTSIDE the headstock (left: E2/A2/D3, right: G3/B3/E4) ──
        for (i in 0 until 6) {
            val c = GuitarGeometry.pegCenter(i)
            val tuned = ((tunedMask shr i) and 1) == 1
            val selected = i == selectedIndex
            val left = i < 3
            val edgeX = if (left) 131f else 169f
            val shaftEndX = if (left) c.x + 12f else c.x - 12f
            val shaftColor = if (tuned || selected) p.mint else Color(0xFFB8A88E)
            drawLine(
                color = shaftColor,
                start = Offset(gx(edgeX), gy(c.y)),
                end = Offset(gx(shaftEndX), gy(c.y)),
                strokeWidth = rad(4.2f),
                cap = StrokeCap.Round,
            )
            val center = Offset(gx(c.x), gy(c.y))
            if (selected) {
                drawCircle(color = p.mint.copy(alpha = 0.32f), radius = rad(14f), center = center)
            }
            when {
                tuned -> {
                    drawCircle(color = p.mint, radius = rad(9.5f), center = center)
                    drawCircle(color = p.onMint.copy(alpha = 0.85f), radius = rad(3.2f), center = center)
                }
                selected -> {
                    drawCircle(color = p.mint.copy(alpha = 0.30f), radius = rad(9.5f), center = center)
                    drawCircle(color = p.mint, radius = rad(9.5f), center = center, style = Stroke(width = rad(2.6f)))
                    drawCircle(color = p.mint, radius = rad(2.2f), center = center)
                }
                else -> {
                    drawCircle(color = Color(0xFFB8A88E), radius = rad(9f), center = center)
                    drawCircle(color = p.rosewoodDark.copy(alpha = 0.9f), radius = rad(2.8f), center = center)
                }
            }
        }
    }
}

/**
 * Curved needle gauge: FLAT ← 0 → SHARP, ±50 cents full scale, ±3 cent mint in-tune zone.
 * [cents] null = no reading (needle hidden, pivot muted).
 */
@Composable
fun NeedleGauge(
    cents: Double?,
    inTune: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val target = (cents ?: 0.0).coerceIn(-Core.GAUGE_MAX_CENTS, Core.GAUGE_MAX_CENTS).toFloat()
    val animated by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 110),
        label = "needle",
    )
    Canvas(modifier = modifier.fillMaxWidth().height(112.dp)) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h - 8.dp.toPx()
        val r = min(w / 2f - 16.dp.toPx(), h - 24.dp.toPx()).coerceAtLeast(10f)
        val stroke = 11.dp.toPx()
        val startAngle = 200f
        val sweep = 140f
        val arcTopLeft = Offset(cx - r, cy - r)
        val arcSize = Size(2 * r, 2 * r)

        drawArc(
            color = p.border,
            startAngle = startAngle,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        // Mint in-tune zone (±3¢ around 0 = 270°)
        val zoneHalf = (Core.IN_TUNE_CENTS / Core.GAUGE_MAX_CENTS * (sweep / 2)).toFloat()
        drawArc(
            color = if (inTune) p.mint else p.mint.copy(alpha = 0.65f),
            startAngle = 270f - zoneHalf,
            sweepAngle = zoneHalf * 2f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = stroke + 1.dp.toPx(), cap = StrokeCap.Butt),
        )
        // Ticks at -50, -25, 0, +25, +50 cents
        for (c in intArrayOf(-50, -25, 0, 25, 50)) {
            val ang = Math.toRadians(270.0 + c / Core.GAUGE_MAX_CENTS * (sweep / 2.0))
            val inner = r - stroke * 1.15f
            val outer = r + stroke * 0.9f
            drawLine(
                color = if (c == 0) p.text.copy(alpha = 0.9f) else p.muted.copy(alpha = 0.7f),
                start = Offset(cx + cos(ang).toFloat() * inner, cy + sin(ang).toFloat() * inner),
                end = Offset(cx + cos(ang).toFloat() * outer, cy + sin(ang).toFloat() * outer),
                strokeWidth = if (c == 0) 2.2.dp.toPx() else 1.4.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        // Needle
        val needleAngle = Math.toRadians(270.0 + animated / Core.GAUGE_MAX_CENTS * (sweep / 2.0))
        val needleLen = r * 0.92f
        val tip = Offset(cx + cos(needleAngle).toFloat() * needleLen, cy + sin(needleAngle).toFloat() * needleLen)
        val needleColor = when {
            cents == null -> p.muted.copy(alpha = 0.55f)
            inTune -> p.mint
            animated < 0f -> p.amber
            else -> p.sky
        }
        if (cents != null) {
            drawLine(
                color = needleColor.copy(alpha = 0.25f),
                start = Offset(cx, cy),
                end = tip,
                strokeWidth = 10.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = needleColor,
                start = Offset(cx, cy),
                end = tip,
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        // Pivot
        drawCircle(color = p.cardDeep, radius = 10.dp.toPx(), center = Offset(cx, cy))
        drawCircle(
            color = if (cents != null) needleColor else p.muted,
            radius = 10.dp.toPx(),
            center = Offset(cx, cy),
            style = Stroke(width = 2.5.dp.toPx()),
        )
        drawCircle(color = if (cents != null) needleColor else p.muted, radius = 3.dp.toPx(), center = Offset(cx, cy))
    }
}
