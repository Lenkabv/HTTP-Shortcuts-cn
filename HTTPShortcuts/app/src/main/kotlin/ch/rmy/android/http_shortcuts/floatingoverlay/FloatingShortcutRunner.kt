package ch.rmy.android.http_shortcuts.floatingoverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import ch.rmy.android.framework.extensions.logException
import ch.rmy.android.framework.extensions.takeUnlessEmpty
import ch.rmy.android.framework.extensions.truncate
import ch.rmy.android.framework.utils.UUIDUtils.newUUID
import ch.rmy.android.http_shortcuts.R
import ch.rmy.android.http_shortcuts.activities.execute.DialogHandle
import ch.rmy.android.http_shortcuts.activities.execute.ExecuteDialogState
import ch.rmy.android.http_shortcuts.activities.execute.ExecutionStarter
import ch.rmy.android.http_shortcuts.data.domains.certificate_pins.CertificatePinRepository
import ch.rmy.android.http_shortcuts.data.domains.request_headers.RequestHeaderRepository
import ch.rmy.android.http_shortcuts.data.domains.request_parameters.RequestParameterRepository
import ch.rmy.android.http_shortcuts.data.domains.shortcuts.ShortcutId
import ch.rmy.android.http_shortcuts.data.domains.shortcuts.ShortcutRepository
import ch.rmy.android.http_shortcuts.data.domains.variables.GlobalVariableRepository
import ch.rmy.android.http_shortcuts.data.domains.working_directories.WorkingDirectoryRepository
import ch.rmy.android.http_shortcuts.data.enums.ResponseSuccessOutput
import ch.rmy.android.http_shortcuts.data.enums.SecurityPolicy
import ch.rmy.android.http_shortcuts.data.enums.ShortcutExecutionType
import ch.rmy.android.http_shortcuts.data.enums.ShortcutTriggerType
import ch.rmy.android.http_shortcuts.data.models.Shortcut
import ch.rmy.android.http_shortcuts.exceptions.NoActivityAvailableException
import ch.rmy.android.http_shortcuts.extensions.getRequestHeadersForShortcut
import ch.rmy.android.http_shortcuts.extensions.getRequestParametersForShortcut
import ch.rmy.android.http_shortcuts.extensions.getSafeName
import ch.rmy.android.http_shortcuts.extensions.resolve
import ch.rmy.android.http_shortcuts.extensions.shouldIncludeInHistory
import ch.rmy.android.http_shortcuts.history.HistoryEvent
import ch.rmy.android.http_shortcuts.history.HistoryEventLogger
import ch.rmy.android.http_shortcuts.http.ErrorResponse
import ch.rmy.android.http_shortcuts.http.HttpRequester
import ch.rmy.android.http_shortcuts.http.ShortcutResponse
import ch.rmy.android.http_shortcuts.utils.ErrorFormatter
import ch.rmy.android.http_shortcuts.utils.HTMLUtil
import ch.rmy.android.http_shortcuts.utils.LocaleHelper
import ch.rmy.android.http_shortcuts.variables.VariableManager
import ch.rmy.android.http_shortcuts.variables.VariableResolver
import ch.rmy.android.http_shortcuts.variables.Variables
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class FloatingShortcutRunner
@Inject
constructor(
    private val context: Context,
    private val shortcutRepository: ShortcutRepository,
    private val requestHeaderRepository: RequestHeaderRepository,
    private val requestParameterRepository: RequestParameterRepository,
    private val globalVariableRepository: GlobalVariableRepository,
    private val certificatePinRepository: CertificatePinRepository,
    private val workingDirectoryRepository: WorkingDirectoryRepository,
    private val variableResolver: VariableResolver,
    private val httpRequester: HttpRequester,
    private val errorFormatter: ErrorFormatter,
    private val historyEventLogger: HistoryEventLogger,
    private val executionStarter: ExecutionStarter,
    private val localeHelper: LocaleHelper,
    private val floatingOverlayStore: FloatingOverlayStore,
) {
    sealed interface SilentResult {
        data class Success(val message: String) : SilentResult
        data class FallbackLaunched(val shortcutName: String) : SilentResult
        data class Error(val message: String) : SilentResult
    }

    sealed interface ImageResult {
        data class Success(val bitmap: Bitmap, val resolvedUrl: String) : ImageResult
        data class Error(val message: String) : ImageResult
    }

    private val silentDialogHandle = object : DialogHandle {
        override suspend fun <T : Any> showDialog(dialogState: ExecuteDialogState<T>): T {
            throw NoActivityAvailableException()
        }
    }

    suspend fun executeSilent(shortcutId: ShortcutId): SilentResult {
        val localized = localeHelper.createLocalizedContext(context)
        val shortcut = try {
            shortcutRepository.getShortcutById(shortcutId)
        } catch (_: NoSuchElementException) {
            return SilentResult.Error(localized.getString(R.string.shortcut_not_found))
        }

        val shortcutName = shortcut.getSafeName(localized)
        if (shortcut.executionType != ShortcutExecutionType.HTTP) {
            executionStarter.execute(shortcutId, ShortcutTriggerType.WIDGET)
            return SilentResult.FallbackLaunched(shortcutName)
        }

        if (shortcut.shouldIncludeInHistory()) {
            historyEventLogger.logEvent(
                HistoryEvent.ShortcutTriggered(
                    shortcutName = shortcut.name,
                    trigger = ShortcutTriggerType.WIDGET,
                ),
            )
        }

        return try {
            val headers = requestHeaderRepository.getRequestHeadersForShortcut(shortcut)
            val parameters = requestParameterRepository.getRequestParametersForShortcut(shortcut)
            val variableManager = VariableManager(
                globalVariables = globalVariableRepository.getGlobalVariables(),
            )
            try {
                variableResolver.resolve(
                    variableManager = variableManager,
                    shortcut = shortcut,
                    headers = headers,
                    parameters = parameters,
                    dialogHandle = silentDialogHandle,
                )
            } catch (_: NoActivityAvailableException) {
                executionStarter.execute(shortcutId, ShortcutTriggerType.WIDGET)
                return SilentResult.FallbackLaunched(shortcutName)
            }

            val storeDirectoryUri = shortcut.responseStoreDirectoryId?.let { dirId ->
                try {
                    workingDirectoryRepository.getWorkingDirectoryById(dirId).directory
                } catch (_: NoSuchElementException) {
                    null
                }
            }

            val variableValues = variableManager.getVariableValues()
            val resolvedUrl = Variables.rawPlaceholdersToResolvedValues(shortcut.url, variableValues).trim()
            val effectiveShortcut = applyVoiceBridgePinIfNeeded(shortcut, resolvedUrl)

            val response = httpRequester.executeShortcut(
                context = context,
                shortcut = effectiveShortcut,
                headers = headers,
                parameters = parameters,
                storeDirectoryUri = storeDirectoryUri,
                sessionId = "${shortcut.id}_${newUUID()}",
                variableValues = variableValues,
                useCookieJar = shortcut.acceptCookies,
                certificatePins = certificatePinRepository.getCertificatePins(),
            )

            val message = buildSuccessMessage(shortcut, shortcutName, response, variableManager)
            cleanupTempFileIfNeeded(shortcut, response)
            SilentResult.Success(message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errMsg = buildErrorMessage(shortcutName, e)
            if (shortcut.shouldIncludeInHistory()) {
                historyEventLogger.logEvent(
                    HistoryEvent.Error(
                        shortcutName = shortcutName,
                        error = errMsg,
                    ),
                )
            }
            if (e !is IOException && e !is ErrorResponse) {
                logException(e)
            }
            SilentResult.Error(errMsg)
        }
    }

    suspend fun resolveUrl(shortcutId: ShortcutId): String? {
        val shortcut = try {
            shortcutRepository.getShortcutById(shortcutId)
        } catch (_: NoSuchElementException) {
            return null
        }

        return try {
            val headers = requestHeaderRepository.getRequestHeadersForShortcut(shortcut)
            val parameters = requestParameterRepository.getRequestParametersForShortcut(shortcut)
            val variableManager = VariableManager(
                globalVariables = globalVariableRepository.getGlobalVariables(),
            )
            variableResolver.resolve(
                variableManager = variableManager,
                shortcut = shortcut,
                headers = headers,
                parameters = parameters,
                dialogHandle = silentDialogHandle,
            )
            Variables.rawPlaceholdersToResolvedValues(shortcut.url, variableManager.getVariableValues())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            shortcut.url
        }
    }

    suspend fun fetchImage(shortcutId: ShortcutId, scopeOverride: String?): ImageResult {
        val localized = localeHelper.createLocalizedContext(context)
        val shortcut = try {
            shortcutRepository.getShortcutById(shortcutId)
        } catch (_: NoSuchElementException) {
            return ImageResult.Error(localized.getString(R.string.shortcut_not_found))
        }

        val shortcutName = shortcut.getSafeName(localized)
        if (shortcut.executionType != ShortcutExecutionType.HTTP) {
            return ImageResult.Error(localized.getString(R.string.floating_overlay_error_not_http))
        }

        val effectiveShortcut = if (scopeOverride != null) {
            shortcut.copy(
                url = FloatingOverlayUtils.rewriteScopeQueryParam(shortcut.url, scopeOverride),
            )
        } else {
            shortcut
        }

        return try {
            val headers = requestHeaderRepository.getRequestHeadersForShortcut(shortcut)
            val parameters = requestParameterRepository.getRequestParametersForShortcut(shortcut)
            val variableManager = VariableManager(
                globalVariables = globalVariableRepository.getGlobalVariables(),
            )
            variableResolver.resolve(
                variableManager = variableManager,
                shortcut = effectiveShortcut,
                headers = headers,
                parameters = parameters,
                dialogHandle = silentDialogHandle,
            )

            val variableValues = variableManager.getVariableValues()
            val resolvedTargetUrl = Variables.rawPlaceholdersToResolvedValues(effectiveShortcut.url, variableValues).trim()
            val pinnedShortcut = applyVoiceBridgePinIfNeeded(effectiveShortcut, resolvedTargetUrl)

            val response = httpRequester.executeShortcut(
                context = context,
                shortcut = pinnedShortcut,
                headers = headers,
                parameters = parameters,
                storeDirectoryUri = null,
                sessionId = "${shortcut.id}_${newUUID()}",
                variableValues = variableValues,
                useCookieJar = shortcut.acceptCookies,
                certificatePins = certificatePinRepository.getCertificatePins(),
            )

            val bitmap = withContext(Dispatchers.IO) {
                decodeBitmapFromResponse(response)
            }
            val resolvedUrl = response.url
            cleanupTempFileIfNeeded(effectiveShortcut, response)

            if (bitmap != null) {
                ImageResult.Success(bitmap = bitmap, resolvedUrl = resolvedUrl)
            } else {
                val bodyMsg = try {
                    FloatingOverlayUtils.extractBridgeMessage(response.getContentAsString(context))
                } catch (_: Exception) {
                    null
                }
                ImageResult.Error(
                    bodyMsg ?: localized.getString(
                        R.string.floating_overlay_error_not_image,
                        response.contentType ?: "unknown",
                    ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: NoActivityAvailableException) {
            ImageResult.Error(localized.getString(R.string.floating_overlay_error_interactive_variable))
        } catch (e: Exception) {
            if (e !is IOException && e !is ErrorResponse) {
                logException(e)
            }
            ImageResult.Error(buildErrorMessage(shortcutName, e))
        }
    }

    private fun applyVoiceBridgePinIfNeeded(shortcut: Shortcut, resolvedUrl: String): Shortcut {
        if (shortcut.securityPolicy != null || !resolvedUrl.startsWith("https://", ignoreCase = true)) {
            return shortcut
        }
        val urlPin = FloatingOverlayUtils.extractPinFromUrl(resolvedUrl)
        val pin = urlPin.ifBlank {
            val cfg = floatingOverlayStore.getConfig()
            if (FloatingOverlayUtils.looksLikeVoiceBridgeUrl(resolvedUrl, cfg.voiceBridgeUrl)) {
                cfg.voiceBridgeCertSha256
            } else {
                ""
            }
        }
        return if (pin.isNotEmpty()) {
            shortcut.copy(securityPolicy = SecurityPolicy.FingerprintOnly(pin))
        } else {
            shortcut
        }
    }

    private suspend fun buildSuccessMessage(
        shortcut: Shortcut,
        shortcutName: String,
        response: ShortcutResponse,
        variableManager: VariableManager,
    ): String {
        val localized = localeHelper.createLocalizedContext(context)
        val rawBody = withContext(Dispatchers.IO) {
            try {
                response.getContentAsString(context)
            } catch (_: Exception) {
                null
            }
        }
        val bridgeMessage = FloatingOverlayUtils.extractBridgeMessage(rawBody)
        if (!bridgeMessage.isNullOrEmpty()) {
            return bridgeMessage
        }

        return when (shortcut.responseSuccessOutput) {
            ResponseSuccessOutput.MESSAGE -> {
                shortcut.responseSuccessMessage
                    .takeUnlessEmpty()
                    ?.let { Variables.rawPlaceholdersToResolvedValues(it, variableManager.getVariableValues()) }
                    ?: localized.getString(R.string.executed, shortcutName)
            }
            ResponseSuccessOutput.RESPONSE -> {
                rawBody
                    ?.truncate(TOAST_MAX_LENGTH)
                    ?.let { HTMLUtil.toSpanned(it).toString().trim() }
                    ?.ifBlank { null }
                    ?: localized.getString(R.string.executed, shortcutName)
            }
            ResponseSuccessOutput.NONE -> localized.getString(R.string.executed, shortcutName)
        }
    }

    private fun buildErrorMessage(shortcutName: String, error: Throwable): String {
        if (error is ErrorResponse) {
            val bodyMsg = try {
                FloatingOverlayUtils.extractBridgeMessage(error.shortcutResponse.getContentAsString(context))
            } catch (_: Exception) {
                null
            }
            if (!bodyMsg.isNullOrEmpty()) {
                return "HTTP ${error.shortcutResponse.statusCode}: $bodyMsg"
            }
        }
        return errorFormatter.getPrettyError(error, shortcutName, includeBody = false)
    }

    private fun decodeBitmapFromResponse(response: ShortcutResponse): Bitmap? {
        val uri = response.contentFile?.uri ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openUriStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null
        }

        var sampleSize = 1
        while (
            (bounds.outWidth / sampleSize) > MAX_BITMAP_DIMENSION ||
            (bounds.outHeight / sampleSize) > MAX_BITMAP_DIMENSION
        ) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return openUriStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        }
    }

    private fun openUriStream(uri: Uri) =
        if (uri.scheme.equals("file", ignoreCase = true) && uri.path != null) {
            File(uri.path!!).inputStream()
        } else {
            context.contentResolver.openInputStream(uri)
        }

    private fun cleanupTempFileIfNeeded(shortcut: Shortcut, response: ShortcutResponse) {
        if (shortcut.responseStoreDirectoryId != null) {
            return
        }
        val uri = response.contentFile?.uri ?: return
        if (uri.scheme.equals("file", ignoreCase = true) && uri.path != null) {
            try {
                File(uri.path!!).delete()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private const val TOAST_MAX_LENGTH = 200
        private const val MAX_BITMAP_DIMENSION = 4096
    }
}
