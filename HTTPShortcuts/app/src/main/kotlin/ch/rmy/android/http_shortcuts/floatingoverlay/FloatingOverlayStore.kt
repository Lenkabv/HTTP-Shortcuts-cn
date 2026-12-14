package ch.rmy.android.http_shortcuts.floatingoverlay

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import ch.rmy.android.http_shortcuts.data.domains.shortcuts.ShortcutId
import ch.rmy.android.http_shortcuts.data.models.Shortcut
import ch.rmy.android.http_shortcuts.utils.GsonUtil
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Singleton
class FloatingOverlayStore
@Inject
constructor(
    context: Context,
) {
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val _config = MutableStateFlow(readConfigLocked())
    val config: StateFlow<FloatingOverlayConfig> = _config.asStateFlow()

    fun getConfig(): FloatingOverlayConfig = _config.value

    fun updateConfig(transform: (FloatingOverlayConfig) -> FloatingOverlayConfig): FloatingOverlayConfig =
        synchronized(lock) {
            val updated = sanitizeConfig(transform(_config.value))
            writeConfigLocked(updated)
            _config.value = updated
            updated
        }

    fun isPinned(shortcutId: ShortcutId): Boolean =
        _config.value.items.any { it.shortcutId == shortcutId }

    fun setVoiceBridgeUrl(url: String) {
        val extractedPin = FloatingOverlayUtils.extractPinFromUrl(url)
        val normalized = FloatingOverlayUtils.stripPinFromUrl(FloatingOverlayUtils.normalizeWebUrl(url))
        updateConfig { current ->
            current.copy(
                voiceBridgeUrl = normalized,
                voiceBridgeCertSha256 = if (extractedPin.isNotEmpty()) extractedPin else current.voiceBridgeCertSha256,
            )
        }
    }

    fun setVoiceBridgeCertSha256(raw: String) {
        val normalizedPin = FloatingOverlayUtils.normalizeCertSha256(raw)
        updateConfig { current ->
            current.copy(voiceBridgeCertSha256 = normalizedPin)
        }
    }

    fun setPhoneSaveDir(uri: String, label: String) {
        updateConfig { current ->
            current.copy(
                phoneSaveDirUri = uri.trim(),
                phoneSaveDirLabel = label.trim(),
            )
        }
    }

    fun isBuiltInVoiceBridgePinned(): Boolean = isPinned(BUILT_IN_VOICE_BRIDGE_ID)

    fun pinBuiltInVoiceBridge(): FloatingBallItem {
        lateinit var resultItem: FloatingBallItem
        updateConfig { current ->
            val existing = current.items.find { it.shortcutId == BUILT_IN_VOICE_BRIDGE_ID }
            if (existing != null) {
                resultItem = existing.copy(
                    actionMode = FloatingBallActionMode.WEB_PAGE,
                    enabled = true,
                )
                current.copy(
                    items = current.items.map {
                        if (it.shortcutId == BUILT_IN_VOICE_BRIDGE_ID) resultItem else it
                    },
                )
            } else {
                val staggeredY = (0.35f + (current.items.size % 5) * 0.11f).coerceIn(0.15f, 0.85f)
                resultItem = FloatingBallItem(
                    shortcutId = BUILT_IN_VOICE_BRIDGE_ID,
                    actionMode = FloatingBallActionMode.WEB_PAGE,
                    customLabel = "🎤",
                    useShortcutIcon = false,
                    backgroundColorHex = "#7C3AED",
                    textColorHex = "#FFFFFF",
                    dockRight = true,
                    yFraction = staggeredY,
                    enabled = true,
                )
                current.copy(
                    items = current.items + resultItem,
                )
            }
        }
        return resultItem
    }

    fun pinShortcut(shortcut: Shortcut): FloatingBallItem {
        lateinit var resultItem: FloatingBallItem
        updateConfig { current ->
            val existing = current.items.find { it.shortcutId == shortcut.id }
            if (existing != null) {
                resultItem = existing.copy(enabled = true)
                current.copy(
                    items = current.items.map {
                        if (it.shortcutId == shortcut.id) resultItem else it
                    },
                )
            } else {
                val defaults = FloatingOverlayUtils.suggestDefaults(shortcut.name, shortcut.url)
                val staggeredY = (0.35f + (current.items.size % 5) * 0.11f).coerceIn(0.15f, 0.85f)
                resultItem = FloatingBallItem(
                    shortcutId = shortcut.id,
                    actionMode = defaults.actionMode,
                    customLabel = defaults.label,
                    useShortcutIcon = false,
                    backgroundColorHex = defaults.backgroundColorHex,
                    textColorHex = "#FFFFFF",
                    dockRight = true,
                    yFraction = staggeredY,
                    enabled = true,
                )
                val autoQuickAction = if (
                    current.imageViewerQuickActionShortcutId == null &&
                    FloatingOverlayUtils.looksLikeEnterShortcut(shortcut.name, shortcut.url)
                ) {
                    shortcut.id
                } else {
                    current.imageViewerQuickActionShortcutId
                }
                current.copy(
                    imageViewerQuickActionShortcutId = autoQuickAction,
                    items = current.items + resultItem,
                )
            }
        }
        return resultItem
    }

    fun unpinShortcut(shortcutId: ShortcutId) {
        updateConfig { current ->
            current.copy(
                imageViewerQuickActionShortcutId = current.imageViewerQuickActionShortcutId
                    ?.takeUnless { it == shortcutId },
                items = current.items.filterNot { it.shortcutId == shortcutId },
            )
        }
    }

    fun updateItem(shortcutId: ShortcutId, transform: (FloatingBallItem) -> FloatingBallItem) {
        updateConfig { current ->
            current.copy(
                items = current.items.map { item ->
                    if (item.shortcutId == shortcutId) transform(item) else item
                },
            )
        }
    }

    fun updateItemPosition(shortcutId: ShortcutId, dockRight: Boolean, yFraction: Float) {
        updateItem(shortcutId) { item ->
            item.copy(
                dockRight = dockRight,
                yFraction = yFraction.coerceIn(0.05f, 0.92f),
            )
        }
    }

    fun updateHubPosition(dockRight: Boolean, yFraction: Float) {
        updateConfig { current ->
            current.copy(
                hubDockRight = dockRight,
                hubYFraction = yFraction.coerceIn(0.05f, 0.92f),
            )
        }
    }

    private fun readConfigLocked(): FloatingOverlayConfig {
        val raw = prefs.getString(KEY_CONFIG_JSON, null) ?: return FloatingOverlayConfig()
        return try {
            val parsed = GsonUtil.gson.fromJson(raw, FloatingOverlayConfig::class.java)
            sanitizeConfig(parsed ?: FloatingOverlayConfig())
        } catch (_: Exception) {
            FloatingOverlayConfig()
        }
    }

    private fun writeConfigLocked(config: FloatingOverlayConfig) {
        prefs.edit {
            putString(KEY_CONFIG_JSON, GsonUtil.gson.toJson(config))
        }
    }

    private fun sanitizeConfig(config: FloatingOverlayConfig): FloatingOverlayConfig {
        @Suppress("USELESS_ELVIS")
        val rawItems = config.items ?: emptyList()
        val sanitizedItems = rawItems.map { item ->
            @Suppress("USELESS_ELVIS")
            item.copy(
                actionMode = item.actionMode ?: FloatingBallActionMode.SILENT_TRIGGER,
                customLabel = item.customLabel ?: "",
                backgroundColorHex = item.backgroundColorHex ?: "#1E293B",
                textColorHex = item.textColorHex ?: "#FFFFFF",
                yFraction = item.yFraction.coerceIn(0.05f, 0.92f),
            )
        }
        @Suppress("USELESS_ELVIS")
        return config.copy(
            displayMode = config.displayMode ?: FloatingOverlayDisplayMode.MULTIPLE_BALLS,
            ballStyle = config.ballStyle ?: FloatingBallStyle.GLASS_DARK,
            ballSizeDp = config.ballSizeDp.coerceIn(36, 80),
            ballAlpha = config.ballAlpha.coerceIn(0.25f, 1.0f),
            hubLabel = (config.hubLabel ?: "⚡").ifBlank { "⚡" },
            hubYFraction = config.hubYFraction.coerceIn(0.05f, 0.92f),
            voiceBridgeUrl = FloatingOverlayUtils.stripPinFromUrl(FloatingOverlayUtils.normalizeWebUrl(config.voiceBridgeUrl ?: "")),
            voiceBridgeCertSha256 = FloatingOverlayUtils.normalizeCertSha256(config.voiceBridgeCertSha256 ?: ""),
            phoneSaveDirUri = (config.phoneSaveDirUri ?: "").trim(),
            phoneSaveDirLabel = (config.phoneSaveDirLabel ?: "").trim(),
            items = sanitizedItems,
        )
    }

    companion object {
        const val BUILT_IN_VOICE_BRIDGE_ID: ShortcutId = "__builtin_voice_bridge__"
        private const val PREFS_NAME = "floating_overlay_config"
        private const val KEY_CONFIG_JSON = "config_json"
    }
}
