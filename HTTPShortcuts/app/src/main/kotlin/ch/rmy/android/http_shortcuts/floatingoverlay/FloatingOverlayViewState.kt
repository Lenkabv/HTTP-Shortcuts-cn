package ch.rmy.android.http_shortcuts.floatingoverlay

import androidx.compose.runtime.Stable
import ch.rmy.android.http_shortcuts.data.domains.shortcuts.ShortcutId
import ch.rmy.android.http_shortcuts.data.dtos.ShortcutPlaceholder

@Stable
data class FloatingOverlayViewState(
    val canDrawOverlays: Boolean,
    val hasNotificationPermission: Boolean,
    val selectedLanguage: String?,
    val serviceEnabled: Boolean,
    val ballsHidden: Boolean,
    val displayMode: FloatingOverlayDisplayMode,
    val ballStyle: FloatingBallStyle,
    val ballSizeDp: Int,
    val ballAlpha: Float,
    val hapticFeedback: Boolean,
    val hubLabel: String,
    val imageViewerQuickActionShortcutId: ShortcutId?,
    val voiceBridgeUrl: String,
    val voiceBridgeCertSha256: String,
    val inferredVoiceBridgeUrl: String?,
    val phoneSaveDirUri: String,
    val phoneSaveDirLabel: String,
    val isBuiltInVoiceBridgePinned: Boolean,
    val items: List<BoundShortcutItemState>,
    val availableShortcutsToPin: List<ShortcutPlaceholder>,
    val allShortcuts: List<ShortcutPlaceholder>,
    val editingItem: BoundShortcutItemState? = null,
    val showAddShortcutPicker: Boolean = false,
    val showQuickActionPicker: Boolean = false,
    val showVoiceBridgeUrlDialog: Boolean = false,
    val showCertPinDialog: Boolean = false,
) {
    @Stable
    data class BoundShortcutItemState(
        val item: FloatingBallItem,
        val shortcutName: String,
        val shortcutExists: Boolean,
        val isBuiltIn: Boolean = false,
    )
}
