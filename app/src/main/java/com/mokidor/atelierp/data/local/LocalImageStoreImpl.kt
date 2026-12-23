package com.mokidor.atelierp.data.local

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.mokidor.atelierp.domain.parser.PngMetadataParser
import com.mokidor.atelierp.domain.repository.LocalImageStore
import com.mokidor.atelierp.domain.repository.StoredImageFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/**
 * App-private local image store rooted at `filesDir/gallery/`.
 *
 * - Zero storage permissions required for importing (Photo Picker / `ACTION_SEND` content URIs).
 * - Decodes image bounds with `inJustDecodeBounds = true` to avoid OOM on high-res artwork.
 * - Exports cleanly to system Pictures/AtelierP via MediaStore.
 * - Enforces canonical path containment before deleting any file.
 */
class LocalImageStoreImpl(
    context: Context,
) : LocalImageStore {

    private val appContext: Context = context.applicationContext
    private val galleryRootDir: File = File(appContext.filesDir, GALLERY_DIR_NAME)

    override suspend fun importImageBytes(bytes: ByteArray, extension: String): StoredImageFile =
        withContext(Dispatchers.IO) {
            if (bytes.isEmpty()) {
                throw IOException("图片数据为空，无法保存。")
            }
            val resolvedExt = resolveExtension(extension, sniffExtension(bytes))
            val targetDir = ensureSubdir(SUBDIR_IMPORTED)
            val targetFile = File(targetDir, uniqueFileName(prefix = "img", extension = resolvedExt))
            writeBytesAtomically(targetFile, bytes)
            buildStoredImageFile(targetFile, bytes)
        }

    override suspend fun saveGeneratedImage(bytes: ByteArray, fileNameHint: String?): StoredImageFile =
        withContext(Dispatchers.IO) {
            if (bytes.isEmpty()) {
                throw IOException("生成图片数据为空，无法保存。")
            }
            val (subDirName, baseHint, hintExt) = parseHint(fileNameHint)
            val resolvedExt = resolveExtension(hintExt, sniffExtension(bytes))
            val targetDir = ensureSubdir(subDirName)
            val fileName = if (baseHint.isNotBlank()) {
                "${baseHint}_${UUID.randomUUID().toString().take(8)}.$resolvedExt"
            } else {
                uniqueFileName(prefix = "gen", extension = resolvedExt)
            }
            val targetFile = File(targetDir, fileName)
            writeBytesAtomically(targetFile, bytes)
            buildStoredImageFile(targetFile, bytes)
        }

    /**
     * Convenience helper to store an image inside `filesDir/gallery/<promptId>/...`.
     */
    suspend fun saveImageForPrompt(
        promptId: String,
        bytes: ByteArray,
        extension: String = "png",
        fileNameHint: String? = null,
    ): StoredImageFile = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) {
            throw IOException("图片数据为空，无法保存。")
        }
        val safePromptDir = sanitizeSegment(promptId).ifBlank { SUBDIR_IMPORTED }
        val (_, baseHint, hintExt) = parseHint(fileNameHint)
        val resolvedExt = resolveExtension(hintExt.ifBlank { extension }, sniffExtension(bytes))
        val targetDir = ensureSubdir(safePromptDir)
        val fileName = if (baseHint.isNotBlank()) {
            "${baseHint}_${UUID.randomUUID().toString().take(8)}.$resolvedExt"
        } else {
            uniqueFileName(prefix = "img", extension = resolvedExt)
        }
        val targetFile = File(targetDir, fileName)
        writeBytesAtomically(targetFile, bytes)
        buildStoredImageFile(targetFile, bytes)
    }

    override suspend fun copyFromUriString(uriString: String): StoredImageFile =
        withContext(Dispatchers.IO) {
            val trimmed = uriString.trim()
            val uri = requireContentUri(trimmed)
            val mimeExt = resolveExtensionFromUri(uri)
            val targetDir = ensureSubdir(SUBDIR_IMPORTED)
            val tempFile = File(targetDir, "tmp_${UUID.randomUUID()}.part")

            try {
                val headerBytes = openInputStreamForUri(uri).use { input ->
                    if (input == null) {
                        throw IOException("无法读取所选图片，请确认文件存在且可访问。")
                    }
                    copyCappedStream(input, tempFile, MAX_IMPORT_IMAGE_BYTES)
                }

                val (validatedWidth, validatedHeight) = validateImageFileOrThrow(tempFile)

                val sniffedExt = sniffExtension(headerBytes)
                val finalExt = resolveExtension(sniffedExt.ifBlank { mimeExt }, DEFAULT_EXTENSION)
                val finalFile = File(targetDir, uniqueFileName(prefix = "img", extension = finalExt))
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }
                StoredImageFile(
                    localPath = finalFile.absolutePath,
                    width = validatedWidth,
                    height = validatedHeight,
                    fileSize = finalFile.length(),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                tempFile.delete()
                throw e
            } catch (e: SecurityException) {
                tempFile.delete()
                throw e
            } catch (e: IllegalArgumentException) {
                tempFile.delete()
                throw e
            } catch (e: Exception) {
                tempFile.delete()
                throw if (e is IOException) e else IOException("导入本地图片失败：${e.message}", e)
            }
        }

    override suspend fun deleteImage(localPath: String): Boolean = withContext(Dispatchers.IO) {
        if (localPath.isBlank()) return@withContext false
        runCatching {
            val target = File(localPath).canonicalFile
            val galleryCanonical = galleryRootDir.canonicalFile
            val allowedPrefix = galleryCanonical.path + File.separator
            if (!target.path.startsWith(allowedPrefix)) {
                return@withContext false
            }
            if (!target.exists() || !target.isFile) {
                return@withContext false
            }
            val deleted = target.delete()
            if (deleted) {
                val parent = target.parentFile
                if (parent != null && parent != galleryCanonical && parent.list().isNullOrEmpty()) {
                    parent.delete()
                }
            }
            deleted
        }.getOrDefault(false)
    }

    override suspend fun exportToSystemGallery(
        localPath: String,
        displayName: String?,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val sourceFile = File(localPath)
            if (!sourceFile.exists() || !sourceFile.isFile || sourceFile.length() <= 0L) {
                throw IOException("本地图片文件不存在或已损坏。")
            }

            val ext = sourceFile.extension.lowercase().ifBlank { DEFAULT_EXTENSION }
            val mimeType = mimeTypeForExtension(ext)
            val safeName = buildExportDisplayName(displayName, sourceFile.nameWithoutExtension, ext)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                exportViaMediaStoreQ(sourceFile, safeName, mimeType)
            } else {
                exportViaMediaStoreLegacy(sourceFile, safeName, mimeType)
            }
        }
    }

    override suspend fun readImageBytes(localPath: String): ByteArray? = withContext(Dispatchers.IO) {
        if (localPath.isBlank()) return@withContext null
        runCatching {
            val file = File(localPath)
            if (file.exists() && file.isFile) file.readBytes() else null
        }.getOrNull()
    }

    private fun exportViaMediaStoreQ(
        sourceFile: File,
        displayName: String,
        mimeType: String,
    ): String {
        val resolver = appContext.contentResolver
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}${File.separator}$EXPORT_ALBUM_NAME",
            )
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(collection, values)
            ?: throw IOException("无法在系统相册中创建图片记录。")

        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, DEFAULT_COPY_BUFFER_SIZE)
                }
                out.flush()
            } ?: throw IOException("无法打开系统相册输出流。")

            val publishValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)
            return itemUri.toString()
        } catch (e: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw if (e is IOException) e else IOException("保存到系统相册失败：${e.message}", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun exportViaMediaStoreLegacy(
        sourceFile: File,
        displayName: String,
        mimeType: String,
    ): String {
        val resolver = appContext.contentResolver
        val nowSeconds = System.currentTimeMillis() / 1000L
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.TITLE, displayName.substringBeforeLast('.'))
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.DATE_ADDED, nowSeconds)
            put(MediaStore.Images.Media.DATE_MODIFIED, nowSeconds)
            put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
        }

        val insertedUri = runCatching {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }.getOrNull()

        if (insertedUri != null) {
            try {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, DEFAULT_COPY_BUFFER_SIZE)
                    }
                    out.flush()
                } ?: throw IOException("无法写入系统相册输出流。")
                return insertedUri.toString()
            } catch (e: Exception) {
                runCatching { resolver.delete(insertedUri, null, null) }
                throw if (e is IOException) e else IOException("保存到系统相册失败：${e.message}", e)
            }
        }

        val fallbackUriString = runCatching {
            MediaStore.Images.Media.insertImage(
                resolver,
                sourceFile.absolutePath,
                displayName,
                EXPORT_ALBUM_NAME,
            )
        }.getOrNull()

        return fallbackUriString
            ?: throw IOException("当前系统版本无法写入系统相册，请使用系统分享功能保存图片。")
    }

    internal fun requireContentUri(trimmedUri: String): Uri {
        if (trimmedUri.isEmpty()) {
            throw SecurityException(CONTENT_ONLY_URI_ERROR)
        }
        val uri: Uri? = Uri.parse(trimmedUri)
        val scheme = if (uri != null) {
            uri.scheme
        } else {
            extractUriSchemeFallback(trimmedUri)
        }
        if (!scheme.equals("content", ignoreCase = true) ||
            !trimmedUri.startsWith("content://", ignoreCase = true)
        ) {
            throw SecurityException(CONTENT_ONLY_URI_ERROR)
        }
        return uri ?: throw IOException("无法解析所选图片 URI。")
    }

    internal fun copyCappedStream(
        input: InputStream,
        outputFile: File,
        maxBytes: Long = MAX_IMPORT_IMAGE_BYTES,
    ): ByteArray {
        var headerBytes = ByteArray(0)
        FileOutputStream(outputFile).use { output ->
            val buffer = ByteArray(DEFAULT_COPY_BUFFER_SIZE)
            var totalRead = 0L
            var headerCaptured = false
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                totalRead += read
                if (totalRead > maxBytes) {
                    throw IOException("所选图片体积超过 50 MB 上限，无法导入。")
                }
                if (!headerCaptured) {
                    headerBytes = buffer.copyOf(minOf(read, 32))
                    headerCaptured = true
                }
                output.write(buffer, 0, read)
            }
            output.flush()
            if (totalRead <= 0L) {
                throw IOException("所选图片内容为空。")
            }
        }
        return headerBytes
    }

    internal fun validateImageFileOrThrow(file: File): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        runCatching {
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) {
            file.delete()
            throw IllegalArgumentException(INVALID_IMAGE_ERROR)
        }
        return opts.outWidth to opts.outHeight
    }

    private fun openInputStreamForUri(uri: Uri): InputStream? {
        if (!uri.scheme.equals("content", ignoreCase = true)) {
            throw SecurityException(CONTENT_ONLY_URI_ERROR)
        }
        return appContext.contentResolver.openInputStream(uri)
    }

    private fun extractUriSchemeFallback(rawUri: String): String? {
        val colonIdx = rawUri.indexOf(':')
        if (colonIdx <= 0) return null
        val candidate = rawUri.substring(0, colonIdx)
        val isValidScheme = candidate.all { ch ->
            ch.isLetterOrDigit() || ch == '+' || ch == '-' || ch == '.'
        }
        return if (isValidScheme) candidate else null
    }

    private fun resolveExtensionFromUri(uri: Uri): String {
        val mimeType = runCatching { appContext.contentResolver.getType(uri) }.getOrNull()
        val fromMime = mimeType?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        if (!fromMime.isNullOrBlank()) return sanitizeExtension(fromMime)
        val fromPath = uri.lastPathSegment
            ?.substringAfterLast('.', missingDelimiterValue = "")
            .orEmpty()
        return sanitizeExtension(fromPath)
    }

    private fun buildStoredImageFile(file: File, rawBytes: ByteArray?): StoredImageFile {
        val (width, height) = readDimensionsSafely(file, rawBytes)
        return StoredImageFile(
            localPath = file.absolutePath,
            width = width,
            height = height,
            fileSize = file.length(),
        )
    }

    private fun readDimensionsSafely(file: File, rawBytes: ByteArray?): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        runCatching {
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }
        if (opts.outWidth > 0 && opts.outHeight > 0) {
            return opts.outWidth to opts.outHeight
        }
        // Fallback for PNG IHDR parsing (also useful in JVM tests without Skia native codec)
        val pngDims = runCatching {
            val header = rawBytes ?: file.inputStream().use { input ->
                val buf = ByteArray(64)
                val n = input.read(buf)
                if (n > 0) buf.copyOf(n) else ByteArray(0)
            }
            PngMetadataParser.extractImageDimensions(header)
        }.getOrNull()
        return pngDims ?: (0 to 0)
    }

    private fun ensureSubdir(subdirName: String): File {
        val dir = File(galleryRootDir, subdirName)
        if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
            throw IOException("无法创建应用图片存储目录。")
        }
        return dir
    }

    private fun writeBytesAtomically(targetFile: File, bytes: ByteArray) {
        val tmp = File(targetFile.parentFile, "${targetFile.name}.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
            }
            if (!tmp.renameTo(targetFile)) {
                tmp.copyTo(targetFile, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            tmp.delete()
            throw if (e is IOException) e else IOException("写入图片文件失败：${e.message}", e)
        }
    }

    private fun parseHint(fileNameHint: String?): Triple<String, String, String> {
        val raw = fileNameHint?.trim().orEmpty()
        if (raw.isEmpty()) return Triple(SUBDIR_GENERATED, "", "")

        val parts = raw.split('/').filter { it.isNotBlank() }
        val (subDir, rawFile) = if (parts.size >= 2) {
            val candidateDir = sanitizeSegment(parts.first())
            (candidateDir.ifBlank { SUBDIR_GENERATED }) to parts.last()
        } else {
            SUBDIR_GENERATED to parts.first()
        }

        val dotIdx = rawFile.lastIndexOf('.')
        val rawBase = if (dotIdx > 0) rawFile.substring(0, dotIdx) else rawFile
        val rawExt = if (dotIdx > 0 && dotIdx < rawFile.length - 1) rawFile.substring(dotIdx + 1) else ""

        val safeBase = sanitizeSegment(rawBase).take(48)
        val safeExt = sanitizeExtension(rawExt)
        return Triple(subDir, safeBase, safeExt)
    }

    private fun buildExportDisplayName(displayName: String?, fallbackBase: String, ext: String): String {
        val rawBase = displayName?.trim()?.ifBlank { null } ?: fallbackBase.ifBlank { "AtelierP_${System.currentTimeMillis()}" }
        val strippedBase = rawBase.substringBeforeLast('.')
        val safeBase = sanitizeSegment(strippedBase).ifBlank { "AtelierP_${System.currentTimeMillis()}" }.take(64)
        return "$safeBase.$ext"
    }

    private fun uniqueFileName(prefix: String, extension: String): String =
        "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.$extension"

    private fun sanitizeSegment(raw: String): String =
        raw.replace(SAFE_SEGMENT_REGEX, "_").trim('_', '.')

    private fun sanitizeExtension(raw: String): String {
        val lower = raw.trim().trimStart('.').lowercase()
        return if (lower in SUPPORTED_EXTENSIONS) lower else ""
    }

    private fun resolveExtension(preferred: String, fallback: String): String {
        val first = sanitizeExtension(preferred)
        if (first.isNotEmpty()) return first
        val second = sanitizeExtension(fallback)
        if (second.isNotEmpty()) return second
        return DEFAULT_EXTENSION
    }

    private fun sniffExtension(bytes: ByteArray): String {
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        ) {
            return "png"
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) {
            return "jpg"
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return "webp"
        }
        if (bytes.size >= 4 &&
            bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == '8'.code.toByte()
        ) {
            return "gif"
        }
        return ""
    }

    private fun mimeTypeForExtension(ext: String): String = when (ext.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "avif" -> "image/avif"
        else -> "image/png"
    }

    companion object {
        const val GALLERY_DIR_NAME = "gallery"
        const val MAX_IMPORT_IMAGE_BYTES = 50L * 1024L * 1024L
        internal const val CONTENT_ONLY_URI_ERROR = "仅允许导入系统内容提供器（content://）图片"
        internal const val INVALID_IMAGE_ERROR = "不支持的文件格式或损坏的图片"
        private const val SUBDIR_IMPORTED = "imported"
        private const val SUBDIR_GENERATED = "generated"
        private const val EXPORT_ALBUM_NAME = "AtelierP"
        private const val DEFAULT_EXTENSION = "png"
        private const val DEFAULT_COPY_BUFFER_SIZE = 16 * 1024
        private val SAFE_SEGMENT_REGEX = Regex("[^A-Za-z0-9._-]+")
        private val SUPPORTED_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "avif")
    }
}
