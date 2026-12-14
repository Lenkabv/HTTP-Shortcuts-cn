package ch.rmy.android.http_shortcuts.floatingoverlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.VibrationEffect
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import ch.rmy.android.framework.extensions.context
import ch.rmy.android.http_shortcuts.R
import ch.rmy.android.http_shortcuts.activities.main.MainActivity
import ch.rmy.android.http_shortcuts.data.domains.shortcuts.ShortcutId
import ch.rmy.android.http_shortcuts.data.domains.shortcuts.ShortcutRepository
import ch.rmy.android.http_shortcuts.data.models.Shortcut
import ch.rmy.android.http_shortcuts.extensions.getSafeName
import ch.rmy.android.http_shortcuts.notifications.NotificationChannelIds
import ch.rmy.android.http_shortcuts.notifications.NotificationChannelManager
import ch.rmy.android.http_shortcuts.utils.AppOverlayUtil
import ch.rmy.android.http_shortcuts.utils.LocaleHelper
import ch.rmy.android.http_shortcuts.utils.VibrationUtil
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@AndroidEntryPoint
class FloatingOverlayService : LifecycleService() {

    @Inject
    lateinit var store: FloatingOverlayStore

    @Inject
    lateinit var shortcutRepository: ShortcutRepository

    @Inject
    lateinit var runner: FloatingShortcutRunner

    @Inject
    lateinit var notificationChannelManager: NotificationChannelManager

    @Inject
    lateinit var appOverlayUtil: AppOverlayUtil

    @Inject
    lateinit var vibrationUtil: VibrationUtil

    @Inject
    lateinit var localeHelper: LocaleHelper

    private val windowManager: WindowManager by lazy {
        getSystemService<WindowManager>()!!
    }

    private val ballViews = linkedMapOf<ShortcutId, FloatingBallView>()
    private var hubBallView: FloatingBallView? = null
    private var hubMenuView: LinearLayout? = null
    private var hubMenuExpanded = false

    private var imageViewerOverlay: FloatingImageViewerOverlay? = null
    private var latestConfig: FloatingOverlayConfig = FloatingOverlayConfig()
    private var latestShortcutsById: Map<ShortcutId, Shortcut> = emptyMap()
    private var channelsCreated = false

