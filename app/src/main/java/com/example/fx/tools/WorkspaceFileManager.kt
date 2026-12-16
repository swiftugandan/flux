package com.example.fx.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class WorkspaceFileItem(
    val name: String,
    val sizeBytes: Long,
    val modifiedAt: Long
)

data class ImportedDocument(
    val fileName: String,
    val textPreview: String,
    val sizeBytes: Long
)

class WorkspaceFileManager(private val context: Context) {

    private val workspaceDir: File
        get() = File(context.filesDir, "flux_workspace").apply { if (!exists()) mkdirs() }

    private val attachmentsDir: File
        get() = File(context.filesDir, "flux_attachments").apply { if (!exists()) mkdirs() }

    private val _files = MutableStateFlow<List<WorkspaceFileItem>>(emptyList())
    val files: StateFlow<List<WorkspaceFileItem>> = _files.asStateFlow()

    init {
        refreshFiles()
    }

    fun refreshFiles() {
        val list = workspaceDir.listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?.map {
                WorkspaceFileItem(
                    name = it.name,
                    sizeBytes = it.length(),
                    modifiedAt = it.lastModified()
                )
            } ?: emptyList()
        _files.value = list
    }

    fun resolveSafeFile(rawName: String): File {
        val sanitized = rawName
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
            .trim()
            .ifBlank { "untitled.txt" }
        val target = File(workspaceDir, sanitized).canonicalFile
        val root = workspaceDir.canonicalFile
        require(target.parentFile == root) { "Invalid file name." }
        return target
    }

    suspend fun writeFile(name: String, content: String): WorkspaceFileItem = withContext(Dispatchers.IO) {
        val file = resolveSafeFile(name)
        file.writeText(content, Charsets.UTF_8)
        refreshFiles()
        WorkspaceFileItem(file.name, file.length(), file.lastModified())
    }

    suspend fun readFile(name: String): String? = withContext(Dispatchers.IO) {
        val file = resolveSafeFile(name)
        if (!file.exists()) null else file.readText(Charsets.UTF_8)
    }

    suspend fun deleteFile(name: String): Boolean = withContext(Dispatchers.IO) {
        val file = resolveSafeFile(name)
        val deleted = file.exists() && file.delete()
        refreshFiles()
        deleted
    }

    suspend fun exportFileToUri(fileName: String, destinationUri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = resolveSafeFile(fileName)
                require(file.exists()) { "File not found." }
                context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                    file.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Unable to save file.")
                Unit
            }
        }

    suspend fun importDocumentFromUri(uri: Uri): Result<ImportedDocument> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = queryDisplayName(uri) ?: "document_${System.currentTimeMillis()}.txt"
            val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes()
            } ?: error("Unable to read selected document.")

            // Keep imported docs reasonably bounded for on-device workspace safety (max 2MB)
            require(bytes.size <= 2 * 1024 * 1024) { "Document is larger than 2 MB." }

            val target = resolveSafeFile(displayName)
            target.writeBytes(bytes)
            refreshFiles()

            val preview = bytes.toString(Charsets.UTF_8)
                .replace(Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]"), " ")
                .take(8000)

            ImportedDocument(
                fileName = target.name,
                textPreview = preview,
                sizeBytes = target.length()
            )
        }
    }

    suspend fun cachePhotoFromUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sampleSize = 1
            val maxDim = 1400
            while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: error("Unable to load selected photo.")

            val dest = File(attachmentsDir, "photo_${UUID.randomUUID().toString().take(10)}.jpg")
            FileOutputStream(dest).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            bitmap.recycle()
            dest.absolutePath
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (_: Exception) {
            null
        }
    }
}
