package ch.rmy.android.http_shortcuts.floatingoverlay

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.viewinterop.NoOpUpdate
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import ch.rmy.android.http_shortcuts.R
import ch.rmy.android.http_shortcuts.activities.BaseComposeActivity
import ch.rmy.android.http_shortcuts.components.FontSize
import ch.rmy.android.http_shortcuts.components.NoWebViewError
import ch.rmy.android.http_shortcuts.components.Spacing
import ch.rmy.android.http_shortcuts.components.ToolbarIcon
import ch.rmy.android.http_shortcuts.data.domains.shortcuts.ShortcutRepository
import ch.rmy.android.http_shortcuts.extensions.rememberWebView
import ch.rmy.android.http_shortcuts.utils.PickDirectoryContract
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@AndroidEntryPoint
class VoiceBridgeWebActivity : BaseComposeActivity() {

    @Inject
    lateinit var floatingOverlayStore: FloatingOverlayStore

    @Inject
    lateinit var shortcutRepository: ShortcutRepository

    private var activeUrlState by mutableStateOf("")
    private var intentUrlPinState by mutableStateOf("")
    private var customTitleState by mutableStateOf("")
    private var isBuiltInTargetState by mutableStateOf(true)
    private var needsInitialUrlResolution by mutableStateOf(false)

    private var pendingFileChooserCallback: ValueCallback<Array<Uri>>? = null

    override fun onCreated(savedState: android.os.Bundle?) {
        applyIntent(intent)
        super.onCreated(savedState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIntent(intent)
    }

    override fun onDestroy() {
        pendingFileChooserCallback?.onReceiveValue(null)
        pendingFileChooserCallback = null
        super.onDestroy()
    }

    private fun applyIntent(intent: Intent?) {
        val rawUrl = intent?.getStringExtra(EXTRA_URL).orEmpty()
        val normalized = FloatingOverlayUtils.normalizeWebUrl(rawUrl)
        val extractedPin = FloatingOverlayUtils.extractPinFromUrl(normalized)
        activeUrlState = FloatingOverlayUtils.stripPinFromUrl(normalized)
        intentUrlPinState = extractedPin
        customTitleState = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        isBuiltInTargetState = intent?.getBooleanExtra(EXTRA_IS_BUILT_IN, true) ?: true
        if (extractedPin.isNotEmpty() && isBuiltInTargetState) {
            floatingOverlayStore.setVoiceBridgeCertSha256(extractedPin)
        }
        needsInitialUrlResolution = activeUrlState.isBlank()
    }

    private fun resolveEffectiveCertPin(targetUrl: String = activeUrlState): String {
        val urlPin = FloatingOverlayUtils.extractPinFromUrl(targetUrl)
        if (urlPin.isNotEmpty()) {
            return urlPin
        }
        if (intentUrlPinState.isNotEmpty()) {
            return intentUrlPinState
        }
        val cfg = floatingOverlayStore.getConfig()
        return if (
            isBuiltInTargetState ||
            FloatingOverlayUtils.looksLikeVoiceBridgeUrl(targetUrl, cfg.voiceBridgeUrl)
        ) {
            cfg.voiceBridgeCertSha256
        } else {
            ""
        }
    }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        LaunchedEffect(needsInitialUrlResolution) {
            if (needsInitialUrlResolution) {
                val resolved = withContext(Dispatchers.IO) {
                    floatingOverlayStore.getConfig().voiceBridgeUrl.ifBlank {
                        val urls = shortcutRepository.getShortcuts().map { it.url }
                        FloatingOverlayUtils.inferVoiceBridgeUrl(urls).orEmpty()
                    }
                }
                if (resolved.isNotBlank()) {
                    val normalized = FloatingOverlayUtils.normalizeWebUrl(resolved)
                    val pin = FloatingOverlayUtils.extractPinFromUrl(normalized)
                    if (pin.isNotEmpty()) {
                        intentUrlPinState = pin
                        floatingOverlayStore.setVoiceBridgeCertSha256(pin)
                    }
                    activeUrlState = FloatingOverlayUtils.stripPinFromUrl(normalized)
                }
                needsInitialUrlResolution = false
            }
        }

        var showUrlDialog by remember { mutableStateOf(false) }
        var reloadNonce by remember { mutableIntStateOf(0) }
        var canGoBack by remember { mutableStateOf(false) }
        var loadingProgress by remember { mutableIntStateOf(0) }
        var loadError by remember { mutableStateOf<String?>(null) }
        var webViewRef by remember { mutableStateOf<WebView?>(null) }

        val pickSaveDirectoryLauncher = rememberLauncherForActivityResult(PickDirectoryContract) { resolveUri ->
            val pickedUri = resolveUri(contentResolver) ?: return@rememberLauncherForActivityResult
            val label = VoiceBridgeFileManager.describeTreeUri(this, pickedUri)
            floatingOverlayStore.setPhoneSaveDir(pickedUri.toString(), label)
            Toast.makeText(
                this,
                getString(R.string.voice_bridge_save_dir_updated, label),
                Toast.LENGTH_SHORT,
            ).show()
            val quoted = JSONObject.quote(label)
            webViewRef?.evaluateJavascript(
                "window.__onPhoneSaveDirChanged && window.__onPhoneSaveDirChanged($quoted);",
                null,
            )
        }

        val pickUploadFilesLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenMultipleDocuments(),
        ) { uris ->
            pendingFileChooserCallback?.onReceiveValue(
                uris.takeIf { it.isNotEmpty() }?.toTypedArray(),
            )
            pendingFileChooserCallback = null
        }

