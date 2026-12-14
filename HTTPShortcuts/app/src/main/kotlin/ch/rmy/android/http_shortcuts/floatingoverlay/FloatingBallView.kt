package ch.rmy.android.http_shortcuts.floatingoverlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import ch.rmy.android.http_shortcuts.icons.ShortcutIcon
import ch.rmy.android.http_shortcuts.utils.IconUtil
import kotlin.math.abs

class FloatingBallView(
    context: Context,
    private val windowManager: WindowManager,
    private val onClick: () -> Unit,
    private val onPositionSettled: (dockRight: Boolean, yFraction: Float) -> Unit,
) : FrameLayout(context) {

    private val orbCanvas = OrbCanvasView(context)
    private val iconView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        visibility = View.GONE
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val shadowPadPx: Int = dp(10f)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var snapAnimator: ValueAnimator? = null
    private var rippleAnimator: ValueAnimator? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var ballSizePx: Int = dp(48f)

    private var labelText: String = ""
    private var showCanvasGlyph: Boolean = true
    private var accentColor: Int = Color.parseColor("#3B82F6")
    private var fgColor: Int = Color.WHITE
    private var ballAlpha: Float = 0.92f
    private var ballStyle: FloatingBallStyle = FloatingBallStyle.GLASS_DARK
    private var glyphKind: FloatingOverlayUtils.FloatingGlyphKind = FloatingOverlayUtils.FloatingGlyphKind.TEXT
    private var isExpanded: Boolean = false
    private var rippleProgress: Float = 0f

    private val idleDimRunnable = Runnable {
        animate()
            .alpha(IDLE_DIM_ALPHA)
            .setDuration(360L)
            .start()
    }

    init {
        clipChildren = false
        clipToPadding = false
        addView(
            orbCanvas,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER),
        )
        addView(
            iconView,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        setupTouchListener()
    }

    fun applyStyle(
        label: String,
        shortcutIcon: ShortcutIcon?,
        useShortcutIcon: Boolean,
        backgroundColorHex: String,
        textColorHex: String,
        sizeDp: Int,
        ballAlpha: Float,
        actionMode: FloatingBallActionMode = FloatingBallActionMode.SILENT_TRIGGER,
        ballStyle: FloatingBallStyle = FloatingBallStyle.GLASS_DARK,
        isHub: Boolean = false,
        isExpanded: Boolean = false,
    ) {
        this.ballSizePx = dp(sizeDp.toFloat())
        this.ballAlpha = ballAlpha.coerceIn(0.25f, 1.0f)
        this.accentColor = parseColorOrDefault(backgroundColorHex, Color.parseColor("#3B82F6"))
        this.fgColor = parseColorOrDefault(textColorHex, Color.WHITE)
        this.labelText = label
        this.ballStyle = ballStyle
        this.isExpanded = isExpanded
        this.glyphKind = FloatingOverlayUtils.resolveGlyphKind(
            label = label,
            actionMode = actionMode,
            isHub = isHub,
        )

        var usingIcon = false
        if (useShortcutIcon && shortcutIcon != null) {
            val icon = IconUtil.getIcon(context, shortcutIcon)
            if (icon != null) {
                usingIcon = true
                val iconSize = (ballSizePx * 0.56f).toInt()
                iconView.layoutParams = LayoutParams(iconSize, iconSize, Gravity.CENTER)
                iconView.visibility = View.VISIBLE
                iconView.setImageIcon(icon)
            }
        }
        if (!usingIcon) {
            iconView.visibility = View.GONE
        }
        this.showCanvasGlyph = !usingIcon
        orbCanvas.invalidate()
        scheduleIdleDim()
    }

    fun attachOrUpdate(dockRight: Boolean, yFraction: Float) {
        val windowSizePx = ballSizePx + shadowPadPx * 2
        val (screenW, screenH) = getScreenDimensions()
        val edgeMargin = dp(10f)
        val targetX = if (dockRight) {
            (screenW - ballSizePx - edgeMargin - shadowPadPx).coerceAtLeast(-shadowPadPx)
        } else {
            edgeMargin - shadowPadPx
        }
        val minY = dp(48f) - shadowPadPx
        val maxY = (screenH - ballSizePx - dp(48f) - shadowPadPx).coerceAtLeast(minY)
        val targetY = ((screenH * yFraction).toInt() - shadowPadPx).coerceIn(minY, maxY)

        val existing = layoutParams
        if (existing == null || parent == null) {
            val lp = WindowManager.LayoutParams(
                windowSizePx,
                windowSizePx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = targetX
                y = targetY
            }
            layoutParams = lp
            windowManager.addView(this, lp)
            scheduleIdleDim()
        } else {
            existing.width = windowSizePx
            existing.height = windowSizePx
            existing.x = targetX
            existing.y = targetY
            try {
                windowManager.updateViewLayout(this, existing)
            } catch (_: Exception) {
            }
        }
    }

    fun detach() {
        mainHandler.removeCallbacks(idleDimRunnable)
        snapAnimator?.cancel()
        snapAnimator = null
        rippleAnimator?.cancel()
        rippleAnimator = null
        if (parent != null) {
            try {
                windowManager.removeViewImmediate(this)
            } catch (_: Exception) {
            }
        }
        layoutParams = null
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(idleDimRunnable)
        super.onDetachedFromWindow()
    }

    private fun wakeUpOpacity() {
        mainHandler.removeCallbacks(idleDimRunnable)
        animate().cancel()
        alpha = 1.0f
    }

    private fun scheduleIdleDim() {
        mainHandler.removeCallbacks(idleDimRunnable)
        if (!isExpanded) {
            mainHandler.postDelayed(idleDimRunnable, IDLE_DIM_DELAY_MS)
        }
    }

    private fun playTapRipple() {
        rippleAnimator?.cancel()
        rippleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                rippleProgress = anim.animatedValue as Float
                orbCanvas.invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    rippleProgress = 0f
                    orbCanvas.invalidate()
                }
            })
            start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchListener() {
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false

        setOnTouchListener { _, event ->
            val lp = layoutParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    wakeUpOpacity()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                    orbCanvas.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80L).start()
                    iconView.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80L).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        orbCanvas.animate().scaleX(1.06f).scaleY(1.06f).setDuration(110L).start()
                        iconView.animate().scaleX(1.06f).scaleY(1.06f).setDuration(110L).start()
                    }
                    if (dragging) {
                        val (screenW, screenH) = getScreenDimensions()
                        val minX = -shadowPadPx
                        val maxX = (screenW - ballSizePx - shadowPadPx).coerceAtLeast(minX)
                        val minY = dp(24f) - shadowPadPx
                        val maxY = (screenH - ballSizePx - dp(24f) - shadowPadPx).coerceAtLeast(minY)
                        lp.x = (startX + dx).coerceIn(minX, maxX)
                        lp.y = (startY + dy).coerceIn(minY, maxY)
                        try {
                            windowManager.updateViewLayout(this, lp)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    orbCanvas.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(OvershootInterpolator(1.5f))
                        .start()
                    iconView.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(OvershootInterpolator(1.5f))
                        .start()

                    if (!dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                        playTapRipple()
                        onClick()
                    } else if (dragging) {
                        snapToEdge(lp)
                    }
                    scheduleIdleDim()
                    true
                }
                else -> false
            }
        }
    }

    private fun snapToEdge(lp: WindowManager.LayoutParams) {
        val (screenW, screenH) = getScreenDimensions()
        val orbCenterX = lp.x + shadowPadPx + ballSizePx / 2
        val dockRight = orbCenterX >= screenW / 2
        val edgeMargin = dp(10f)
        val targetX = if (dockRight) {
            (screenW - ballSizePx - edgeMargin - shadowPadPx).coerceAtLeast(-shadowPadPx)
        } else {
            edgeMargin - shadowPadPx
        }
        val yFraction = ((lp.y + shadowPadPx).toFloat() / screenH.coerceAtLeast(1)).coerceIn(0.05f, 0.92f)

        snapAnimator?.cancel()
        var cancelled = false
        snapAnimator = ValueAnimator.ofInt(lp.x, targetX).apply {
            duration = 230L
            interpolator = OvershootInterpolator(0.75f)
            addUpdateListener { anim ->
                lp.x = anim.animatedValue as Int
                if (parent != null) {
                    try {
                        windowManager.updateViewLayout(this@FloatingBallView, lp)
                    } catch (_: Exception) {
                    }
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        onPositionSettled(dockRight, yFraction)
                    }
                }
            })
            start()
        }
    }

    @Suppress("DEPRECATION")
    private fun getScreenDimensions(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = context.resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun parseColorOrDefault(hex: String, defaultColor: Int): Int =
        try {
            Color.parseColor(hex)
        } catch (_: Exception) {
            defaultColor
        }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics,
        ).toInt()

    private inner class OrbCanvasView(context: Context) : View(context) {
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            FloatingOrbRenderer.drawOrb(
                canvas = canvas,
                cx = width * 0.5f,
                cy = height * 0.5f,
                radius = ballSizePx * 0.5f,
                density = resources.displayMetrics.density,
                accentColor = accentColor,
                fgColor = fgColor,
                alphaFactor = ballAlpha,
                style = ballStyle,
                glyphKind = glyphKind,
                label = labelText,
                showGlyph = showCanvasGlyph,
                isExpanded = isExpanded,
                rippleProgress = rippleProgress,
                shadowEnabled = true,
            )
        }
    }

    companion object {
        private const val IDLE_DIM_DELAY_MS = 3500L
        private const val IDLE_DIM_ALPHA = 0.78f
    }
}
