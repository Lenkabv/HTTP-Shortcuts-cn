package ch.rmy.android.http_shortcuts.floatingoverlay

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ch.rmy.android.framework.extensions.showToast
import ch.rmy.android.http_shortcuts.R
import ch.rmy.android.http_shortcuts.components.SelectDialog
import ch.rmy.android.http_shortcuts.components.SelectDialogEntry
import ch.rmy.android.http_shortcuts.components.SettingsButton
import ch.rmy.android.http_shortcuts.components.SettingsGroup
import ch.rmy.android.http_shortcuts.components.SettingsSelection
import ch.rmy.android.http_shortcuts.components.SettingsSwitch
import ch.rmy.android.http_shortcuts.components.ShortcutPickerDialog
import ch.rmy.android.http_shortcuts.components.SimpleScaffold
import ch.rmy.android.http_shortcuts.components.Spacing
import ch.rmy.android.http_shortcuts.components.ToolbarIcon
import ch.rmy.android.http_shortcuts.components.bindViewModel
import ch.rmy.android.http_shortcuts.utils.PickDirectoryContract
import kotlin.math.roundToInt

private val PRESET_COLORS = listOf(
    "#3B82F6",
    "#10B981",
    "#8B5CF6",
    "#F59E0B",
    "#EC4899",
    "#06B6D4",
    "#64748B",
)