    override fun onCreate() {
        super.onCreate()
        imageViewerOverlay = FloatingImageViewerOverlay(
            context = this,
            windowManager = windowManager,
            scope = lifecycleScope,
            runner = runner,
            localizedContextProvider = { localeHelper.createLocalizedContext(this) },
            onHapticPulse = { triggerHapticPulse() },
            onDismissed = { renderOverlay() },
        )

        lifecycleScope.launch {
            combine(store.config, shortcutRepository.observeShortcuts()) { config, shortcuts ->
                config to shortcuts.associateBy { it.id }
            }.collect { (config, shortcutsMap) ->
                latestConfig = config
                latestShortcutsById = shortcutsMap
                if (!config.serviceEnabled || !appOverlayUtil.canDrawOverlays()) {
                    clearAllFloatingViews()
                    ServiceCompat.stopForeground(this@FloatingOverlayService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    startOrUpdateForeground(config)
                    renderOverlay()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_TOGGLE_VISIBILITY -> {
                hubMenuExpanded = false
                store.updateConfig { it.copy(ballsHidden = !it.ballsHidden) }
            }
            ACTION_STOP -> {
                store.updateConfig { it.copy(serviceEnabled = false) }
                clearAllFloatingViews()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val config = store.getConfig()
                if (!config.serviceEnabled || !appOverlayUtil.canDrawOverlays()) {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                startOrUpdateForeground(config)
                renderOverlay()
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (latestConfig.serviceEnabled && appOverlayUtil.canDrawOverlays()) {
            startOrUpdateForeground(latestConfig)
            renderOverlay()
        }
    }

    override fun onDestroy() {
        imageViewerOverlay?.dismiss(notifyListener = false)
        imageViewerOverlay = null
        clearAllFloatingViews()
        super.onDestroy()
    }

    private fun startOrUpdateForeground(config: FloatingOverlayConfig) {
        if (!channelsCreated) {
            notificationChannelManager.createChannels()
            channelsCreated = true
        }
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(config),
            foregroundType,
        )
    }

    private fun buildNotification(config: FloatingOverlayConfig): Notification {
        val localized = localeHelper.createLocalizedContext(this)
        val activeCount = config.items.count(::isItemActive)
        val statusText = if (config.ballsHidden) {
            localized.getString(R.string.floating_overlay_notification_hidden)
        } else {
            localized.getString(R.string.floating_overlay_notification_active, activeCount)
        }

        val toggleIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, FloatingOverlayService::class.java).setAction(ACTION_TOGGLE_VISIBILITY),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, FloatingOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            MainActivity.IntentBuilder().build(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val toggleLabel = if (config.ballsHidden) {
            localized.getString(R.string.floating_overlay_action_show)
        } else {
            localized.getString(R.string.floating_overlay_action_hide)
        }

        return NotificationCompat.Builder(context, NotificationChannelIds.FLOATING_OVERLAY)
            .setContentTitle(localized.getString(R.string.floating_overlay_notification_title))
            .setContentText(statusText)
            .setSmallIcon(R.drawable.ic_app_icon_small)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setContentIntent(openAppIntent)
            .addAction(0, toggleLabel, toggleIntent)
            .addAction(0, localized.getString(R.string.floating_overlay_action_stop), stopIntent)
            .build()
    }

    private fun renderOverlay() {
        val config = latestConfig
        if (!config.serviceEnabled || config.ballsHidden || !appOverlayUtil.canDrawOverlays() || imageViewerOverlay?.isShowing == true) {
            clearAllFloatingViews()
            return
        }

        val enabledItems = config.items.filter(::isItemActive)
        if (enabledItems.isEmpty()) {
            clearAllFloatingViews()
            return
        }

        when (config.displayMode) {
            FloatingOverlayDisplayMode.MULTIPLE_BALLS -> {
                detachHubViews()
                val activeIds = enabledItems.map { it.shortcutId }.toSet()
                val removedIds = ballViews.keys.filter { it !in activeIds }
                removedIds.forEach { id ->
                    ballViews.remove(id)?.detach()
                }
                enabledItems.forEach { item ->
                    val isBuiltIn = item.shortcutId == FloatingOverlayStore.BUILT_IN_VOICE_BRIDGE_ID
                    val shortcut = if (isBuiltIn) {
                        null
                    } else {
                        latestShortcutsById[item.shortcutId] ?: return@forEach
                    }
                    val ball = ballViews.getOrPut(item.shortcutId) {
                        FloatingBallView(
                            context = this,
                            windowManager = windowManager,
                            onClick = {
                                latestConfig.items.find { it.shortcutId == item.shortcutId }?.let(::handleBallClick)
                            },
                            onPositionSettled = { dockRight, yFraction ->
                                store.updateItemPosition(item.shortcutId, dockRight, yFraction)
                            },
                        )
                    }
                    val fallbackLabel = if (isBuiltIn) {
                        "🎤"
                    } else {
                        shortcut!!.getSafeName(this).take(2)
                    }
                    val label = item.customLabel.ifBlank { fallbackLabel }
                    ball.applyStyle(
                        label = label,
                        shortcutIcon = shortcut?.icon,
                        useShortcutIcon = if (isBuiltIn) false else item.useShortcutIcon,
                        backgroundColorHex = item.backgroundColorHex,
                        textColorHex = item.textColorHex,
                        sizeDp = config.ballSizeDp,
                        ballAlpha = config.ballAlpha,
                        actionMode = item.actionMode,
                        ballStyle = config.ballStyle,
                        isHub = false,
                        isExpanded = false,
                    )
                    ball.attachOrUpdate(item.dockRight, item.yFraction)
                }
            }
            FloatingOverlayDisplayMode.EXPANDABLE_HUB -> {
                detachMultipleBalls()
                val hub = hubBallView ?: FloatingBallView(
                    context = this,
                    windowManager = windowManager,
                    onClick = {
                        triggerHapticPulse()
                        hubMenuExpanded = !hubMenuExpanded
                        applyHubBallStyle(hubBallView, latestConfig)
                        renderHubMenu(latestConfig, latestConfig.items.filter(::isItemActive))
                    },
                    onPositionSettled = { dockRight, yFraction ->
                        store.updateHubPosition(dockRight, yFraction)
                    },
                ).also { hubBallView = it }

                applyHubBallStyle(hub, config)
                hub.attachOrUpdate(config.hubDockRight, config.hubYFraction)
                renderHubMenu(config, enabledItems)
            }
        }
    }

    private fun applyHubBallStyle(hub: FloatingBallView?, config: FloatingOverlayConfig) {
        hub?.applyStyle(
            label = config.hubLabel.ifBlank { "⚡" },
            shortcutIcon = null,
            useShortcutIcon = false,
            backgroundColorHex = "#3B82F6",
            textColorHex = "#FFFFFF",
            sizeDp = config.ballSizeDp,
            ballAlpha = config.ballAlpha,
            actionMode = FloatingBallActionMode.SILENT_TRIGGER,
            ballStyle = config.ballStyle,
            isHub = true,
            isExpanded = hubMenuExpanded,
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun renderHubMenu(config: FloatingOverlayConfig, items: List<FloatingBallItem>) {
        detachHubMenu()
        if (!hubMenuExpanded || items.isEmpty()) {
            return
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#F00B1220"))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            alpha = 0f
            scaleX = 0.92f
            scaleY = 0.92f
        }

        items.forEachIndexed { index, item ->
            val isBuiltIn = item.shortcutId == FloatingOverlayStore.BUILT_IN_VOICE_BRIDGE_ID
            val shortcut = if (isBuiltIn) {
                null
            } else {
                latestShortcutsById[item.shortcutId] ?: return@forEachIndexed
            }
            val titleText = if (isBuiltIn) {
                localeHelper.createLocalizedContext(this@FloatingOverlayService).getString(R.string.voice_bridge_title)
            } else {
                shortcut!!.getSafeName(this@FloatingOverlayService)
            }
            val fallbackLabel = if (isBuiltIn) "🎤" else titleText.take(2)
            val badgeLabel = item.customLabel.ifBlank { fallbackLabel }
            val accentColor = parseColorOrDefault(item.backgroundColorHex, Color.parseColor("#3B82F6"))
            val glyphKind = FloatingOverlayUtils.resolveGlyphKind(
                label = badgeLabel,
                actionMode = item.actionMode,
                isHub = false,
            )

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(14), dp(8))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor("#18FFFFFF"))
                    setStroke(dp(1), Color.parseColor("#18FFFFFF"))
                }
                setOnClickListener {
                    hubMenuExpanded = false
                    detachHubMenu()
                    applyHubBallStyle(hubBallView, latestConfig)
                    handleBallClick(item)
                }
            }

            val badgeSize = dp(28)
            val badgeView = object : View(this) {
                override fun onDraw(canvas: Canvas) {
                    FloatingOrbRenderer.drawOrb(
                        canvas = canvas,
                        cx = width * 0.5f,
                        cy = height * 0.5f,
                        radius = width * 0.48f,
                        density = resources.displayMetrics.density,
                        accentColor = accentColor,
                        fgColor = Color.WHITE,
                        alphaFactor = 1.0f,
                        style = config.ballStyle,
                        glyphKind = glyphKind,
                        label = badgeLabel,
                        showGlyph = true,
                        isExpanded = false,
                        rippleProgress = 0f,
                        shadowEnabled = false,
                    )
                }
            }
            val labelView = TextView(this).apply {
                text = titleText
                setTextColor(Color.parseColor("#F8FAFC"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                maxLines = 1
            }

            row.addView(badgeView, LinearLayout.LayoutParams(badgeSize, badgeSize))
            row.addView(
                labelView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginStart = dp(10)
                },
            )

            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            if (index > 0) {
                lp.topMargin = dp(6)
            }
            container.addView(row, lp)
        }

        container.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                val hub = hubBallView
                if (hub != null && hub.parent != null) {
                    val loc = IntArray(2)
                    hub.getLocationOnScreen(loc)
                    val rx = event.rawX
                    val ry = event.rawY
                    if (rx >= loc[0] && rx <= loc[0] + hub.width && ry >= loc[1] && ry <= loc[1] + hub.height) {
                        return@setOnTouchListener false
                    }
                }
                hubMenuExpanded = false
                detachHubMenu()
                applyHubBallStyle(hubBallView, latestConfig)
                return@setOnTouchListener true
            }
            false
        }

        val (screenW, screenH) = getScreenDimensions()
        val ballSizePx = dp(config.ballSizeDp)
        val anchorY = (screenH * config.hubYFraction).toInt().coerceIn(dp(48), (screenH - dp(190)).coerceAtLeast(dp(48)))
        val menuLp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (config.hubDockRight) {
                (screenW - ballSizePx - dp(196)).coerceAtLeast(dp(12))
            } else {
                ballSizePx + dp(18)
            }
            y = anchorY
        }

        windowManager.addView(container, menuLp)
        hubMenuView = container
        container.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140L).start()
    }

