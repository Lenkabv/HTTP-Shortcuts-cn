package ch.rmy.android.http_shortcuts.floatingoverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import ch.rmy.android.http_shortcuts.R
import ch.rmy.android.http_shortcuts.data.domains.shortcuts.ShortcutId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FloatingImageViewerOverlay(
    private val context: Context,
    private val windowManager: WindowManager,
    private val scope: CoroutineScope,
    private val runner: FloatingShortcutRunner,
    private val localizedContextProvider: () -> Context = { context },
    private val onHapticPulse: () -> Unit,
    private val onDismissed: () -> Unit,
) {
    private var rootView: FrameLayout? = null
    private var imageView: ZoomableOverlayImageView? = null
    private var progressBar: ProgressBar? = null
    private var errorContainer: LinearLayout? = null
    private var errorTextView: TextView? = null
    private var refreshButton: TextView? = null
    private var quickActionButton: TextView? = null

    private var activeShortcutId: ShortcutId? = null
    private var quickActionShortcutId: ShortcutId? = null
    private var fetchJob: Job? = null
    private var quickActionJob: Job? = null
    private var currentBitmap: Bitmap? = null

    val isShowing: Boolean
        get() = rootView != null

    fun show(
        shortcutId: ShortcutId,
        title: String,
        quickActionShortcutId: ShortcutId?,
        quickActionLabel: String?,
    ) {
        dismiss(notifyListener = false)

        val uiContext = localizedContextProvider()
        this.activeShortcutId = shortcutId
        this.quickActionShortcutId = quickActionShortcutId

        val root = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    dismiss()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(Color.parseColor("#E60B0F19"))
            isFocusableInTouchMode = true
            requestFocus()
        }

        val viewer = ZoomableOverlayImageView(context).apply {
            onSingleTapOutsideImage = { dismiss() }
        }
        imageView = viewer
        root.addView(
            viewer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ).apply {
                topMargin = dp(64)
                bottomMargin = dp(74)
            },
        )

        val spinner = ProgressBar(context).apply {
            visibility = View.GONE
        }
        progressBar = spinner
        root.addView(
            spinner,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )

        val errBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(16), dp(20), dp(16))
            background = pillDrawable("#CC1E293B", radiusDp = 16f, strokeColor = "#40FFFFFF")
            visibility = View.GONE
        }
        val errText = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
        }
        val retryBtn = createPillButton(uiContext.getString(R.string.floating_overlay_retry), "#2563EB") {
            reload()
        }.apply {
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            lp.topMargin = dp(12)
            layoutParams = lp
        }
        errBox.addView(errText)
        errBox.addView(retryBtn)
        errorContainer = errBox
        errorTextView = errText
        root.addView(
            errBox,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ).apply {
                marginStart = dp(24)
                marginEnd = dp(24)
            },
        )

        val topBar = buildTopBar(uiContext, title)
        val topBarParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP,
        ).apply {
            topMargin = getStatusBarHeight() + dp(10)
            marginStart = dp(12)
            marginEnd = dp(12)
        }
        root.addView(topBar, topBarParams)

        val bottomBar = buildBottomBar(uiContext, quickActionShortcutId, quickActionLabel)
        val bottomBarParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply {
            bottomMargin = getNavBarHeight() + dp(14)
            marginStart = dp(12)
            marginEnd = dp(12)
        }
        root.addView(bottomBar, bottomBarParams)

        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        windowManager.addView(root, layoutParams)
        rootView = root
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(150L).start()
        reload()
    }

    fun dismiss(notifyListener: Boolean = true) {
        fetchJob?.cancel()
        fetchJob = null
        quickActionJob?.cancel()
        quickActionJob = null

        val view = rootView
        rootView = null
        imageView?.setImageBitmap(null)
        imageView = null
        progressBar = null
        errorContainer = null
        errorTextView = null
        refreshButton = null
        quickActionButton = null

        if (view != null) {
            try {
                windowManager.removeViewImmediate(view)
            } catch (_: Exception) {
            }
        }
        currentBitmap?.let { bmp ->
            if (!bmp.isRecycled) {
                bmp.recycle()
            }
        }
        currentBitmap = null
        activeShortcutId = null
        if (notifyListener) {
            onDismissed()
        }
    }

    private fun buildTopBar(uiContext: Context, title: String): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(8), dp(8))
            background = pillDrawable("#D90B1220", radiusDp = 26f, strokeColor = "#2EFFFFFF")
        }

        val titleView = TextView(context).apply {
            text = title
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }

        val closeSize = dp(34)
        val closeBtn = TextView(context).apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#26FFFFFF"))
            }
            setOnClickListener { dismiss() }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(closeSize, closeSize).apply {
                marginStart = dp(6)
            }
        }

        bar.addView(titleView)
        bar.addView(closeBtn)
        return bar
    }

    private fun buildBottomBar(
        uiContext: Context,
        quickActionShortcutId: ShortcutId?,
        quickActionLabel: String?,
    ): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = pillDrawable("#D90B1220", radiusDp = 28f, strokeColor = "#2EFFFFFF")
        }

        val refreshBtn = createPillButton(uiContext.getString(R.string.floating_overlay_refresh), "#2563EB") {
            onHapticPulse()
            reload()
        }
        refreshButton = refreshBtn

        val resetBtn = createPillButton(uiContext.getString(R.string.floating_overlay_reset_zoom), "#26FFFFFF") {
            imageView?.resetZoom()
        }.apply {
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            lp.marginStart = dp(8)
            layoutParams = lp
        }

        bar.addView(refreshBtn)
        bar.addView(resetBtn)

        if (!quickActionShortcutId.isNullOrEmpty()) {
            val label = quickActionLabel?.takeIf { it.isNotBlank() }
                ?: uiContext.getString(R.string.floating_overlay_quick_action_default)
            val quickBtn = createPillButton(label, "#059669") {
                onHapticPulse()
                triggerQuickAction(quickActionShortcutId)
            }.apply {
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
                lp.marginStart = dp(8)
                layoutParams = lp
            }
            quickActionButton = quickBtn
            bar.addView(quickBtn)
        }

        return bar
    }

    private fun reload() {
        val shortcutId = activeShortcutId ?: return
        fetchJob?.cancel()
        progressBar?.visibility = View.VISIBLE
        errorContainer?.visibility = View.GONE
        refreshButton?.isEnabled = false
        refreshButton?.alpha = 0.6f

        fetchJob = scope.launch {
            val result = runner.fetchImage(shortcutId, "full")
            withContext(Dispatchers.Main) {
                if (!isShowing) {
                    if (result is FloatingShortcutRunner.ImageResult.Success && !result.bitmap.isRecycled) {
                        result.bitmap.recycle()
                    }
                    return@withContext
                }
                progressBar?.visibility = View.GONE
                refreshButton?.isEnabled = true
                refreshButton?.alpha = 1f

                when (result) {
                    is FloatingShortcutRunner.ImageResult.Success -> {
                        val old = currentBitmap
                        currentBitmap = result.bitmap
                        imageView?.setImageBitmap(result.bitmap)
                        if (old != null && old !== result.bitmap && !old.isRecycled) {
                            old.recycle()
                        }
                    }
                    is FloatingShortcutRunner.ImageResult.Error -> {
                        errorTextView?.text = result.message
                        errorContainer?.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun triggerQuickAction(shortcutId: ShortcutId) {
        val btn = quickActionButton ?: return
        if (quickActionJob?.isActive == true) {
            return
        }
        btn.isEnabled = false
        btn.alpha = 0.6f
        quickActionJob = scope.launch {
            val result = runner.executeSilent(shortcutId)
            withContext(Dispatchers.Main) {
                btn.isEnabled = true
                btn.alpha = 1f
                when (result) {
                    is FloatingShortcutRunner.SilentResult.Success -> {
                        Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                    }
                    is FloatingShortcutRunner.SilentResult.Error -> {
                        Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                    }
                    is FloatingShortcutRunner.SilentResult.FallbackLaunched -> Unit
                }
            }
        }
    }

    private fun createPillButton(
        text: String,
        bgColorHex: String,
        onClick: () -> Unit,
    ): TextView =
        TextView(context).apply {
            this.text = text
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = pillDrawable(bgColorHex, radiusDp = 16f)
            setOnClickListener { onClick() }
        }

    private fun pillDrawable(
        fillColorHex: String,
        radiusDp: Float,
        strokeColor: String? = null,
    ): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillColorHex))
            if (strokeColor != null) {
                setStroke(dp(1), Color.parseColor(strokeColor))
            }
        }

    @Suppress("DEPRECATION")
    private fun getStatusBarHeight(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            return metrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())
                .top
        }
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else dp(24)
    }

    @Suppress("DEPRECATION")
    private fun getNavBarHeight(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            return metrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())
                .bottom
        }
        val resId = context.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else dp(16)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics,
        ).toInt()
}
