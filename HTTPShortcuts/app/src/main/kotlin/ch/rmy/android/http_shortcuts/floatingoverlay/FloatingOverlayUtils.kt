package ch.rmy.android.http_shortcuts.floatingoverlay

import com.google.gson.JsonParser
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object FloatingOverlayUtils {

    enum class FloatingGlyphKind {
        EYE,
        ENTER,
        MIC,
        UNDO,
        HUB,
        TEXT,
    }

    data class SuggestedDefaults(
        val actionMode: FloatingBallActionMode,
        val label: String,
        val backgroundColorHex: String,
    )

    fun rewriteScopeQueryParam(rawUrl: String, scope: String): String {
        val hashIndex = rawUrl.indexOf('#')
        val basePart = if (hashIndex >= 0) rawUrl.substring(0, hashIndex) else rawUrl
        val fragmentPart = if (hashIndex >= 0) rawUrl.substring(hashIndex) else ""

        val queryIndex = basePart.indexOf('?')
        val encodedScope = URLEncoder.encode(scope, StandardCharsets.UTF_8.name())
        if (queryIndex < 0) {
            return "$basePart?scope=$encodedScope$fragmentPart"
        }

        val pathPart = basePart.substring(0, queryIndex)
        val queryPart = basePart.substring(queryIndex + 1)
        if (queryPart.isEmpty()) {
            return "$pathPart?scope=$encodedScope$fragmentPart"
        }

        var replaced = false
        val updatedParams = queryPart.split('&')
            .filter { it.isNotEmpty() }
            .map { param ->
                val eqIndex = param.indexOf('=')
                val key = if (eqIndex >= 0) param.substring(0, eqIndex) else param
                if (key == "scope") {
                    replaced = true
                    "scope=$encodedScope"
                } else {
                    param
                }
            }
            .toMutableList()

        if (!replaced) {
            updatedParams.add("scope=$encodedScope")
        }

        return "$pathPart?${updatedParams.joinToString("&")}$fragmentPart"
    }

    fun extractBridgeMessage(responseText: String?): String? {
        val trimmed = responseText?.trim()?.takeIf { it.startsWith("{") } ?: return null
        return try {
            val element = JsonParser.parseString(trimmed)
            if (!element.isJsonObject) {
                return null
            }
            val obj = element.asJsonObject
            val msg = obj.get("message")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            if (!msg.isNullOrEmpty()) {
                return msg
            }
            val err = obj.get("error")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            err?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    fun suggestDefaults(shortcutName: String, url: String): SuggestedDefaults {
        val lowerUrl = url.lowercase()
        val lowerName = shortcutName.lowercase()
        return when {
            lowerUrl.contains("/api/screen") ||
                (lowerName.contains("屏") && !lowerName.contains("上屏")) ||
                lowerName.contains("screen") -> {
                SuggestedDefaults(
                    actionMode = FloatingBallActionMode.IMAGE_VIEWER,
                    label = "👁",
                    backgroundColorHex = "#3B82F6",
                )
            }
            lowerUrl.contains("/quick/enter") || lowerName.contains("回车") || lowerName.contains("enter") -> {
                SuggestedDefaults(
                    actionMode = FloatingBallActionMode.SILENT_TRIGGER,
                    label = "↵",
                    backgroundColorHex = "#10B981",
                )
            }
            lowerUrl.contains("/quick/undo") || lowerName.contains("撤回") || lowerName.contains("undo") -> {
                SuggestedDefaults(
                    actionMode = FloatingBallActionMode.SILENT_TRIGGER,
                    label = "↶",
                    backgroundColorHex = "#F59E0B",
                )
            }
            lowerName.contains("上屏") ||
                lowerName.contains("语音") ||
                lowerName.contains("voice") ||
                lowerName.contains("网页") ||
                lowerName.contains("web") ||
                (!lowerUrl.contains("/api/") && (lowerUrl.contains(":8765") || lowerUrl.contains("/viewer"))) -> {
                SuggestedDefaults(
                    actionMode = FloatingBallActionMode.WEB_PAGE,
                    label = "🎤",
                    backgroundColorHex = "#8B5CF6",
                )
            }
            else -> {
                val fallbackLabel = shortcutName.trim().take(2).ifEmpty { "⚡" }
                SuggestedDefaults(
                    actionMode = FloatingBallActionMode.SILENT_TRIGGER,
                    label = fallbackLabel,
                    backgroundColorHex = "#64748B",
                )
            }
        }
    }

    fun resolveGlyphKind(
        label: String,
        actionMode: FloatingBallActionMode = FloatingBallActionMode.SILENT_TRIGGER,
        isHub: Boolean = false,
    ): FloatingGlyphKind {
        val trimmed = label.trim()
        if (isHub && (trimmed.isEmpty() || trimmed == "⚡")) {
            return FloatingGlyphKind.HUB
        }
        return when (trimmed) {
            "👁", "👁️", "👀" -> FloatingGlyphKind.EYE
            "↵", "⏎", "↩", "↩️" -> FloatingGlyphKind.ENTER
            "🎤", "🎙", "🎙️" -> FloatingGlyphKind.MIC
            "↶", "↺" -> FloatingGlyphKind.UNDO
            "" -> when (actionMode) {
                FloatingBallActionMode.IMAGE_VIEWER -> FloatingGlyphKind.EYE
                FloatingBallActionMode.WEB_PAGE -> FloatingGlyphKind.MIC
                FloatingBallActionMode.SILENT_TRIGGER -> FloatingGlyphKind.TEXT
            }
            else -> FloatingGlyphKind.TEXT
        }
    }

    fun looksLikeEnterShortcut(shortcutName: String, url: String): Boolean {
        val lowerUrl = url.lowercase()
        val lowerName = shortcutName.lowercase()
        return lowerUrl.contains("/quick/enter") || lowerName.contains("回车") || lowerName.contains("enter")
    }

    fun normalizeWebUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return ""
        }
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    fun inferVoiceBridgeUrl(shortcutUrls: List<String>): String? {
        for (candidate in shortcutUrls) {
            val trimmed = candidate.trim()
            if (trimmed.isEmpty()) continue
            val uri = try {
                URI(trimmed)
            } catch (_: Exception) {
                continue
            }
            val scheme = uri.scheme?.lowercase() ?: continue
            if (scheme != "http" && scheme != "https") continue
            val authority = uri.rawAuthority?.takeIf { it.isNotBlank() } ?: continue

            val lowerPath = (uri.rawPath ?: "").lowercase()
            val rawQuery = uri.rawQuery ?: ""
            val lowerQuery = rawQuery.lowercase()
            val matchesBridge = lowerPath.contains("/api/screen") ||
                lowerPath.contains("/api/quick/") ||
                lowerPath.contains("/api/type") ||
                lowerPath.contains("/api/ping") ||
                lowerPath.contains("/api/action") ||
                lowerPath == "/viewer" ||
                uri.port == 8765 ||
                lowerQuery.contains("token=")

            if (!matchesBridge) continue

            val tokenParam = rawQuery.split('&')
                .firstOrNull { param ->
                    val eqIdx = param.indexOf('=')
                    eqIdx > 0 && param.substring(0, eqIdx) == "token" && param.substring(eqIdx + 1).isNotBlank()
                }

            return buildString {
                append(scheme)
                append("://")
                append(authority)
                append("/")
                if (tokenParam != null) {
                    append("?")
                    append(tokenParam)
                }
            }
        }
        return null
    }

    fun extractHostLabel(rawUrl: String): String? {
        val normalized = normalizeWebUrl(rawUrl).takeIf { it.isNotEmpty() } ?: return null
        return try {
            URI(normalized).rawAuthority?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun formatTreeDocumentLabel(treeDocumentId: String?, fallbackDisplayName: String?): String {
        val docId = treeDocumentId?.trim().orEmpty()
        if (docId.isNotEmpty()) {
            val colonIdx = docId.indexOf(':')
            if (colonIdx >= 0) {
                val root = docId.substring(0, colonIdx)
                val subPath = docId.substring(colonIdx + 1).trim('/')
                return if (root.equals("primary", ignoreCase = true)) {
                    if (subPath.isEmpty()) "Internal Storage" else subPath
                } else {
                    if (subPath.isEmpty()) root else "$root/$subPath"
                }
            }
            return docId
        }
        return fallbackDisplayName?.trim()?.takeIf { it.isNotEmpty() } ?: "Custom Folder"
    }

    fun sanitizeDownloadFileName(rawName: String): String {
        val trimmed = rawName.trim().substringAfterLast('/').substringAfterLast('\\')
        val cleaned = trimmed.replace(Regex("[<>:\"/\\\\|?*\\x00-\\x1f]"), "_").trim(' ', '.')
        return cleaned.takeIf { it.isNotEmpty() && it != "." && it != ".." } ?: "download.bin"
    }

    fun isChineseLocaleSpec(
        languageSpec: String?,
        fallbackSystemLanguage: String = Locale.getDefault().language,
    ): Boolean {
        val spec = languageSpec?.trim()?.lowercase()
        return if (!spec.isNullOrEmpty() && spec != "default") {
            spec.startsWith("zh")
        } else {
            fallbackSystemLanguage.equals("zh", ignoreCase = true)
        }
    }

    fun nextChineseEnglishLocaleSpec(
        currentLanguageSpec: String?,
        fallbackSystemLanguage: String = Locale.getDefault().language,
    ): String =
        if (isChineseLocaleSpec(currentLanguageSpec, fallbackSystemLanguage)) {
            "en"
        } else {
            "zh-rCN"
        }

    fun normalizeCertSha256(raw: String): String {
        var cleaned = raw.trim()
        if (cleaned.startsWith("sha256:", ignoreCase = true)) {
            cleaned = cleaned.substring(7)
        } else if (cleaned.startsWith("sha-256:", ignoreCase = true)) {
            cleaned = cleaned.substring(8)
        }
        cleaned = cleaned
            .replace(":", "")
            .replace("-", "")
            .replace(Regex("\\s+"), "")
            .uppercase(Locale.US)
        return if (Regex("^[0-9A-F]{64}$").matches(cleaned)) cleaned else ""
    }

    fun extractPinFromUrl(rawUrl: String): String {
        val basePart = rawUrl.substringBefore('#')
        val queryIndex = basePart.indexOf('?')
        if (queryIndex < 0) {
            return ""
        }
        val queryPart = basePart.substring(queryIndex + 1)
        for (param in queryPart.split('&')) {
            if (param.isEmpty()) continue
            val eqIndex = param.indexOf('=')
            if (eqIndex <= 0) continue
            val key = param.substring(0, eqIndex).trim().lowercase(Locale.US)
            if (key == "pin" || key == "cert_sha256") {
                val rawVal = param.substring(eqIndex + 1)
                val decoded = try {
                    URLDecoder.decode(rawVal, StandardCharsets.UTF_8.name())
                } catch (_: Exception) {
                    rawVal
                }
                val normalized = normalizeCertSha256(decoded)
                if (normalized.isNotEmpty()) {
                    return normalized
                }
            }
        }
        return ""
    }

    fun stripPinFromUrl(rawUrl: String): String {
        val hashIndex = rawUrl.indexOf('#')
        val basePart = if (hashIndex >= 0) rawUrl.substring(0, hashIndex) else rawUrl
        val fragmentPart = if (hashIndex >= 0) rawUrl.substring(hashIndex) else ""

        val queryIndex = basePart.indexOf('?')
        if (queryIndex < 0) {
            return rawUrl
        }
        val pathPart = basePart.substring(0, queryIndex)
        val queryPart = basePart.substring(queryIndex + 1)
        val remaining = queryPart.split('&')
            .filter { it.isNotEmpty() }
            .filterNot { param ->
                val eqIndex = param.indexOf('=')
                val key = (if (eqIndex >= 0) param.substring(0, eqIndex) else param).trim().lowercase(Locale.US)
                key == "pin" || key == "cert_sha256"
            }
        return if (remaining.isEmpty()) {
            "$pathPart$fragmentPart"
        } else {
            "$pathPart?${remaining.joinToString("&")}$fragmentPart"
        }
    }

    fun formatCertSha256Short(hex: String): String {
        val normalized = normalizeCertSha256(hex)
        if (normalized.isEmpty()) {
            return ""
        }
        return "${normalized.substring(0, 4)}:${normalized.substring(4, 8)}:…:${normalized.substring(60, 64)}"
    }

    fun hexToBytes(hex: String): ByteArray? {
        val normalized = normalizeCertSha256(hex)
        if (normalized.isEmpty()) {
            return null
        }
        return ByteArray(32) { idx ->
            val pos = idx * 2
            normalized.substring(pos, pos + 2).toInt(16).toByte()
        }
    }

    fun looksLikeVoiceBridgeUrl(rawUrl: String, configuredBridgeUrl: String = ""): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return false
        }
        val configuredHost = try {
            val normalizedConfigured = normalizeWebUrl(configuredBridgeUrl)
            if (normalizedConfigured.isNotEmpty()) URI(normalizedConfigured).host?.lowercase(Locale.US) else null
        } catch (_: Exception) {
            null
        }
        val targetHost = uri.host?.lowercase(Locale.US)
        if (!configuredHost.isNullOrBlank() && configuredHost == targetHost) {
            return true
        }
        val lowerPath = (uri.rawPath ?: "").lowercase(Locale.US)
        val lowerQuery = (uri.rawQuery ?: "").lowercase(Locale.US)
        return lowerPath.contains("/api/screen") ||
            lowerPath.contains("/api/quick/") ||
            lowerPath.contains("/api/type") ||
            lowerPath.contains("/api/ping") ||
            lowerPath.contains("/api/action") ||
            lowerPath.contains("/api/transfer/") ||
            lowerPath == "/viewer" ||
            uri.port == 8765 ||
            lowerQuery.contains("token=")
    }

    fun normalizeQuickLanguageSelection(languageSpec: String?): String? {
        val spec = languageSpec?.trim()?.takeIf { it.isNotEmpty() && it != "default" } ?: return null
        val lower = spec.lowercase()
        return when {
            lower.startsWith("zh") -> "zh-rCN"
            lower.startsWith("en") -> "en"
            else -> spec
        }
    }
}
