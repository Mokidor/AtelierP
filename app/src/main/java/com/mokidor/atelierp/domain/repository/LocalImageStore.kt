package com.mokidor.atelierp.domain.repository

data class StoredImageFile(
    val localPath: String,
    val width: Int = 0,
    val height: Int = 0,
    val fileSize: Long = 0L,
)

/**
 * App-private local image storage and system gallery export abstraction.
 */
interface LocalImageStore {
    suspend fun importImageBytes(bytes: ByteArray, extension: String = "png"): StoredImageFile
    suspend fun saveGeneratedImage(bytes: ByteArray, fileNameHint: String? = null): StoredImageFile
    suspend fun copyFromUriString(uriString: String): StoredImageFile
    suspend fun deleteImage(localPath: String): Boolean
    suspend fun exportToSystemGallery(localPath: String, displayName: String? = null): Result<String>
    suspend fun readImageBytes(localPath: String): ByteArray?
}
