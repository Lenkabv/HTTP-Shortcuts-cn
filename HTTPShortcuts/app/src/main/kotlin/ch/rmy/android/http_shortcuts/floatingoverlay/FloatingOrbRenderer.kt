package ch.rmy.android.http_shortcuts.floatingoverlay

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import ch.rmy.android.http_shortcuts.floatingoverlay.FloatingOverlayUtils.FloatingGlyphKind
import kotlin.math.roundToInt

object FloatingOrbRenderer {

    fun drawOrb(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        density: Float,
        accentColor: Int,
        fgColor: Int,
        alphaFactor: Float,
        style: FloatingBallStyle,
        glyphKind: FloatingGlyphKind,
        label: String,
        showGlyph: Boolean,
        isExpanded: Boolean,
        rippleProgress: Float,
        shadowEnabled: Boolean,
    ) {
        if (radius <= 1f) return
        val clampedAlpha = alphaFactor.coerceIn(0.25f, 1.0f)

        if (shadowEnabled) {
            drawShadows(canvas, cx, cy, radius, density, accentColor, clampedAlpha)
        }

        drawBody(canvas, cx, cy, radius, density, accentColor, clampedAlpha, style)

        if (rippleProgress in 0.001f..0.999f) {
            drawRipple(canvas, cx, cy, radius, density, accentColor, rippleProgress)
        }

        if (showGlyph) {
            val glyphAlpha = clampedAlpha.coerceAtLeast(0.86f)
            val shadowOffset = 0.9f * density
            drawGlyph(
                canvas = canvas,
                cx = cx,
                cy = cy + shadowOffset,
                radius = radius,
                density = density,
                color = withAlpha(Color.BLACK, 0.32f * glyphAlpha),
                glyphKind = glyphKind,
                label = label,
                isExpanded = isExpanded,
            )
            drawGlyph(
                canvas = canvas,
                cx = cx,
                cy = cy,
                radius = radius,
                density = density,
                color = withAlpha(fgColor, glyphAlpha),
                glyphKind = glyphKind,
                label = label,
                isExpanded = isExpanded,
            )
        }
    }

    private fun drawShadows(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        density: Float,
        accentColor: Int,
        alphaFactor: Float,
    ) {
        val ambientRadius = radius * 1.34f
        val ambientCy = cy + 2.4f * density
        val ambientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                ambientCy,
                ambientRadius,
                intArrayOf(
                    withAlpha(accentColor, 0.24f * alphaFactor),
                    withAlpha(accentColor, 0.08f * alphaFactor),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0.45f, 0.76f, 1.0f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, ambientCy, ambientRadius, ambientPaint)

        val contactRadius = radius * 1.10f
        val contactCy = cy + 3.0f * density
        val contactPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                contactCy,
                contactRadius,
                intArrayOf(
                    withAlpha(Color.BLACK, 0.42f * alphaFactor),
                    withAlpha(Color.BLACK, 0.14f * alphaFactor),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0.55f, 0.82f, 1.0f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, contactCy, contactRadius, contactPaint)
    }