    private fun handleBallClick(item: FloatingBallItem) {
        triggerHapticPulse()
        when (item.actionMode) {
            FloatingBallActionMode.SILENT_TRIGGER -> {
                lifecycleScope.launch {
                    val result = runner.executeSilent(item.shortcutId)
                    withContext(Dispatchers.Main) {
                        when (result) {
                            is FloatingShortcutRunner.SilentResult.Success -> {
                                Toast.makeText(this@FloatingOverlayService, result.message, Toast.LENGTH_SHORT).show()
                            }
                            is FloatingShortcutRunner.SilentResult.Error -> {
                                Toast.makeText(this@FloatingOverlayService, result.message, Toast.LENGTH_LONG).show()
                            }
                            is FloatingShortcutRunner.SilentResult.FallbackLaunched -> Unit
                        }
                    }
                }
            }
            FloatingBallActionMode.IMAGE_VIEWER -> {
                val config = latestConfig
                val shortcut = latestShortcutsById[item.shortcutId]
                val title = shortcut?.getSafeName(this) ?: item.customLabel
                val quickId = config.imageViewerQuickActionShortcutId
                    ?.takeIf { it in latestShortcutsById }
                val quickItem = quickId?.let { id -> config.items.find { it.shortcutId == id } }
                val quickLabel = quickItem?.customLabel?.takeIf { it.isNotBlank() }
                    ?: quickId?.let { id -> latestShortcutsById[id]?.getSafeName(this)?.take(4) }

                clearAllFloatingViews()
                imageViewerOverlay?.show(
                    shortcutId = item.shortcutId,
                    title = title,
                    quickActionShortcutId = quickId,
                    quickActionLabel = quickLabel,
                )
            }
            FloatingBallActionMode.WEB_PAGE -> {
                lifecycleScope.launch {
                    val isBuiltIn = item.shortcutId == FloatingOverlayStore.BUILT_IN_VOICE_BRIDGE_ID
                    val localized = localeHelper.createLocalizedContext(this@FloatingOverlayService)
                    val targetUrl = if (isBuiltIn) {
                        latestConfig.voiceBridgeUrl.ifBlank {
                            FloatingOverlayUtils.inferVoiceBridgeUrl(latestShortcutsById.values.map { it.url }).orEmpty()
                        }
                    } else {
                        FloatingOverlayUtils.normalizeWebUrl(runner.resolveUrl(item.shortcutId).orEmpty())
                    }
                    val pageTitle = if (isBuiltIn) {
                        localized.getString(R.string.voice_bridge_title)
                    } else {
                        latestShortcutsById[item.shortcutId]?.getSafeName(this@FloatingOverlayService) ?: item.customLabel
                    }
                    withContext(Dispatchers.Main) {
                        try {
                            val webIntent = VoiceBridgeWebActivity.createIntent(
                                context = this@FloatingOverlayService,
                                url = targetUrl,
                                title = pageTitle,
                                isBuiltIn = isBuiltIn,
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            startActivity(webIntent)
                        } catch (e: Exception) {
                            Toast.makeText(
                                this@FloatingOverlayService,
                                e.message ?: localized.getString(R.string.error_not_supported),
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                }
            }
        }
    }

    private fun isItemActive(item: FloatingBallItem): Boolean =
        item.enabled && (item.shortcutId == FloatingOverlayStore.BUILT_IN_VOICE_BRIDGE_ID || item.shortcutId in latestShortcutsById)

    private fun triggerHapticPulse() {
        if (!latestConfig.hapticFeedback) {
            return
        }
        val vibrator = vibrationUtil.getVibrator() ?: return
        try {
            vibrator.vibrate(VibrationEffect.createOneShot(24L, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
        }
    }

    private fun clearAllFloatingViews() {
        detachMultipleBalls()
        detachHubViews()
    }

    private fun detachMultipleBalls() {
        ballViews.values.forEach(FloatingBallView::detach)
        ballViews.clear()
    }

    private fun detachHubViews() {
        hubBallView?.detach()
        hubBallView = null
        detachHubMenu()
    }

    private fun detachHubMenu() {
        hubMenuExpanded = false
        val menu = hubMenuView ?: return
        hubMenuView = null
        try {
            windowManager.removeViewImmediate(menu)
        } catch (_: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun getScreenDimensions(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun parseColorOrDefault(hex: String, defaultColor: Int): Int =
        try {
            Color.parseColor(hex)
        } catch (_: Exception) {
            defaultColor
        }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()

    companion object {
        private const val NOTIFICATION_ID = 8
        const val ACTION_TOGGLE_VISIBILITY = "ch.rmy.android.http_shortcuts.floatingoverlay.TOGGLE_VISIBILITY"
        const val ACTION_STOP = "ch.rmy.android.http_shortcuts.floatingoverlay.STOP"
    }
}