        BackHandler(enabled = canGoBack) {
            webViewRef?.goBack()
        }

        val configState by floatingOverlayStore.config.collectAsState()
        val activeUrl = activeUrlState
        val effectivePin = intentUrlPinState
            .ifBlank { FloatingOverlayUtils.extractPinFromUrl(activeUrl) }
            .ifBlank {
                if (
                    isBuiltInTargetState ||
                    FloatingOverlayUtils.looksLikeVoiceBridgeUrl(activeUrl, configState.voiceBridgeUrl)
                ) {
                    configState.voiceBridgeCertSha256
                } else {
                    ""
                }
            }
        val titleText = customTitleState.ifBlank { stringResource(R.string.voice_bridge_title) }
        val hostLabel = FloatingOverlayUtils.extractHostLabel(activeUrl)
        val subtitleText = hostLabel?.let { host ->
            if (activeUrl.startsWith("https://", ignoreCase = true) && effectivePin.isNotEmpty()) {
                "🔒 $host"
            } else {
                host
            }
        }
        val isDark = isSystemInDarkTheme()
        val pageBgColor = if (isDark) Color(0xFF0F172A) else Color(0xFFF4F6F9)
        val pageBgColorInt = if (isDark) 0xFF0F172A.toInt() else 0xFFF4F6F9.toInt()

