package ch.rmy.android.http_shortcuts.floatingoverlay

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FloatingOverlayUtilsTest {

    @Test
    fun `rewriteScopeQueryParam replaces existing scope while keeping token`() {
        val url = "http://192.168.1.10:8765/api/screen?scope=focus&token=abc123&w=780"
        val updated = FloatingOverlayUtils.rewriteScopeQueryParam(url, "full")
        assertEquals("http://192.168.1.10:8765/api/screen?scope=full&token=abc123&w=780", updated)
    }

    @Test
    fun `rewriteScopeQueryParam appends scope when missing`() {
        val url = "http://192.168.1.10:8765/api/screen?token=abc123"
        val updated = FloatingOverlayUtils.rewriteScopeQueryParam(url, "full")
        assertEquals("http://192.168.1.10:8765/api/screen?token=abc123&scope=full", updated)
    }

    @Test
    fun `rewriteScopeQueryParam adds query string when none exists`() {
        val url = "http://192.168.1.10:8765/api/screen#top"
        val updated = FloatingOverlayUtils.rewriteScopeQueryParam(url, "focus")
        assertEquals("http://192.168.1.10:8765/api/screen?scope=focus#top", updated)
    }

    @Test
    fun `extractBridgeMessage reads message and error fields`() {
        assertEquals(
            "已发送回车",
            FloatingOverlayUtils.extractBridgeMessage("""{"ok": true, "action": "enter", "message": "已发送回车"}"""),
        )
        assertEquals(
            "配对码无效或缺失",
            FloatingOverlayUtils.extractBridgeMessage("""{"ok": false, "error": "配对码无效或缺失"}"""),
        )
        assertNull(FloatingOverlayUtils.extractBridgeMessage("plain text"))
    }

    @Test
    fun `suggestDefaults recognizes screen, enter, and undo shortcuts`() {
        val screen = FloatingOverlayUtils.suggestDefaults("看屏幕", "http://192.168.1.2:8765/api/screen")
        assertEquals(FloatingBallActionMode.IMAGE_VIEWER, screen.actionMode)
        assertEquals("👁", screen.label)

        val enter = FloatingOverlayUtils.suggestDefaults("发送回车", "http://192.168.1.2:8765/api/quick/enter")
        assertEquals(FloatingBallActionMode.SILENT_TRIGGER, enter.actionMode)
        assertEquals("↵", enter.label)

        val undo = FloatingOverlayUtils.suggestDefaults("撤回", "http://192.168.1.2:8765/api/quick/undo")
        assertEquals(FloatingBallActionMode.SILENT_TRIGGER, undo.actionMode)
        assertEquals("↶", undo.label)

        val voiceWeb = FloatingOverlayUtils.suggestDefaults("语音上屏", "http://192.168.1.2:8765/?token=abc")
        assertEquals(FloatingBallActionMode.WEB_PAGE, voiceWeb.actionMode)
        assertEquals("🎤", voiceWeb.label)
    }

    @Test
    fun `normalizeWebUrl prepends http when scheme is missing`() {
        assertEquals("", FloatingOverlayUtils.normalizeWebUrl("   "))
        assertEquals("http://192.168.10.17:8765/?token=abc", FloatingOverlayUtils.normalizeWebUrl("192.168.10.17:8765/?token=abc"))
        assertEquals("https://example.com/voice", FloatingOverlayUtils.normalizeWebUrl(" https://example.com/voice "))
    }

    @Test
    fun `inferVoiceBridgeUrl extracts root url and token from bridge shortcuts`() {
        assertEquals(
            "http://192.168.10.17:8765/?token=sampleToken123",
            FloatingOverlayUtils.inferVoiceBridgeUrl(
                listOf(
                    "https://example.com/unrelated",
                    "http://192.168.10.17:8765/api/screen?scope=full&token=sampleToken123",
                ),
            ),
        )
        assertEquals(
            "http://192.168.10.17:8765/?token=abc123",
            FloatingOverlayUtils.inferVoiceBridgeUrl(
                listOf("http://192.168.10.17:8765/api/quick/enter?token=abc123"),
            ),
        )
        assertEquals(
            "http://192.168.10.17:8765/",
            FloatingOverlayUtils.inferVoiceBridgeUrl(
                listOf("http://192.168.10.17:8765/api/ping"),
            ),
        )
        assertNull(
            FloatingOverlayUtils.inferVoiceBridgeUrl(
                listOf("https://httpbin.org/get", "not a url", ""),
            ),
        )
    }

    @Test
    fun `extractHostLabel returns authority host and port`() {
        assertEquals("192.168.10.17:8765", FloatingOverlayUtils.extractHostLabel("http://192.168.10.17:8765/?token=abc"))
        assertEquals("192.168.10.17:8765", FloatingOverlayUtils.extractHostLabel("192.168.10.17:8765"))
        assertNull(FloatingOverlayUtils.extractHostLabel("   "))
    }

    @Test
    fun `formatTreeDocumentLabel and sanitizeDownloadFileName clean SAF and file names`() {
        assertEquals("Download/VoiceBridge", FloatingOverlayUtils.formatTreeDocumentLabel("primary:Download/VoiceBridge", null))
        assertEquals("Internal Storage", FloatingOverlayUtils.formatTreeDocumentLabel("primary:", null))
        assertEquals("SD01/Files", FloatingOverlayUtils.formatTreeDocumentLabel("SD01:Files", null))
        assertEquals("MyFolder", FloatingOverlayUtils.formatTreeDocumentLabel(null, "MyFolder"))

        assertEquals("app-debug.apk", FloatingOverlayUtils.sanitizeDownloadFileName("../../dir/app-debug.apk"))
        assertEquals("a_b_c.txt", FloatingOverlayUtils.sanitizeDownloadFileName("a:b?c.txt"))
        assertEquals("download.bin", FloatingOverlayUtils.sanitizeDownloadFileName("   ...  "))
    }

    @Test
    fun `resolveGlyphKind maps common emojis, blank fallbacks, hub, and text`() {
        assertEquals(
            FloatingOverlayUtils.FloatingGlyphKind.EYE,
            FloatingOverlayUtils.resolveGlyphKind("👁"),
        )
        assertEquals(
            FloatingOverlayUtils.FloatingGlyphKind.ENTER,
            FloatingOverlayUtils.resolveGlyphKind("↵"),
        )
        assertEquals(
            FloatingOverlayUtils.FloatingGlyphKind.MIC,
            FloatingOverlayUtils.resolveGlyphKind("🎤"),
        )
        assertEquals(
            FloatingOverlayUtils.FloatingGlyphKind.UNDO,
            FloatingOverlayUtils.resolveGlyphKind("↶"),
        )
        assertEquals(
            FloatingOverlayUtils.FloatingGlyphKind.HUB,
            FloatingOverlayUtils.resolveGlyphKind("⚡", isHub = true),
        )
        assertEquals(
            FloatingOverlayUtils.FloatingGlyphKind.EYE,
            FloatingOverlayUtils.resolveGlyphKind("", actionMode = FloatingBallActionMode.IMAGE_VIEWER),
        )
        assertEquals(
            FloatingOverlayUtils.FloatingGlyphKind.MIC,
            FloatingOverlayUtils.resolveGlyphKind("", actionMode = FloatingBallActionMode.WEB_PAGE),
        )
        assertEquals(
            FloatingOverlayUtils.FloatingGlyphKind.TEXT,
            FloatingOverlayUtils.resolveGlyphKind("发送"),
        )
    }

    @Test
    fun `chinese english toggle helpers handle explicit and system fallback locales`() {
        assertTrue(FloatingOverlayUtils.isChineseLocaleSpec("zh-rCN", fallbackSystemLanguage = "en"))
        assertTrue(FloatingOverlayUtils.isChineseLocaleSpec("zh-CN", fallbackSystemLanguage = "en"))
        assertFalse(FloatingOverlayUtils.isChineseLocaleSpec("en", fallbackSystemLanguage = "zh"))
        assertTrue(FloatingOverlayUtils.isChineseLocaleSpec(null, fallbackSystemLanguage = "zh"))
        assertFalse(FloatingOverlayUtils.isChineseLocaleSpec(null, fallbackSystemLanguage = "en"))

        assertEquals("en", FloatingOverlayUtils.nextChineseEnglishLocaleSpec("zh-rCN", "en"))
        assertEquals("zh-rCN", FloatingOverlayUtils.nextChineseEnglishLocaleSpec("en", "zh"))
        assertEquals("en", FloatingOverlayUtils.nextChineseEnglishLocaleSpec(null, "zh"))
        assertEquals("zh-rCN", FloatingOverlayUtils.nextChineseEnglishLocaleSpec(null, "en"))

        assertEquals("zh-rCN", FloatingOverlayUtils.normalizeQuickLanguageSelection("zh-CN"))
        assertEquals("en", FloatingOverlayUtils.normalizeQuickLanguageSelection("en-US"))
        assertNull(FloatingOverlayUtils.normalizeQuickLanguageSelection(null))
        assertNull(FloatingOverlayUtils.normalizeQuickLanguageSelection("default"))
    }

    @Test
    fun `tls pin normalization, extraction, stripping, and bridge matching work`() {
        val sampleHex = "0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF"
        val formattedWithColons = "sha256:" + sampleHex.chunked(2).joinToString(":").lowercase()
        assertEquals(sampleHex, FloatingOverlayUtils.normalizeCertSha256(formattedWithColons))
        assertEquals("", FloatingOverlayUtils.normalizeCertSha256("too-short"))
        assertEquals("0123:4567:…:CDEF", FloatingOverlayUtils.formatCertSha256Short(sampleHex))

        val bytes = FloatingOverlayUtils.hexToBytes(sampleHex)
        assertEquals(32, bytes?.size)
        assertEquals(0x01.toByte(), bytes?.get(0))
        assertEquals(0xEF.toByte(), bytes?.get(31))
        assertNull(FloatingOverlayUtils.hexToBytes("invalid"))

        val httpsUrlWithPin = "https://192.168.10.17:8765/?token=abc123&pin=${sampleHex.lowercase()}#top"
        assertEquals(sampleHex, FloatingOverlayUtils.extractPinFromUrl(httpsUrlWithPin))
        assertEquals(
            "https://192.168.10.17:8765/?token=abc123#top",
            FloatingOverlayUtils.stripPinFromUrl(httpsUrlWithPin),
        )
        assertEquals(
            "https://192.168.10.17:8765/",
            FloatingOverlayUtils.stripPinFromUrl("https://192.168.10.17:8765/?pin=$sampleHex"),
        )

        assertTrue(
            FloatingOverlayUtils.looksLikeVoiceBridgeUrl(
                "https://192.168.10.17:9443/custom",
                "https://192.168.10.17:9443/?token=abc",
            ),
        )
        assertTrue(FloatingOverlayUtils.looksLikeVoiceBridgeUrl("https://10.0.0.5:8765/api/quick/enter"))
        assertFalse(FloatingOverlayUtils.looksLikeVoiceBridgeUrl("https://example.com/hello", "https://192.168.10.17:8765/"))
    }
}