@Composable
fun FloatingOverlayScreen() {
    val (viewModel, state) = bindViewModel<FloatingOverlayViewState, FloatingOverlayViewModel>()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showSaveDirOptions by remember { mutableStateOf(false) }

    val pickSaveDirectory = rememberLauncherForActivityResult(PickDirectoryContract) { resolveUri ->
        val pickedUri = resolveUri(context.contentResolver) ?: return@rememberLauncherForActivityResult
        val label = VoiceBridgeFileManager.describeTreeUri(context, pickedUri)
        viewModel.onPhoneSaveDirPicked(pickedUri.toString(), label)
        context.showToast(context.getString(R.string.voice_bridge_save_dir_updated, label))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    SimpleScaffold(
        viewState = state,
        title = stringResource(R.string.title_floating_overlay),
        actions = {
            ToolbarIcon(
                painterResource(R.drawable.outline_add_24),
                contentDescription = stringResource(R.string.floating_overlay_add_shortcut),
                onClick = viewModel::onOpenAddShortcutPicker,
            )
        },
    ) { viewState ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = Spacing.BIG),
        ) {
            SettingsGroup(title = stringResource(R.string.floating_overlay_group_service)) {
                SettingsSelection(
                    icon = painterResource(R.drawable.outline_language_24),
                    title = stringResource(R.string.settings_language),
                    selectedKey = viewState.selectedLanguage,
                    items = listOf(
                        null to stringResource(R.string.language_default),
                        "zh-rCN" to stringResource(R.string.language_chinese),
                        "en" to stringResource(R.string.language_english),
                    ),
                    onItemSelected = viewModel::onLanguageSelected,
                )

                SettingsButton(
                    icon = painterResource(R.drawable.outline_layers_24),
                    title = stringResource(R.string.floating_overlay_permission_title),
                    subtitle = if (viewState.canDrawOverlays) {
                        stringResource(R.string.floating_overlay_permission_granted)
                    } else {
                        stringResource(R.string.floating_overlay_permission_missing)
                    },
                    onClick = {
                        try {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                                    .setData("package:${context.packageName}".toUri()),
                            )
                        } catch (_: ActivityNotFoundException) {
                            context.showToast(R.string.error_not_supported)
                        }
                    },
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    SettingsButton(
                        icon = painterResource(R.drawable.outline_info_24),
                        title = stringResource(R.string.floating_overlay_notification_permission_title),
                        subtitle = if (viewState.hasNotificationPermission) {
                            stringResource(R.string.floating_overlay_permission_granted)
                        } else {
                            stringResource(R.string.floating_overlay_notification_permission_missing)
                        },
                        onClick = viewModel::onRequestNotificationPermission,
                    )
                }

                SettingsSwitch(
                    icon = painterResource(R.drawable.outline_power_settings_new_24),
                    title = stringResource(R.string.floating_overlay_enable_service),
                    subtitle = stringResource(R.string.floating_overlay_enable_service_summary),
                    checked = viewState.serviceEnabled,
                    onCheckedChanged = viewModel::onServiceEnabledChanged,
                )

                if (viewState.serviceEnabled) {
                    SettingsSwitch(
                        icon = painterResource(
                            if (viewState.ballsHidden) R.drawable.outline_visibility_off_24 else R.drawable.outline_visibility_24,
                        ),
                        title = stringResource(R.string.floating_overlay_hide_balls),
                        subtitle = stringResource(R.string.floating_overlay_hide_balls_summary),
                        checked = viewState.ballsHidden,
                        onCheckedChanged = viewModel::onBallsHiddenChanged,
                    )
                }
            }

            SettingsGroup(title = stringResource(R.string.floating_overlay_group_appearance)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.MEDIUM, vertical = Spacing.SMALL)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(vertical = 12.dp, horizontal = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.floating_overlay_live_preview),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val previewCanvasSize = (viewState.ballSizeDp + 16).dp
                        FloatingOrbPreview(
                            accentColorHex = "#3B82F6",
                            label = "👁",
                            actionMode = FloatingBallActionMode.IMAGE_VIEWER,
                            ballStyle = viewState.ballStyle,
                            alphaFactor = viewState.ballAlpha,
                            size = previewCanvasSize,
                        )
                        FloatingOrbPreview(
                            accentColorHex = "#10B981",
                            label = "↵",
                            actionMode = FloatingBallActionMode.SILENT_TRIGGER,
                            ballStyle = viewState.ballStyle,
                            alphaFactor = viewState.ballAlpha,
                            size = previewCanvasSize,
                        )
                        FloatingOrbPreview(
                            accentColorHex = "#8B5CF6",
                            label = "🎤",
                            actionMode = FloatingBallActionMode.WEB_PAGE,
                            ballStyle = viewState.ballStyle,
                            alphaFactor = viewState.ballAlpha,
                            size = previewCanvasSize,
                        )
                    }
                }

                SettingsSelection(
                    icon = painterResource(R.drawable.outline_layers_24),
                    title = stringResource(R.string.floating_overlay_ball_style),
                    selectedKey = viewState.ballStyle,
                    items = listOf(
                        FloatingBallStyle.GLASS_DARK to stringResource(R.string.floating_overlay_style_glass),
                        FloatingBallStyle.VIBRANT_ORB to stringResource(R.string.floating_overlay_style_vibrant),
                        FloatingBallStyle.MINIMAL_RING to stringResource(R.string.floating_overlay_style_ring),
                    ),
                    onItemSelected = viewModel::onBallStyleChanged,
                )

                SettingsSelection(
                    icon = painterResource(R.drawable.outline_grid_view_24),
                    title = stringResource(R.string.floating_overlay_display_mode),
                    selectedKey = viewState.displayMode,
                    items = listOf(
                        FloatingOverlayDisplayMode.MULTIPLE_BALLS to stringResource(R.string.floating_overlay_mode_multiple),
                        FloatingOverlayDisplayMode.EXPANDABLE_HUB to stringResource(R.string.floating_overlay_mode_hub),
                    ),
                    onItemSelected = viewModel::onDisplayModeChanged,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.MEDIUM, vertical = Spacing.SMALL),
                ) {
                    Text(
                        text = stringResource(R.string.floating_overlay_ball_size, viewState.ballSizeDp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Slider(
                        value = viewState.ballSizeDp.toFloat(),
                        onValueChange = { viewModel.onBallSizeChanged(it.roundToInt()) },
                        valueRange = 38f..76f,
                    )

                    Text(
                        text = stringResource(R.string.floating_overlay_ball_opacity, (viewState.ballAlpha * 100).roundToInt()),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Slider(
                        value = viewState.ballAlpha,
                        onValueChange = viewModel::onBallAlphaChanged,
                        valueRange = 0.25f..1.0f,
                    )
                }

                SettingsSwitch(
                    icon = painterResource(R.drawable.outline_touch_app_24),
                    title = stringResource(R.string.floating_overlay_haptic_feedback),
                    checked = viewState.hapticFeedback,
                    onCheckedChanged = viewModel::onHapticFeedbackChanged,
                )
            }

            SettingsGroup(title = stringResource(R.string.floating_overlay_group_image_viewer)) {
                val quickShortcutName = viewState.allShortcuts
                    .find { it.id == viewState.imageViewerQuickActionShortcutId }
                    ?.name
                    ?: stringResource(R.string.floating_overlay_quick_action_none)

                SettingsButton(
                    icon = painterResource(R.drawable.outline_play_arrow_24),
                    title = stringResource(R.string.floating_overlay_quick_action_title),
                    subtitle = quickShortcutName,
                    onClick = viewModel::onOpenQuickActionPicker,
                )
            }

            SettingsGroup(title = stringResource(R.string.floating_overlay_group_voice_bridge)) {
                val effectiveVoiceUrl = viewState.voiceBridgeUrl.ifBlank { viewState.inferredVoiceBridgeUrl.orEmpty() }
                val urlSubtitle = when {
                    viewState.voiceBridgeUrl.isNotBlank() -> viewState.voiceBridgeUrl
                    !viewState.inferredVoiceBridgeUrl.isNullOrBlank() -> stringResource(
                        R.string.voice_bridge_url_inferred_subtitle,
                        viewState.inferredVoiceBridgeUrl,
                    )
                    else -> stringResource(R.string.voice_bridge_url_empty_subtitle)
                }

                SettingsButton(
                    icon = painterResource(R.drawable.outline_link_24),
                    title = stringResource(R.string.voice_bridge_url_label),
                    subtitle = urlSubtitle,
                    onClick = viewModel::onOpenVoiceBridgeUrlDialog,
                )

                val pinSubtitle = if (viewState.voiceBridgeCertSha256.isNotBlank()) {
                    stringResource(
                        R.string.voice_bridge_cert_pin_configured_subtitle,
                        FloatingOverlayUtils.formatCertSha256Short(viewState.voiceBridgeCertSha256),
                    )
                } else {
                    stringResource(R.string.voice_bridge_cert_pin_empty_subtitle)
                }

                SettingsButton(
                    icon = painterResource(R.drawable.outline_lock_24),
                    title = stringResource(R.string.voice_bridge_cert_pin_title),
                    subtitle = pinSubtitle,
                    onClick = viewModel::onOpenCertPinDialog,
                )

                SettingsButton(
                    icon = painterResource(R.drawable.outline_folder_24),
                    title = stringResource(R.string.voice_bridge_save_dir_title),
                    subtitle = viewState.phoneSaveDirLabel.ifBlank {
                        stringResource(R.string.voice_bridge_save_dir_default)
                    },
                    onClick = {
                        if (viewState.phoneSaveDirUri.isBlank()) {
                            try {
                                pickSaveDirectory.launch(null)
                            } catch (_: ActivityNotFoundException) {
                                context.showToast(R.string.error_not_supported)
                            }
                        } else {
                            showSaveDirOptions = true
                        }
                    },
                )

                SettingsButton(
                    icon = painterResource(R.drawable.outline_web_asset_24),
                    title = stringResource(R.string.voice_bridge_open_now),
                    subtitle = stringResource(R.string.voice_bridge_open_now_summary),
                    onClick = {
                        context.startActivity(
                            VoiceBridgeWebActivity.createIntent(
                                context = context,
                                url = effectiveVoiceUrl,
                            ),
                        )
                    },
                )

                SettingsSwitch(
                    icon = painterResource(R.drawable.outline_touch_app_24),
                    title = stringResource(R.string.voice_bridge_pin_ball),
                    subtitle = stringResource(R.string.voice_bridge_pin_ball_summary),
                    checked = viewState.isBuiltInVoiceBridgePinned,
                    onCheckedChanged = viewModel::onToggleBuiltInVoiceBridgeBall,
                )
            }

            SettingsGroup(title = stringResource(R.string.floating_overlay_group_bound_shortcuts)) {
                if (viewState.items.isEmpty()) {
                    Text(
                        text = stringResource(R.string.floating_overlay_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Spacing.MEDIUM, vertical = Spacing.SMALL),
                    )
                } else {
                    viewState.items.forEach { entry ->
                        val modeLabel = when (entry.item.actionMode) {
                            FloatingBallActionMode.IMAGE_VIEWER -> stringResource(R.string.floating_overlay_action_mode_image)
                            FloatingBallActionMode.WEB_PAGE -> stringResource(R.string.floating_overlay_action_mode_web)
                            FloatingBallActionMode.SILENT_TRIGGER -> stringResource(R.string.floating_overlay_action_mode_silent)
                        }
                        ListItem(
                            modifier = Modifier.clickable { viewModel.onItemClicked(entry) },
                            leadingContent = {
                                val fallback = if (entry.isBuiltIn) "🎤" else entry.shortcutName.take(2)
                                FloatingOrbPreview(
                                    accentColorHex = entry.item.backgroundColorHex,
                                    label = entry.item.customLabel.ifBlank { fallback },
                                    actionMode = entry.item.actionMode,
                                    ballStyle = viewState.ballStyle,
                                    alphaFactor = 1.0f,
                                    size = 44.dp,
                                )
                            },
                            headlineContent = { Text(entry.shortcutName) },
                            supportingContent = {
                                Text(
                                    if (entry.shortcutExists) {
                                        modeLabel
                                    } else {
                                        stringResource(R.string.floating_overlay_shortcut_missing)
                                    },
                                )
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(
                                        checked = entry.item.enabled,
                                        onCheckedChange = { checked ->
                                            viewModel.onSaveItemEdit(
                                                shortcutId = entry.item.shortcutId,
                                                actionMode = entry.item.actionMode,
                                                customLabel = entry.item.customLabel,
                                                useShortcutIcon = entry.item.useShortcutIcon,
                                                backgroundColorHex = entry.item.backgroundColorHex,
                                                enabled = checked,
                                            )
                                        },
                                    )
                                    IconButton(onClick = { viewModel.onRemoveItem(entry.item.shortcutId) }) {
                                        Icon(
                                            painter = painterResource(R.drawable.outline_delete_24),
                                            contentDescription = stringResource(R.string.dialog_delete),
                                        )
                                    }
                                }
                            },
                        )
                        HorizontalDivider()
                    }
                }

                SettingsButton(
                    icon = painterResource(R.drawable.outline_add_24),
                    title = stringResource(R.string.floating_overlay_add_shortcut),
                    onClick = viewModel::onOpenAddShortcutPicker,
                )
            }
        }
    }

    state?.editingItem?.let { editing ->
        EditFloatingBallDialog(
            itemState = editing,
            onSave = { mode, label, useIcon, colorHex, enabled ->
                viewModel.onSaveItemEdit(
                    shortcutId = editing.item.shortcutId,
                    actionMode = mode,
                    customLabel = label,
                    useShortcutIcon = useIcon,
                    backgroundColorHex = colorHex,
                    enabled = enabled,
                )
            },
            onDelete = { viewModel.onRemoveItem(editing.item.shortcutId) },
            onDismiss = viewModel::onDismissItemEditor,
        )
    }

    if (state?.showAddShortcutPicker == true) {
        if (state.availableShortcutsToPin.isEmpty()) {
            AlertDialog(
                onDismissRequest = viewModel::onDismissAddShortcutPicker,
                title = { Text(stringResource(R.string.floating_overlay_add_shortcut)) },
                text = { Text(stringResource(R.string.floating_overlay_no_more_shortcuts)) },
                confirmButton = {
                    TextButton(onClick = viewModel::onDismissAddShortcutPicker) {
                        Text(stringResource(R.string.dialog_ok))
                    }
                },
            )
        } else {
            ShortcutPickerDialog(
                title = stringResource(R.string.floating_overlay_add_shortcut),
                shortcuts = state.availableShortcutsToPin,
                onShortcutSelected = viewModel::onShortcutSelectedToPin,
                onDismissRequested = viewModel::onDismissAddShortcutPicker,
            )
        }
    }

    if (state?.showQuickActionPicker == true) {
        SelectDialog(
            title = stringResource(R.string.floating_overlay_quick_action_title),
            onDismissRequest = viewModel::onDismissQuickActionPicker,
        ) { horizontalPadding ->
            SelectDialogEntry(
                horizontalPadding = horizontalPadding,
                label = stringResource(R.string.floating_overlay_quick_action_none),
                checked = state.imageViewerQuickActionShortcutId == null,
                useRadios = true,
                onClick = { viewModel.onQuickActionShortcutSelected(null) },
            )
            state.allShortcuts.forEach { shortcut ->
                SelectDialogEntry(
                    horizontalPadding = horizontalPadding,
                    label = shortcut.name,
                    checked = shortcut.id == state.imageViewerQuickActionShortcutId,
                    useRadios = true,
                    shortcutIcon = shortcut.icon,
                    onClick = { viewModel.onQuickActionShortcutSelected(shortcut.id) },
                )
            }
        }
    }

    if (state?.showVoiceBridgeUrlDialog == true) {
        var urlInput by remember(state.voiceBridgeUrl, state.inferredVoiceBridgeUrl) {
            mutableStateOf(state.voiceBridgeUrl.ifBlank { state.inferredVoiceBridgeUrl.orEmpty() })
        }
        AlertDialog(
            onDismissRequest = viewModel::onDismissVoiceBridgeUrlDialog,
            title = { Text(stringResource(R.string.voice_bridge_edit_url)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.SMALL)) {
                    Text(
                        text = stringResource(R.string.voice_bridge_url_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text(stringResource(R.string.voice_bridge_url_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::onDismissVoiceBridgeUrlDialog) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.onSaveVoiceBridgeUrl(urlInput) }) {
                    Text(stringResource(R.string.dialog_ok))
                }
            },
        )
    }

    if (state?.showCertPinDialog == true) {
        var pinInput by remember(state.voiceBridgeCertSha256) {
            mutableStateOf(state.voiceBridgeCertSha256)
        }
        val normalizedPreview = FloatingOverlayUtils.normalizeCertSha256(pinInput)
        val hasInvalidInput = pinInput.isNotBlank() && normalizedPreview.isEmpty()
        AlertDialog(
            onDismissRequest = viewModel::onDismissCertPinDialog,
            title = { Text(stringResource(R.string.voice_bridge_cert_pin_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.SMALL)) {
                    Text(
                        text = stringResource(R.string.voice_bridge_cert_pin_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it },
                        label = { Text(stringResource(R.string.voice_bridge_cert_pin_input_label)) },
                        isError = hasInvalidInput,
                        supportingText = if (hasInvalidInput) {
                            { Text(stringResource(R.string.voice_bridge_cert_pin_invalid)) }
                        } else {
                            null
                        },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            dismissButton = {
                Row {
                    if (state.voiceBridgeCertSha256.isNotBlank()) {
                        TextButton(onClick = { viewModel.onSaveCertPin("") }) {
                            Text(stringResource(R.string.voice_bridge_cert_pin_clear))
                        }
                    }
                    TextButton(onClick = viewModel::onDismissCertPinDialog) {
                        Text(stringResource(R.string.dialog_cancel))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !hasInvalidInput,
                    onClick = { viewModel.onSaveCertPin(pinInput) },
                ) {
                    Text(stringResource(R.string.dialog_ok))
                }
            },
        )
    }

    if (showSaveDirOptions && state != null) {
        AlertDialog(
            onDismissRequest = { showSaveDirOptions = false },
            title = { Text(stringResource(R.string.voice_bridge_save_dir_title)) },
            text = {
                Text(
                    state.phoneSaveDirLabel.ifBlank {
                        stringResource(R.string.voice_bridge_save_dir_default)
                    },
                )
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showSaveDirOptions = false
                        viewModel.onClearPhoneSaveDir()
                    },
                ) {
                    Text(stringResource(R.string.voice_bridge_save_dir_reset))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSaveDirOptions = false
                        try {
                            pickSaveDirectory.launch(
                                state.phoneSaveDirUri.takeIf { it.isNotBlank() }?.toUri(),
                            )
                        } catch (_: ActivityNotFoundException) {
                            context.showToast(R.string.error_not_supported)
                        }
                    },
                ) {
                    Text(stringResource(R.string.voice_bridge_save_dir_change))
                }
            },
        )
    }
}

@Composable
private fun EditFloatingBallDialog(
    itemState: FloatingOverlayViewState.BoundShortcutItemState,
    onSave: (
        actionMode: FloatingBallActionMode,
        customLabel: String,
        useShortcutIcon: Boolean,
        backgroundColorHex: String,
        enabled: Boolean,
    ) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var actionMode by remember(itemState) { mutableStateOf(itemState.item.actionMode) }
    var customLabel by remember(itemState) { mutableStateOf(itemState.item.customLabel) }
    var useShortcutIcon by remember(itemState) { mutableStateOf(itemState.item.useShortcutIcon) }
    var colorHex by remember(itemState) { mutableStateOf(itemState.item.backgroundColorHex) }
    var enabled by remember(itemState) { mutableStateOf(itemState.item.enabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(itemState.shortcutName) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(Spacing.SMALL),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = customLabel,
                    onValueChange = { if (it.length <= 6) customLabel = it },
                    label = { Text(stringResource(R.string.floating_overlay_label_input)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!itemState.isBuiltIn) {
                    Text(
                        text = stringResource(R.string.floating_overlay_action_mode_title),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { actionMode = FloatingBallActionMode.SILENT_TRIGGER },
                    ) {
                        RadioButton(
                            selected = actionMode == FloatingBallActionMode.SILENT_TRIGGER,
                            onClick = { actionMode = FloatingBallActionMode.SILENT_TRIGGER },
                        )
                        Text(stringResource(R.string.floating_overlay_action_mode_silent))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { actionMode = FloatingBallActionMode.IMAGE_VIEWER },
                    ) {
                        RadioButton(
                            selected = actionMode == FloatingBallActionMode.IMAGE_VIEWER,
                            onClick = { actionMode = FloatingBallActionMode.IMAGE_VIEWER },
                        )
                        Text(stringResource(R.string.floating_overlay_action_mode_image))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { actionMode = FloatingBallActionMode.WEB_PAGE },
                    ) {
                        RadioButton(
                            selected = actionMode == FloatingBallActionMode.WEB_PAGE,
                            onClick = { actionMode = FloatingBallActionMode.WEB_PAGE },
                        )
                        Text(stringResource(R.string.floating_overlay_action_mode_web))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { useShortcutIcon = !useShortcutIcon },
                    ) {
                        Checkbox(
                            checked = useShortcutIcon,
                            onCheckedChange = { useShortcutIcon = it },
                        )
                        Text(stringResource(R.string.floating_overlay_use_shortcut_icon))
                    }
                }

                Text(
                    text = stringResource(R.string.floating_overlay_ball_color),
                    style = MaterialTheme.typography.labelLarge,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PRESET_COLORS.forEach { preset ->
                        val selected = preset.equals(colorHex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(parseComposeColor(preset))
                                .then(
                                    if (selected) {
                                        Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { colorHex = preset },
                        )
                    }
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) {
                    Text(stringResource(R.string.dialog_delete))
                }
                Spacer(modifier = Modifier.width(4.dp))
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(actionMode, customLabel, useShortcutIcon, colorHex, enabled)
                },
            ) {
                Text(stringResource(R.string.dialog_ok))
            }
        },
    )
}

@Composable
private fun FloatingOrbPreview(
    accentColorHex: String,
    label: String,
    actionMode: FloatingBallActionMode,
    ballStyle: FloatingBallStyle,
    alphaFactor: Float,
    size: Dp,
) {
    val density = LocalDensity.current.density
    val accentInt = remember(accentColorHex) {
        try {
            android.graphics.Color.parseColor(accentColorHex)
        } catch (_: Exception) {
            android.graphics.Color.parseColor("#3B82F6")
        }
    }
    val glyphKind = remember(label, actionMode) {
        FloatingOverlayUtils.resolveGlyphKind(label, actionMode = actionMode)
    }
    Canvas(modifier = Modifier.size(size)) {
        drawIntoCanvas { canvas ->
            FloatingOrbRenderer.drawOrb(
                canvas = canvas.nativeCanvas,
                cx = this.size.width * 0.5f,
                cy = this.size.height * 0.5f,
                radius = this.size.minDimension * 0.41f,
                density = density,
                accentColor = accentInt,
                fgColor = android.graphics.Color.WHITE,
                alphaFactor = alphaFactor,
                style = ballStyle,
                glyphKind = glyphKind,
                label = label,
                showGlyph = true,
                isExpanded = false,
                rippleProgress = 0f,
                shadowEnabled = true,
            )
        }
    }
}

private fun parseComposeColor(hex: String): Color =
    try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (_: Exception) {
        Color(0xFF3B82F6)
    }
