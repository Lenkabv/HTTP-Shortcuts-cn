package ch.rmy.android.http_shortcuts.floatingoverlay

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import ch.rmy.android.http_shortcuts.R
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object VoiceBridgeFileManager {

    data class DownloadOutcome(
        val savedDisplayLocation: String,
        val apkFileToInstall: File?,
    )

    fun describeTreeUri(context: Context, treeUri: Uri): String {
        val treeDoc = DocumentFile.fromTreeUri(context, treeUri)
        val docId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Exception) {
            null
        }
        return FloatingOverlayUtils.formatTreeDocumentLabel(docId, treeDoc?.name)
    }

    suspend fun downloadToPhone(
        context: Context,
        url: String,
        fileName: String,
        isApk: Boolean,
        customTreeUri: String,
        pinnedCertSha256: String = "",
        onProgress: (Int) -> Unit,
    ): Result<DownloadOutcome> = withContext(Dispatchers.IO) {
        val safeName = FloatingOverlayUtils.sanitizeDownloadFileName(fileName)
        val subFolder = if (isApk) "apk_install" else "bridge_downloads"
        val cacheDir = File(context.cacheDir, subFolder).apply { mkdirs() }
        if (isApk) {
            cacheDir.listFiles()?.forEach { oldFile ->
                try {
                    oldFile.delete()
                } catch (_: Exception) {
                }
            }
        }
        val tempFile = File(cacheDir, "${System.currentTimeMillis()}_$safeName")

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                if (this is HttpsURLConnection && pinnedCertSha256.isNotBlank()) {
                    VoiceBridgeTlsHelper.createPinnedSslConfig(pinnedCertSha256)?.let { pinned ->
                        sslSocketFactory = pinned.sslSocketFactory
                        hostnameVerifier = pinned.hostnameVerifier
                    }
                }
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 60_000
                doInput = true
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(IOException("HTTP $code"))
            }

            val totalBytes = connection.contentLengthLong
            var downloaded = 0L
            var lastReportedPct = -1

            connection.inputStream.use { input ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(65_536)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0) {
                            val pct = ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastReportedPct && (pct - lastReportedPct >= 5 || pct == 100)) {
                                lastReportedPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                    output.flush()
                }
            }

            val savedLocation = if (customTreeUri.isNotBlank()) {
                saveTempFileToTreeUri(context, tempFile, safeName, customTreeUri.toUri())
            } else {
                saveTempFileToDefaultDownloads(context, tempFile, safeName, isApk)
            }

            val apkCopy = if (isApk) tempFile else null
            if (!isApk) {
                try {
                    tempFile.delete()
                } catch (_: Exception) {
                }
            }
            Result.success(DownloadOutcome(savedDisplayLocation = savedLocation, apkFileToInstall = apkCopy))
        } catch (e: Exception) {
            try {
                tempFile.delete()
            } catch (_: Exception) {
            }
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    private fun saveTempFileToTreeUri(
        context: Context,
        tempFile: File,
        safeName: String,
        treeUri: Uri,
    ): String {
        val treeDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("Cannot access selected directory")
        if (!treeDoc.isDirectory || !treeDoc.canWrite()) {
            throw IOException("Selected directory is not writable")
        }

        val uniqueName = pickUniqueSafName(treeDoc, safeName)
        val mime = guessMimeType(uniqueName)
        val created = treeDoc.createFile(mime, uniqueName)
            ?: throw IOException("Failed to create file in selected directory")

        context.contentResolver.openOutputStream(created.uri)?.use { out ->
            tempFile.inputStream().use { input ->
                input.copyTo(out, bufferSize = 65_536)
            }
            out.flush()
        } ?: throw IOException("Unable to open destination file stream")

        val dirLabel = describeTreeUri(context, treeUri)
        return "$dirLabel/$uniqueName"
    }

    private fun saveTempFileToDefaultDownloads(
        context: Context,
        tempFile: File,
        safeName: String,
        isApk: Boolean,
    ): String {
        val mime = if (isApk) "application/vnd.android.package-archive" else guessMimeType(safeName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PhoneVoiceBridge")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Failed to create entry in Downloads")
            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    tempFile.inputStream().use { input ->
                        input.copyTo(out, bufferSize = 65_536)
                    }
                    out.flush()
                } ?: throw IOException("Failed to write to Downloads")
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(itemUri, doneValues, null, null)
            } catch (e: Exception) {
                try {
                    resolver.delete(itemUri, null, null)
                } catch (_: Exception) {
                }
                throw e
            }
            return "Download/PhoneVoiceBridge/$safeName"
        }

        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        dir.mkdirs()
        val destFile = pickUniqueLocalFile(dir, safeName)
        tempFile.inputStream().use { input ->
            destFile.outputStream().use { out ->
                input.copyTo(out, bufferSize = 65_536)
            }
        }
        return destFile.absolutePath
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                context,
                context.getString(R.string.voice_bridge_need_install_permission),
                Toast.LENGTH_LONG,
            ).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri(),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
            }
            return false
        }

        val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.provider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(installIntent)
            true
        } catch (e: Exception) {
            Toast.makeText(
                context,
                e.message ?: context.getString(R.string.error_not_supported),
                Toast.LENGTH_LONG,
            ).show()
            false
        }
    }

    private fun pickUniqueSafName(dir: DocumentFile, rawName: String): String {
        if (dir.findFile(rawName) == null) {
            return rawName
        }
        val dotIdx = rawName.lastIndexOf('.')
        val stem = if (dotIdx > 0) rawName.substring(0, dotIdx) else rawName
        val ext = if (dotIdx > 0) rawName.substring(dotIdx) else ""
        var counter = 1
        while (true) {
            val candidate = "$stem ($counter)$ext"
            if (dir.findFile(candidate) == null) {
                return candidate
            }
            counter++
        }
    }

    private fun pickUniqueLocalFile(dir: File, rawName: String): File {
        var candidate = File(dir, rawName)
        if (!candidate.exists()) {
            return candidate
        }
        val dotIdx = rawName.lastIndexOf('.')
        val stem = if (dotIdx > 0) rawName.substring(0, dotIdx) else rawName
        val ext = if (dotIdx > 0) rawName.substring(dotIdx) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "$stem ($counter)$ext")
            counter++
        }
        return candidate
    }

    private fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        }
        return URLConnection.guessContentTypeFromName(fileName) ?: "application/octet-stream"
    }
}
