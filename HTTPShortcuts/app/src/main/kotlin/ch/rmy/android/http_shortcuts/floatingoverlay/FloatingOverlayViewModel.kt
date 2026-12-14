package ch.rmy.android.http_shortcuts.floatingoverlay

import android.app.Application
import ch.rmy.android.framework.extensions.context
import ch.rmy.android.framework.viewmodel.BaseViewModel
import ch.rmy.android.http_shortcuts.R
import ch.rmy.android.http_shortcuts.data.domains.shortcuts.ShortcutId
import ch.rmy.android.http_shortcuts.data.domains.shortcuts.ShortcutRepository
import ch.rmy.android.http_shortcuts.data.models.Shortcut
import ch.rmy.android.http_shortcuts.data.settings.UserPreferences
import ch.rmy.android.http_shortcuts.extensions.toShortcutPlaceholder
import ch.rmy.android.http_shortcuts.utils.AppOverlayUtil
import ch.rmy.android.http_shortcuts.utils.LocaleHelper
import ch.rmy.android.http_shortcuts.utils.PermissionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

@HiltViewModel
class FloatingOverlayViewModel
@Inject
constructor(
    application: Application,
    private val store: FloatingOverlayStore,
    private val controller: FloatingOverlayController,
    private val shortcutRepository: ShortcutRepository,
    private val appOverlayUtil: AppOverlayUtil,
    private val permissionManager: PermissionManager,
    private val userPreferences: UserPreferences,
    private val localeHelper: LocaleHelper,
) : BaseViewModel<Unit, FloatingOverlayViewState>(application) {

    private var latestShortcuts: List<Shortcut> = emptyList()

    override suspend fun initialize(data: Unit): FloatingOverlayViewState {
        val (config, shortcuts) = monitorFlow(
            combine(store.config, shortcutRepository.observeShortcuts()) { config, shortcuts ->
                config to shortcuts
            },
            Dispatchers.Default,
        ) { (config, shortcuts) ->
            latestShortcuts = shortcuts
            updateViewState {
                buildViewState(
                    config = config,
                    shortcuts = shortcuts,
                    editingItem = editingItem?.let { currentEditing ->
                        config.items.find { it.shortcutId == currentEditing.item.shortcutId }?.let { updated ->
                            currentEditing.copy(item = updated)
                        }
                    },
                    showAddShortcutPicker = showAddShortcutPicker,
                    showQuickActionPicker = showQuickActionPicker,
                    showVoiceBridgeUrlDialog = showVoiceBridgeUrlDialog,
                )
            }
        }
        latestShortcuts = shortcuts
        return buildViewState(config = config, shortcuts = shortcuts)
    }

    fun refreshPermissions() = runAction {
        val canOverlay = appOverlayUtil.canDrawOverlays()
        val hasNotif = permissionManager.hasNotificationPermission()
        updateViewState {
            copy(
                canDrawOverlays = canOverlay,
                hasNotificationPermission = hasNotif,
            )
        }
        if (canOverlay && store.getConfig().serviceEnabled) {
            controller.syncServiceWithConfig()
        }
    }

    fun onRequestNotificationPermission() = runAction {
        val granted = permissionManager.requestNotificationPermissionIfNeeded()
        updateViewState {
            copy(hasNotificationPermission = granted)
        }
    }

    fun onLanguageSelected(language: String?) = runAction {
        userPreferences.language = language
        updateViewState {
            copy(selectedLanguage = language)
        }
        withContext(Dispatchers.Main) {
            localeHelper.applyLocale(language)
        }
        val currentEditingId = getCurrentViewState().editingItem?.item?.shortcutId
        updateViewState {
            buildViewState(
                config = store.getConfig(),
                shortcuts = latestShortcuts,
                editingItem = currentEditingId?.let { id ->
                    items.find { it.item.shortcutId == id }
                },
                showAddShortcutPicker = showAddShortcutPicker,
                showQuickActionPicker = showQuickActionPicker,
                showVoiceBridgeUrlDialog = showVoiceBridgeUrlDialog,
                showCertPinDialog = showCertPinDialog,
            )
        }
        controller.syncServiceWithConfig()
    }

    fun onServiceEnabledChanged(enabled: Boolean) = runAction {
        if (enabled && !appOverlayUtil.canDrawOverlays()) {
            showSnackbar(R.string.floating_overlay_need_overlay_permission)
            skipAction()
        }
        if (enabled && !permissionManager.hasNotificationPermission()) {
            permissionManager.requestNotificationPermissionIfNeeded()
        }
        if (enabled) {
            controller.startService()
        } else {
            controller.stopService()
        }
    }

    fun onBallsHiddenChanged(hidden: Boolean) = runAction {
        store.updateConfig { it.copy(ballsHidden = hidden) }
        controller.syncServiceWithConfig()
    }

    fun onDisplayModeChanged(mode: FloatingOverlayDisplayMode) = runAction {
        store.updateConfig { it.copy(displayMode = mode) }
        controller.syncServiceWithConfig()
    }

    fun onBallStyleChanged(style: FloatingBallStyle) = runAction {
        store.updateConfig { it.copy(ballStyle = style) }
        controller.syncServiceWithConfig()
    }

    fun onBallSizeChanged(sizeDp: Int) = runAction {
        store.updateConfig { it.copy(ballSizeDp = sizeDp) }
    }

    fun onBallAlphaChanged(alpha: Float) = runAction {
        store.updateConfig { it.copy(ballAlpha = alpha) }
    }

    fun onHapticFeedbackChanged(enabled: Boolean) = runAction {
        store.updateConfig { it.copy(hapticFeedback = enabled) }
    }

    fun onOpenVoiceBridgeUrlDialog() = runAction {
        updateViewState { copy(showVoiceBridgeUrlDialog = true) }
    }

    fun onDismissVoiceBridgeUrlDialog() = runAction {
        updateViewState { copy(showVoiceBridgeUrlDialog = false) }
    }

    fun onSaveVoiceBridgeUrl(url: String) = runAction {
        updateViewState { copy(showVoiceBridgeUrlDialog = false) }
        store.setVoiceBridgeUrl(url)
    }

    fun onOpenCertPinDialog() = runAction {
        updateViewState { copy(showCertPinDialog = true) }
    }

    fun onDismissCertPinDialog() = runAction {
        updateViewState { copy(showCertPinDialog = false) }
    }

    fun onSaveCertPin(raw: String) = runAction {
        updateViewState { copy(showCertPinDialog = false) }
        store.setVoiceBridgeCertSha256(raw)
    }

    fun onPhoneSaveDirPicked(uri: String, label: String) = runAction {
        store.setPhoneSaveDir(uri, label)
    }

    fun onClearPhoneSaveDir() = runAction {
        store.setPhoneSaveDir("", "")
    }

    fun onToggleBuiltInVoiceBridgeBall(enabled: Boolean) = runAction {
        if (enabled) {
            store.pinBuiltInVoiceBridge()
        } else {
            store.unpinShortcut(FloatingOverlayStore.BUILT_IN_VOICE_BRIDGE_ID)
        }
        controller.syncServiceWithConfig()
    }

    fun onOpenAddShortcutPicker() = runAction {
        updateViewState { copy(showAddShortcutPicker = true) }
    }

    fun onDismissAddShortcutPicker() = runAction {
        updateViewState { copy(showAddShortcutPicker = false) }
    }

    fun onShortcutSelectedToPin(shortcutId: ShortcutId) = runAction {
        updateViewState { copy(showAddShortcutPicker = false) }
        val shortcut = latestShortcuts.find { it.id == shortcutId } ?: skipAction()
        store.pinShortcut(shortcut)
        controller.syncServiceWithConfig()
    }

    fun onOpenQuickActionPicker() = runAction {
        updateViewState { copy(showQuickActionPicker = true) }
    }

    fun onDismissQuickActionPicker() = runAction {
        updateViewState { copy(showQuickActionPicker = false) }
    }

    fun onQuickActionShortcutSelected(shortcutId: ShortcutId?) = runAction {
        updateViewState { copy(showQuickActionPicker = false) }
        store.updateConfig { it.copy(imageViewerQuickActionShortcutId = shortcutId) }
    }

    fun onItemClicked(itemState: FloatingOverlayViewState.BoundShortcutItemState) = runAction {
        updateViewState { copy(editingItem = itemState) }
    }

    fun onDismissItemEditor() = runAction {
        updateViewState { copy(editingItem = null) }
    }

    fun onSaveItemEdit(
        shortcutId: ShortcutId,
        actionMode: FloatingBallActionMode,
        customLabel: String,
        useShortcutIcon: Boolean,
        backgroundColorHex: String,
        enabled: Boolean,
    ) = runAction {
        updateViewState { copy(editingItem = null) }
        store.updateItem(shortcutId) { current ->
            current.copy(
                actionMode = actionMode,
                customLabel = customLabel.trim(),
                useShortcutIcon = useShortcutIcon,
                backgroundColorHex = backgroundColorHex,
                enabled = enabled,
            )
        }
        controller.syncServiceWithConfig()
    }

    fun onRemoveItem(shortcutId: ShortcutId) = runAction {
        updateViewState { copy(editingItem = null) }
        store.unpinShortcut(shortcutId)
        controller.syncServiceWithConfig()
    }

    private fun buildViewState(
        config: FloatingOverlayConfig,
        shortcuts: List<Shortcut>,
        editingItem: FloatingOverlayViewState.BoundShortcutItemState? = null,
        showAddShortcutPicker: Boolean = false,
        showQuickActionPicker: Boolean = false,
        showVoiceBridgeUrlDialog: Boolean = false,
        showCertPinDialog: Boolean = false,
    ): FloatingOverlayViewState {
        val shortcutsById = shortcuts.associateBy { it.id }
        val localizedContext = localeHelper.createLocalizedContext(context)
        val builtInTitle = localizedContext.getString(R.string.voice_bridge_title)
        val boundStates = config.items.map { item ->
            if (item.shortcutId == FloatingOverlayStore.BUILT_IN_VOICE_BRIDGE_ID) {
                FloatingOverlayViewState.BoundShortcutItemState(
                    item = item,
                    shortcutName = builtInTitle,
                    shortcutExists = true,
                    isBuiltIn = true,
                )
            } else {
                val shortcut = shortcutsById[item.shortcutId]
                FloatingOverlayViewState.BoundShortcutItemState(
                    item = item,
                    shortcutName = shortcut?.name?.ifBlank { item.shortcutId } ?: item.shortcutId,
                    shortcutExists = shortcut != null,
                )
            }
        }
        val pinnedIds = config.items.map { it.shortcutId }.toSet()
        val allPlaceholders = shortcuts.map { it.toShortcutPlaceholder() }
        val unpinnedPlaceholders = shortcuts
            .filter { it.id !in pinnedIds }
            .map { it.toShortcutPlaceholder() }
        val inferredUrl = FloatingOverlayUtils.inferVoiceBridgeUrl(shortcuts.map { it.url })

        return FloatingOverlayViewState(
            canDrawOverlays = appOverlayUtil.canDrawOverlays(),
            hasNotificationPermission = permissionManager.hasNotificationPermission(),
            selectedLanguage = FloatingOverlayUtils.normalizeQuickLanguageSelection(userPreferences.language),
            serviceEnabled = config.serviceEnabled,
            ballsHidden = config.ballsHidden,
            displayMode = config.displayMode,
            ballStyle = config.ballStyle,
            ballSizeDp = config.ballSizeDp,
            ballAlpha = config.ballAlpha,
            hapticFeedback = config.hapticFeedback,
            hubLabel = config.hubLabel,
            imageViewerQuickActionShortcutId = config.imageViewerQuickActionShortcutId,
            voiceBridgeUrl = config.voiceBridgeUrl,
            voiceBridgeCertSha256 = config.voiceBridgeCertSha256,
            inferredVoiceBridgeUrl = inferredUrl,
            phoneSaveDirUri = config.phoneSaveDirUri,
            phoneSaveDirLabel = config.phoneSaveDirLabel,
            isBuiltInVoiceBridgePinned = config.items.any {
                it.shortcutId == FloatingOverlayStore.BUILT_IN_VOICE_BRIDGE_ID && it.enabled
            },
            items = boundStates,
            availableShortcutsToPin = unpinnedPlaceholders,
            allShortcuts = allPlaceholders,
            editingItem = editingItem,
            showAddShortcutPicker = showAddShortcutPicker,
            showQuickActionPicker = showQuickActionPicker,
            showVoiceBridgeUrlDialog = showVoiceBridgeUrlDialog,
            showCertPinDialog = showCertPinDialog,
        )
    }
}
