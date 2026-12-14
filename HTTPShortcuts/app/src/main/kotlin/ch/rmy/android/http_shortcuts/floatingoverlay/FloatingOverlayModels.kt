package ch.rmy.android.http_shortcuts.floatingoverlay

import ch.rmy.android.http_shortcuts.data.domains.shortcuts.ShortcutId

enum class FloatingBallActionMode {
    SILENT_TRIGGER,
    IMAGE_VIEWER,
    WEB_PAGE,
}

enum class FloatingOverlayDisplayMode {
    MULTIPLE_BALLS,
    EXPANDABLE_HUB,
}

enum class FloatingBallStyle {
    GLASS_DARK,
    VIBRANT_ORB,
    MINIMAL_RING,
}

data class FloatingBallItem(
    val shortcutId: ShortcutId,
    val actionMode: FloatingBallActionMode = FloatingBallActionMode.SILENT_TRIGGER,
    val customLabel: String = "",
    val useShortcutIcon: Boolean = false,
    val backgroundColorHex: String = "#1E293B",
    val textColorHex: String = "#FFFFFF",
    val dockRight: Boolean = true,
    val yFraction: Float = 0.45f,
    val enabled: Boolean = true,
)

data class FloatingOverlayConfig(
    val serviceEnabled: Boolean = false,
    val ballsHidden: Boolean = false,
    val displayMode: FloatingOverlayDisplayMode = FloatingOverlayDisplayMode.MULTIPLE_BALLS,
    val ballStyle: FloatingBallStyle = FloatingBallStyle.GLASS_DARK,
    val ballSizeDp: Int = 48,
    val ballAlpha: Float = 0.92f,
    val hapticFeedback: Boolean = true,
    val hubLabel: String = "⚡",
    val hubDockRight: Boolean = true,
    val hubYFraction: Float = 0.45f,
    val imageViewerQuickActionShortcutId: ShortcutId? = null,
    val voiceBridgeUrl: String = "",
    val voiceBridgeCertSha256: String = "",
    val phoneSaveDirUri: String = "",
    val phoneSaveDirLabel: String = "",
    val items: List<FloatingBallItem> = emptyList(),
)