    private fun drawBody(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        density: Float,
        accentColor: Int,
        alphaFactor: Float,
        style: FloatingBallStyle,
    ) {
        when (style) {
            FloatingBallStyle.GLASS_DARK -> {
                val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        cx,
                        cy - radius,
                        cx,
                        cy + radius,
                        withAlpha(Color.parseColor("#182235"), 0.93f * alphaFactor),
                        withAlpha(Color.parseColor("#0B101B"), 0.90f * alphaFactor),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawCircle(cx, cy, radius, basePaint)

                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        cx,
                        cy + radius * 0.30f,
                        radius * 1.02f,
                        intArrayOf(
                            withAlpha(accentColor, 0.48f * alphaFactor),
                            withAlpha(accentColor, 0.16f * alphaFactor),
                            Color.TRANSPARENT,
                        ),
                        floatArrayOf(0f, 0.58f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawCircle(cx, cy, radius, glowPaint)

                drawSpecularHighlight(canvas, cx, cy, radius, 0.22f * alphaFactor)

                val outerContrast = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = 0.75f * density
                    color = withAlpha(Color.BLACK, 0.26f * alphaFactor)
                }
                canvas.drawCircle(cx, cy, radius - strokeHalf(outerContrast), outerContrast)

                val rimWidth = (1.3f * density).coerceAtLeast(1.5f)
                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = rimWidth
                    shader = LinearGradient(
                        cx - radius,
                        cy - radius,
                        cx + radius,
                        cy + radius,
                        withAlpha(Color.WHITE, 0.52f * alphaFactor),
                        withAlpha(accentColor, 0.62f * alphaFactor),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawCircle(cx, cy, radius - rimWidth * 0.5f, rimPaint)
            }

            FloatingBallStyle.VIBRANT_ORB -> {
                val topColor = blendColor(accentColor, Color.WHITE, 0.24f)
                val bottomColor = blendColor(accentColor, Color.BLACK, 0.26f)
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        cx - radius * 0.5f,
                        cy - radius,
                        cx + radius * 0.5f,
                        cy + radius,
                        intArrayOf(
                            withAlpha(topColor, alphaFactor),
                            withAlpha(accentColor, alphaFactor),
                            withAlpha(bottomColor, alphaFactor),
                        ),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawCircle(cx, cy, radius, fillPaint)

                drawSpecularHighlight(canvas, cx, cy, radius, 0.25f * alphaFactor)

                val rimWidth = (1.25f * density).coerceAtLeast(1.4f)
                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = rimWidth
                    shader = LinearGradient(
                        cx - radius,
                        cy - radius,
                        cx + radius,
                        cy + radius,
                        withAlpha(Color.WHITE, 0.58f * alphaFactor),
                        withAlpha(Color.WHITE, 0.14f * alphaFactor),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawCircle(cx, cy, radius - rimWidth * 0.5f, rimPaint)
            }

            FloatingBallStyle.MINIMAL_RING -> {
                val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(Color.parseColor("#0F172A"), 0.82f * alphaFactor)
                }
                canvas.drawCircle(cx, cy, radius, centerPaint)

                val subtleSheen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        cx,
                        cy - radius * 0.35f,
                        radius,
                        withAlpha(Color.WHITE, 0.10f * alphaFactor),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawCircle(cx, cy, radius, subtleSheen)

                val ringWidth = (2.3f * density).coerceAtLeast(2.5f)
                val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = ringWidth
                    color = withAlpha(accentColor, alphaFactor.coerceAtLeast(0.86f))
                }
                canvas.drawCircle(cx, cy, radius - ringWidth * 0.5f, ringPaint)

                val innerRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = 0.7f * density
                    color = withAlpha(Color.WHITE, 0.26f * alphaFactor)
                }
                canvas.drawCircle(cx, cy, radius - ringWidth - 0.5f * density, innerRim)
            }
        }
    }

    private fun drawSpecularHighlight(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        topAlpha: Float,
    ) {
        val clipPath = Path().apply {
            addCircle(cx, cy, radius * 0.96f, Path.Direction.CW)
        }
        val highlightRect = RectF(
            cx - radius * 0.76f,
            cy - radius * 0.95f,
            cx + radius * 0.76f,
            cy - radius * 0.04f,
        )
        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cx,
                highlightRect.top,
                cx,
                highlightRect.bottom,
                withAlpha(Color.WHITE, topAlpha),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawOval(highlightRect, sheenPaint)
        canvas.restore()
    }

    private fun drawRipple(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        density: Float,
        accentColor: Int,
        progress: Float,
    ) {
        val fade = (1f - progress).coerceIn(0f, 1f)
        val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(Color.WHITE, 0.22f * fade)
        }
        canvas.drawCircle(cx, cy, radius * 0.95f, flashPaint)

        val ringRadius = radius * (0.45f + 0.65f * progress)
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (2.2f * density) * fade.coerceAtLeast(0.2f)
            color = withAlpha(blendColor(accentColor, Color.WHITE, 0.35f), 0.75f * fade)
        }
        canvas.drawCircle(cx, cy, ringRadius, ringPaint)
    }

    private fun drawGlyph(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        density: Float,
        color: Int,
        glyphKind: FloatingGlyphKind,
        label: String,
        isExpanded: Boolean,
    ) {
        val u = radius * 0.44f
        val stroke = (radius * 0.125f).coerceAtLeast(1.7f * density)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }

        if (glyphKind == FloatingGlyphKind.HUB && isExpanded) {
            val crossR = u * 0.54f
            canvas.drawLine(cx - crossR, cy - crossR, cx + crossR, cy + crossR, strokePaint)
            canvas.drawLine(cx + crossR, cy - crossR, cx - crossR, cy + crossR, strokePaint)
            return
        }

        when (glyphKind) {
            FloatingGlyphKind.EYE -> {
                val eyePath = Path().apply {
                    moveTo(cx - u * 0.98f, cy)
                    quadTo(cx, cy - u * 0.92f, cx + u * 0.98f, cy)
                    quadTo(cx, cy + u * 0.92f, cx - u * 0.98f, cy)
                    close()
                }
                canvas.drawPath(eyePath, strokePaint)
                canvas.drawCircle(cx, cy, u * 0.30f, fillPaint)
            }

            FloatingGlyphKind.ENTER -> {
                val enterPath = Path().apply {
                    moveTo(cx + u * 0.66f, cy - u * 0.56f)
                    lineTo(cx + u * 0.66f, cy + u * 0.04f)
                    quadTo(cx + u * 0.66f, cy + u * 0.28f, cx + u * 0.40f, cy + u * 0.28f)
                    lineTo(cx - u * 0.64f, cy + u * 0.28f)
                }
                canvas.drawPath(enterPath, strokePaint)

                val headPath = Path().apply {
                    moveTo(cx - u * 0.24f, cy - u * 0.12f)
                    lineTo(cx - u * 0.68f, cy + u * 0.28f)
                    lineTo(cx - u * 0.24f, cy + u * 0.68f)
                }
                canvas.drawPath(headPath, strokePaint)
            }

            FloatingGlyphKind.MIC -> {
                val capsule = RectF(
                    cx - u * 0.28f,
                    cy - u * 0.84f,
                    cx + u * 0.28f,
                    cy + u * 0.08f,
                )
                canvas.drawRoundRect(capsule, u * 0.28f, u * 0.28f, strokePaint)

                val cradle = RectF(
                    cx - u * 0.58f,
                    cy - u * 0.46f,
                    cx + u * 0.58f,
                    cy + u * 0.40f,
                )
                canvas.drawArc(cradle, 0f, 180f, false, strokePaint)
                canvas.drawLine(cx, cy + u * 0.40f, cx, cy + u * 0.78f, strokePaint)
                canvas.drawLine(cx - u * 0.36f, cy + u * 0.78f, cx + u * 0.36f, cy + u * 0.78f, strokePaint)
            }

            FloatingGlyphKind.UNDO -> {
                val headPath = Path().apply {
                    moveTo(cx - u * 0.34f, cy - u * 0.70f)
                    lineTo(cx - u * 0.68f, cy - u * 0.34f)
                    lineTo(cx - u * 0.34f, cy + u * 0.02f)
                }
                canvas.drawPath(headPath, strokePaint)

                val arcRect = RectF(
                    cx - u * 0.14f,
                    cy - u * 0.34f,
                    cx + u * 0.72f,
                    cy + u * 0.52f,
                )
                val bodyPath = Path().apply {
                    moveTo(cx - u * 0.64f, cy - u * 0.34f)
                    lineTo(cx + u * 0.28f, cy - u * 0.34f)
                    arcTo(arcRect, -90f, 180f, false)
                    lineTo(cx - u * 0.44f, cy + u * 0.52f)
                }
                canvas.drawPath(bodyPath, strokePaint)
            }

            FloatingGlyphKind.HUB -> {
                val offset = u * 0.42f
                val size = u * 0.34f
                val corner = size * 0.45f
                val centers = arrayOf(
                    -offset to -offset,
                    offset to -offset,
                    -offset to offset,
                    offset to offset,
                )
                centers.forEach { (dx, dy) ->
                    val rect = RectF(
                        cx + dx - size,
                        cy + dy - size,
                        cx + dx + size,
                        cy + dy + size,
                    )
                    canvas.drawRoundRect(rect, corner, corner, fillPaint)
                }
            }

            FloatingGlyphKind.TEXT -> {
                val textToDraw = label.trim().ifEmpty { "⚡" }
                val textFactor = when {
                    textToDraw.length <= 1 -> 0.86f
                    textToDraw.length == 2 -> 0.64f
                    textToDraw.length == 3 -> 0.50f
                    else -> 0.42f
                }
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textSize = (radius * textFactor).coerceAtLeast(10f * density)
                    textAlign = Paint.Align.LEFT
                }
                val bounds = Rect()
                textPaint.getTextBounds(textToDraw, 0, textToDraw.length, bounds)
                canvas.drawText(
                    textToDraw,
                    cx - bounds.exactCenterX(),
                    cy - bounds.exactCenterY(),
                    textPaint,
                )
            }
        }
    }

    private fun strokeHalf(paint: Paint): Float = paint.strokeWidth * 0.5f

    fun withAlpha(color: Int, alphaFraction: Float): Int {
        val baseAlpha = Color.alpha(color) / 255f
        val finalAlpha = (baseAlpha * alphaFraction.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return Color.argb(finalAlpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    fun blendColor(fromColor: Int, toColor: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val inv = 1f - t
        val r = (Color.red(fromColor) * inv + Color.red(toColor) * t).roundToInt().coerceIn(0, 255)
        val g = (Color.green(fromColor) * inv + Color.green(toColor) * t).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(fromColor) * inv + Color.blue(toColor) * t).roundToInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(fromColor), r, g, b)
    }
}