        Scaffold(
            containerColor = pageBgColor,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                TopAppBar(
                    windowInsets = WindowInsets.statusBarsIgnoringVisibility,
                    title = {
                        Column(verticalArrangement = Arrangement.Center) {
                            Text(
                                text = titleText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (subtitleText != null) {
                                Text(
                                    text = subtitleText,
                                    fontSize = FontSize.SMALL,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { onBackPressedDispatcher.onBackPressed() }) {
                            Icon(
                                painter = painterResource(R.drawable.outline_arrow_back_24),
                                contentDescription = stringResource(R.string.accessibility_label_go_back),
                            )
                        }
                    },
                    actions = {
                        ToolbarIcon(
                            painterResource(R.drawable.outline_folder_24),
                            contentDescription = stringResource(R.string.voice_bridge_save_dir_title),
                            onClick = {
                                val currentUri = floatingOverlayStore.getConfig().phoneSaveDirUri
                                    .takeIf { it.isNotBlank() }
                                    ?.toUri()
                                try {
                                    pickSaveDirectoryLauncher.launch(currentUri)
                                } catch (_: ActivityNotFoundException) {
                                    Toast.makeText(this@VoiceBridgeWebActivity, R.string.error_not_supported, Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                        ToolbarIcon(
                            painterResource(R.drawable.outline_refresh_24),
                            contentDescription = stringResource(R.string.floating_overlay_refresh),
                            enabled = activeUrl.isNotBlank(),
                            onClick = {
                                loadError = null
                                if (webViewRef != null) {
                                    webViewRef?.reload()
                                } else {
                                    reloadNonce++
                                }
                            },
                        )
                        ToolbarIcon(
                            painterResource(R.drawable.outline_edit_24),
                            contentDescription = stringResource(R.string.voice_bridge_edit_url),
                            onClick = { showUrlDialog = true },
                        )
                    },
                )
            },
        ) { contentPadding ->
            // Use target IME inset instead of frame-by-frame imePadding so WebView doesn't strobe during keyboard animation
            val bottomInsets = WindowInsets.imeAnimationTarget
                .union(WindowInsets.navigationBars)
                .only(WindowInsetsSides.Bottom)
            Box(
                modifier = Modifier
                    .padding(contentPadding)
                    .windowInsetsPadding(bottomInsets)
                    .fillMaxSize(),
            ) {
                if (activeUrl.isBlank()) {
                    EmptyVoiceBridgeSetup(
                        onSaveUrl = { input ->
                            val normalized = FloatingOverlayUtils.normalizeWebUrl(input)
                            if (normalized.isNotBlank()) {
                                val pin = FloatingOverlayUtils.extractPinFromUrl(normalized)
                                val stripped = FloatingOverlayUtils.stripPinFromUrl(normalized)
                                if (isBuiltInTargetState) {
                                    floatingOverlayStore.setVoiceBridgeUrl(normalized)
                                } else if (pin.isNotEmpty()) {
                                    floatingOverlayStore.setVoiceBridgeCertSha256(pin)
                                }
                                if (pin.isNotEmpty()) {
                                    intentUrlPinState = pin
                                }
                                loadError = null
                                activeUrlState = stripped
                            }
                        },
                    )
                } else {
                    VoiceBridgeWebContent(
                        url = activeUrl,
                        pinnedCertSha256 = effectivePin,
                        reloadNonce = reloadNonce,
                        loadingProgress = loadingProgress,
                        loadError = loadError,
                        pageBgColorInt = pageBgColorInt,
                        jsBridge = remember {
                            AndroidWebBridge(
                                onRequestPickSaveDir = {
                                    runOnUiThread {
                                        val currentUri = floatingOverlayStore.getConfig().phoneSaveDirUri
                                            .takeIf { it.isNotBlank() }
                                            ?.toUri()
                                        try {
                                            pickSaveDirectoryLauncher.launch(currentUri)
                                        } catch (_: ActivityNotFoundException) {
                                            Toast.makeText(
                                                this@VoiceBridgeWebActivity,
                                                R.string.error_not_supported,
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                },
                                onNotifySaveDirChanged = { label ->
                                    val quoted = JSONObject.quote(label)
                                    runOnUiThread {
                                        webViewRef?.evaluateJavascript(
                                            "window.__onPhoneSaveDirChanged && window.__onPhoneSaveDirChanged($quoted);",
                                            null,
                                        )
                                    }
                                },
                                onNotifyDownloadState = { fileName, status, detail ->
                                    val qName = JSONObject.quote(fileName)
                                    val qStatus = JSONObject.quote(status)
                                    val qDetail = JSONObject.quote(detail)
                                    runOnUiThread {
                                        webViewRef?.evaluateJavascript(
                                            "window.__onNativeDownloadState && window.__onNativeDownloadState($qName, $qStatus, $qDetail);",
                                            null,
                                        )
                                    }
                                },
                            )
                        },
                        onOpenFileChooser = { acceptTypes, callback ->
                            pendingFileChooserCallback?.onReceiveValue(null)
                            pendingFileChooserCallback = callback
                            try {
                                pickUploadFilesLauncher.launch(acceptTypes)
                                true
                            } catch (_: ActivityNotFoundException) {
                                pendingFileChooserCallback = null
                                callback.onReceiveValue(null)
                                Toast.makeText(this@VoiceBridgeWebActivity, R.string.error_not_supported, Toast.LENGTH_SHORT).show()
                                false
                            }
                        },
                        onFallbackDownload = { dlUrl, fileName, isApk ->
                            startNativeDownload(
                                url = dlUrl,
                                fileName = fileName,
                                isApk = isApk,
                                onDownloadState = { name, status, detail ->
                                    val qName = JSONObject.quote(name)
                                    val qStatus = JSONObject.quote(status)
                                    val qDetail = JSONObject.quote(detail)
                                    runOnUiThread {
                                        webViewRef?.evaluateJavascript(
                                            "window.__onNativeDownloadState && window.__onNativeDownloadState($qName, $qStatus, $qDetail);",
                                            null,
                                        )
                                    }
                                },
                            )
                        },
                        onWebViewReady = { webViewRef = it },
                        onProgressChanged = { loadingProgress = it },
                        onCanGoBackChanged = { canGoBack = it },
                        onLoadErrorChanged = { loadError = it },
                        onRetry = {
                            loadError = null
                            reloadNonce++
                        },
                        onEditUrl = { showUrlDialog = true },
                    )
                }
            }
        }

        if (showUrlDialog) {
            var urlInput by remember(activeUrl) { mutableStateOf(activeUrl) }
            AlertDialog(
                onDismissRequest = { showUrlDialog = false },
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
                    TextButton(onClick = { showUrlDialog = false }) {
                        Text(stringResource(R.string.dialog_cancel))
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val normalized = FloatingOverlayUtils.normalizeWebUrl(urlInput)
                            if (normalized.isNotBlank()) {
                                val pin = FloatingOverlayUtils.extractPinFromUrl(normalized)
                                val stripped = FloatingOverlayUtils.stripPinFromUrl(normalized)
                                if (isBuiltInTargetState) {
                                    floatingOverlayStore.setVoiceBridgeUrl(normalized)
                                } else if (pin.isNotEmpty()) {
                                    floatingOverlayStore.setVoiceBridgeCertSha256(pin)
                                }
                                if (pin.isNotEmpty()) {
                                    intentUrlPinState = pin
                                }
                                loadError = null
                                activeUrlState = stripped
                                reloadNonce++
                            }
                            showUrlDialog = false
                        },
                    ) {
                        Text(stringResource(R.string.dialog_ok))
                    }
                },
            )
        }
    }

    private fun startNativeDownload(
        url: String,
        fileName: String,
        isApk: Boolean,
        onDownloadState: (fileName: String, status: String, detail: String) -> Unit,
    ) {
        lifecycleScope.launch {
            onDownloadState(fileName, "progress", "0%")
            val customUri = floatingOverlayStore.getConfig().phoneSaveDirUri
            val pinnedSha256 = resolveEffectiveCertPin(url)
            val result = VoiceBridgeFileManager.downloadToPhone(
                context = this@VoiceBridgeWebActivity,
                url = url,
                fileName = fileName,
                isApk = isApk,
                customTreeUri = customUri,
                pinnedCertSha256 = pinnedSha256,
                onProgress = { pct ->
                    onDownloadState(fileName, "progress", "$pct%")
                },
            )
            withContext(Dispatchers.Main) {
                result.onSuccess { outcome ->
                    onDownloadState(fileName, "done", outcome.savedDisplayLocation)
                    Toast.makeText(
                        this@VoiceBridgeWebActivity,
                        getString(R.string.voice_bridge_download_saved, outcome.savedDisplayLocation),
                        Toast.LENGTH_LONG,
                    ).show()
                    outcome.apkFileToInstall?.let { apkFile ->
                        VoiceBridgeFileManager.launchApkInstaller(this@VoiceBridgeWebActivity, apkFile)
                    }
                }.onFailure { err ->
                    val errMsg = err.message ?: "Error"
                    onDownloadState(fileName, "error", errMsg)
                    Toast.makeText(
                        this@VoiceBridgeWebActivity,
                        getString(R.string.voice_bridge_download_failed, errMsg),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    inner class AndroidWebBridge(
        private val onRequestPickSaveDir: () -> Unit,
        private val onNotifySaveDirChanged: (String) -> Unit,
        private val onNotifyDownloadState: (fileName: String, status: String, detail: String) -> Unit,
    ) {
        @JavascriptInterface
        fun isAvailable(): Boolean = true

        @JavascriptInterface
        fun getSaveDirLabel(): String =
            floatingOverlayStore.getConfig().phoneSaveDirLabel.ifBlank {
                getString(R.string.voice_bridge_save_dir_default)
            }

        @JavascriptInterface
        fun pickSaveDir() {
            onRequestPickSaveDir()
        }

        @JavascriptInterface
        fun clearSaveDir() {
            floatingOverlayStore.setPhoneSaveDir("", "")
            onNotifySaveDirChanged(getString(R.string.voice_bridge_save_dir_default))
        }

        @JavascriptInterface
        fun copyText(text: String) {
            runOnUiThread {
                val clipboard = getSystemService<ClipboardManager>()
                clipboard?.setPrimaryClip(ClipData.newPlainText("VoiceBridge", text))
                Toast.makeText(
                    this@VoiceBridgeWebActivity,
                    getString(R.string.voice_bridge_copied),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }

        @JavascriptInterface
        fun openExternalUrl(url: String) {
            runOnUiThread {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                } catch (_: Exception) {
                    Toast.makeText(
                        this@VoiceBridgeWebActivity,
                        getString(R.string.error_not_supported),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }

        @JavascriptInterface
        fun downloadFile(url: String, fileName: String, isApk: Boolean) {
            startNativeDownload(
                url = url,
                fileName = fileName,
                isApk = isApk,
                onDownloadState = onNotifyDownloadState,
            )
        }
    }

    companion object {
        private const val EXTRA_URL = "ch.rmy.android.http_shortcuts.voice_bridge_url"
        private const val EXTRA_TITLE = "ch.rmy.android.http_shortcuts.voice_bridge_title"
        private const val EXTRA_IS_BUILT_IN = "ch.rmy.android.http_shortcuts.voice_bridge_built_in"

        fun createIntent(
            context: Context,
            url: String = "",
            title: String? = null,
            isBuiltIn: Boolean = true,
        ): Intent =
            Intent(context, VoiceBridgeWebActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                if (!title.isNullOrBlank()) {
                    putExtra(EXTRA_TITLE, title)
                }
                putExtra(EXTRA_IS_BUILT_IN, isBuiltIn)
            }
    }
}

@Composable
private fun EmptyVoiceBridgeSetup(
    onSaveUrl: (String) -> Unit,
) {
    var urlInput by remember { mutableStateOf("http://") }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(Spacing.BIG),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Spacing.MEDIUM),
        ) {
            Text(
                text = stringResource(R.string.voice_bridge_url_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                label = { Text(stringResource(R.string.voice_bridge_url_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { onSaveUrl(urlInput) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.voice_bridge_connect))
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
private fun VoiceBridgeWebContent(
    url: String,
    pinnedCertSha256: String,
    reloadNonce: Int,
    loadingProgress: Int,
    loadError: String?,
    pageBgColorInt: Int,
    jsBridge: VoiceBridgeWebActivity.AndroidWebBridge,
    onOpenFileChooser: (acceptTypes: Array<String>, callback: ValueCallback<Array<Uri>>) -> Boolean,
    onFallbackDownload: (url: String, fileName: String, isApk: Boolean) -> Unit,
    onWebViewReady: (WebView) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onCanGoBackChanged: (Boolean) -> Unit,
    onLoadErrorChanged: (String?) -> Unit,
    onRetry: () -> Unit,
    onEditUrl: () -> Unit,
) {
    val latestPinnedSha256 by rememberUpdatedState(pinnedCertSha256)
    val webView = rememberWebView { context, _ ->
        WebView(context).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            setBackgroundColor(pageBgColorInt)
            with(settings) {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowContentAccess = true
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
            addJavascriptInterface(jsBridge, "AndroidBridge")
            setDownloadListener { dlUrl, _userAgent, contentDisposition, mimetype, _contentLength ->
                val guessedName = URLUtil.guessFileName(dlUrl, contentDisposition, mimetype)
                val isApk = guessedName.endsWith(".apk", ignoreCase = true) ||
                    mimetype.equals("application/vnd.android.package-archive", ignoreCase = true)
                onFallbackDownload(dlUrl, guessedName, isApk)
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    onProgressChanged(newProgress)
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>,
                    fileChooserParams: FileChooserParams?,
                ): Boolean {
                    val types = fileChooserParams?.acceptTypes
                        ?.filter { it.isNotBlank() }
                        ?.takeIf { it.isNotEmpty() }
                        ?.toTypedArray()
                        ?: arrayOf("*/*")
                    return onOpenFileChooser(types, filePathCallback)
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val scheme = request.url.scheme?.lowercase()
                    return scheme != "http" && scheme != "https"
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    onLoadErrorChanged(null)
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    onCanGoBackChanged(view.canGoBack())
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError,
                ) {
                    super.onReceivedError(view, request, error)
                    if (request.isForMainFrame) {
                        val desc = error.description?.toString()?.takeIf { it.isNotBlank() } ?: "Error ${error.errorCode}"
                        onLoadErrorChanged(desc)
                    }
                }

                override fun onReceivedSslError(
                    view: WebView,
                    handler: SslErrorHandler,
                    error: SslError,
                ) {
                    val expectedPin = latestPinnedSha256
                    if (VoiceBridgeTlsHelper.matchesPinnedFingerprint(error.certificate, expectedPin)) {
                        handler.proceed()
                        return
                    }
                    handler.cancel()
                    val actualShort = VoiceBridgeTlsHelper.extractX509Certificate(error.certificate)
                        ?.let { VoiceBridgeTlsHelper.computeCertSha256Hex(it) }
                        ?.let { FloatingOverlayUtils.formatCertSha256Short(it) }
                    val msg = when {
                        expectedPin.isBlank() -> view.context.getString(R.string.voice_bridge_ssl_error_no_pin)
                        actualShort != null -> view.context.getString(R.string.voice_bridge_ssl_error_mismatch, actualShort)
                        else -> view.context.getString(R.string.voice_bridge_ssl_error_invalid_cert)
                    }
                    onLoadErrorChanged(msg)
                }
            }
        }
    }

    if (webView == null) {
        NoWebViewError(Modifier.fillMaxSize())
        return
    }

    SideEffect {
        webView.setBackgroundColor(pageBgColorInt)
    }

    LaunchedEffect(webView) {
        onWebViewReady(webView)
    }

    LaunchedEffect(url, reloadNonce) {
        onLoadErrorChanged(null)
        webView.loadUrl(url)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { webView },
            onReset = NoOpUpdate,
            onRelease = { view ->
                view.removeJavascriptInterface("AndroidBridge")
                view.destroy()
            },
        )

        if (loadingProgress in 1..99) {
            LinearProgressIndicator(
                progress = { loadingProgress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
            )
        }

        if (!loadError.isNullOrBlank()) {
            Card(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(Spacing.MEDIUM)
                    .widthIn(max = 360.dp),
            ) {
                Column(
                    modifier = Modifier.padding(Spacing.MEDIUM),
                    verticalArrangement = Arrangement.spacedBy(Spacing.SMALL),
                ) {
                    Text(
                        text = stringResource(R.string.voice_bridge_load_error, loadError),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.SMALL)) {
                        Button(onClick = onRetry) {
                            Text(stringResource(R.string.floating_overlay_retry))
                        }
                        OutlinedButton(onClick = onEditUrl) {
                            Text(stringResource(R.string.voice_bridge_edit_url))
                        }
                    }
                }
            }
        }
    }
}
