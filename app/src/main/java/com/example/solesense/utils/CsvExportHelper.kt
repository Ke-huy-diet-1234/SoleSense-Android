package com.example.solesense.utils

import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CsvSaveResult(
    val fileName: String,
    val displayLocation: String,
    val uri: Uri? = null
)

/**
 * Tiện ích lưu và chia sẻ file CSV (UTF-8 BOM) tương thích Android 8.0–16 (minSdk 26 .. targetSdk 36)
 * mà KHÔNG cần xin quyền WRITE_EXTERNAL_STORAGE / READ_EXTERNAL_STORAGE:
 * - API 29+ (Android 10+): lưu trực tiếp vào Downloads/SoleSense qua MediaStore.Downloads.
 * - API 26–28 (Android 8–9): dùng SAF CreateDocument -> writeCsvToUri(...) (hoặc fallback thư mục app).
 * - Chia sẻ nhanh: lưu tạm vào cacheDir/exports/ và chia sẻ qua FileProvider + ACTION_SEND.
 */
object CsvExportHelper {
    const val CSV_MIME_TYPE = "text/csv"
    private const val UTF8_BOM = "\uFEFF"
    private const val EXPORT_SUBFOLDER = "SoleSense"
    private const val CACHE_EXPORT_DIR = "exports"
    private const val CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L

    fun canSaveDirectlyToDownloads(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    fun buildDailyFileName(prefix: String, nowMillis: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(nowMillis))
        return sanitizeFileName("${prefix}_${stamp}.csv")
    }

    fun buildAuditFileName(auditCode: String): String {
        val cleanCode = auditCode.trim().ifBlank {
            SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        }
        return sanitizeFileName("SoleSense_BienBanKiemKe_${cleanCode}.csv")
    }

    fun sanitizeFileName(rawName: String): String {
        val trimmed = rawName.trim().ifBlank { "SoleSense_Report.csv" }
        val base = trimmed
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
            .ifBlank { "SoleSense_Report" }
        return if (base.endsWith(".csv", ignoreCase = true)) base else "$base.csv"
    }

    fun ensureUtf8BomBytes(csvContent: String): ByteArray {
        val normalized = if (csvContent.startsWith(UTF8_BOM)) csvContent else "$UTF8_BOM$csvContent"
        return normalized.toByteArray(Charsets.UTF_8)
    }

    /**
     * Lưu trực tiếp vào thư mục Downloads/SoleSense trên Android 10+ (API 29+).
     * Trên Android 8–9 nếu gọi trực tiếp mà không qua SAF CreateDocument, lưu an toàn vào
     * thư mục Documents/SoleSense riêng của ứng dụng (không cần quyền bộ nhớ).
     */
    fun saveCsvToDownloads(
        context: Context,
        fileName: String,
        csvContent: String
    ): Result<CsvSaveResult> = runCatching {
        val safeName = sanitizeFileName(fileName)
        val payload = ensureUtf8BomBytes(csvContent)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, CSV_MIME_TYPE)
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/$EXPORT_SUBFOLDER"
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val itemUri = resolver.insert(collection, values)
                ?: throw IOException("Không thể tạo file trong thư mục Downloads.")

            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    out.write(payload)
                    out.flush()
                } ?: throw IOException("Không thể mở luồng ghi tệp CSV.")

                val publishValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(itemUri, publishValues, null, null)

                CsvSaveResult(
                    fileName = safeName,
                    displayLocation = "Downloads/$EXPORT_SUBFOLDER/$safeName",
                    uri = itemUri
                )
            } catch (err: Exception) {
                runCatching { resolver.delete(itemUri, null, null) }
                throw err
            }
        } else {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
                ?: context.filesDir
            val targetDir = File(baseDir, EXPORT_SUBFOLDER).apply { mkdirs() }
            val targetFile = File(targetDir, safeName)
            targetFile.writeBytes(payload)
            CsvSaveResult(
                fileName = safeName,
                displayLocation = targetFile.absolutePath,
                uri = Uri.fromFile(targetFile)
            )
        }
    }

    /**
     * Ghi nội dung CSV (UTF-8 BOM) vào Uri do người dùng chọn qua SAF CreateDocument (API 26–36).
     */
    fun writeCsvToUri(
        context: Context,
        uri: Uri,
        fileName: String,
        csvContent: String
    ): Result<CsvSaveResult> = runCatching {
        val safeName = sanitizeFileName(fileName)
        val payload = ensureUtf8BomBytes(csvContent)
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(payload)
            out.flush()
        } ?: throw IOException("Không thể ghi vào tệp đã chọn.")

        CsvSaveResult(
            fileName = safeName,
            displayLocation = safeName,
            uri = uri
        )
    }

    /**
     * Xuất file tạm vào cacheDir/exports/ và mở Android Share Sheet qua FileProvider.
     */
    fun shareCsv(
        context: Context,
        fileName: String,
        csvContent: String,
        chooserTitle: String = "Chia sẻ báo cáo CSV"
    ): Result<Unit> = runCatching {
        val safeName = sanitizeFileName(fileName)
        val exportDir = File(context.cacheDir, CACHE_EXPORT_DIR).apply { mkdirs() }
        pruneOldExports(exportDir)

        val file = File(exportDir, safeName)
        file.writeBytes(ensureUtf8BomBytes(csvContent))

        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, file)

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = CSV_MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, safeName)
            putExtra(Intent.EXTRA_TEXT, "Báo cáo vận hành SoleSense: $safeName")
            clipData = ClipData.newRawUri(safeName, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
    }

    private fun pruneOldExports(exportDir: File) {
        val cutoff = System.currentTimeMillis() - CACHE_MAX_AGE_MS
        exportDir.listFiles()?.forEach { f ->
            if (f.isFile && f.lastModified() < cutoff) {
                runCatching { f.delete() }
            }
        }
    }
}
