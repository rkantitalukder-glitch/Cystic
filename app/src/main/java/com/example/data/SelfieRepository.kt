package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.example.model.SelfiePhotoState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Manages the active verification selfie photo:
 * - Default bundled asset: assets/selfie.jpg (exact attached photo)
 * - Custom user-selected photo stored safely in app filesDir/selfie/custom_selfie.jpg
 *   via Android zero-permission Photo Picker (PickVisualMedia).
 */
class SelfieRepository(private val context: Context) {
    private val selfieDir: File = File(context.filesDir, "selfie").apply { mkdirs() }
    private val customSelfieFile: File = File(selfieDir, "custom_selfie.jpg")

    private val _state = MutableStateFlow(readCurrentState())
    val state: StateFlow<SelfiePhotoState> = _state.asStateFlow()

    private fun readCurrentState(): SelfiePhotoState {
        return if (customSelfieFile.exists() && customSelfieFile.length() > 0L) {
            SelfiePhotoState(
                isCustom = true,
                filePath = customSelfieFile.absolutePath,
                version = customSelfieFile.lastModified(),
                sizeBytes = customSelfieFile.length(),
            )
        } else {
            val defaultSize = runCatching {
                context.assets.open("selfie.jpg").use { it.readBytes().size.toLong() }
            }.getOrDefault(0L)
            SelfiePhotoState(
                isCustom = false,
                filePath = null,
                version = 0L,
                sizeBytes = defaultSize,
            )
        }
    }

    suspend fun saveCustomPhotoFromUri(uri: Uri): Result<SelfiePhotoState> =
        withContext(Dispatchers.IO) {
            runCatching {
                val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Could not read selected image")

                val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                    ?: error("Selected file is not a valid image")

                val maxSide = 1280
                val scaled = if (bitmap.width > maxSide || bitmap.height > maxSide) {
                    val ratio = maxSide.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat()
                    val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
                    val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
                } else {
                    bitmap
                }

                val tempFile = File(selfieDir, "custom_selfie.tmp")
                FileOutputStream(tempFile).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    out.flush()
                }
                if (scaled !== bitmap) scaled.recycle()
                bitmap.recycle()

                if (customSelfieFile.exists()) customSelfieFile.delete()
                if (!tempFile.renameTo(customSelfieFile)) {
                    tempFile.copyTo(customSelfieFile, overwrite = true)
                    tempFile.delete()
                }

                val updated = readCurrentState()
                _state.value = updated
                updated
            }
        }

    suspend fun resetToDefault(): SelfiePhotoState = withContext(Dispatchers.IO) {
        if (customSelfieFile.exists()) {
            customSelfieFile.delete()
        }
        val updated = readCurrentState()
        _state.value = updated
        updated
    }

    suspend fun getActiveSelfieBytes(): ByteArray = withContext(Dispatchers.IO) {
        if (customSelfieFile.exists() && customSelfieFile.length() > 0L) {
            customSelfieFile.readBytes()
        } else {
            context.assets.open("selfie.jpg").use { it.readBytes() }
        }
    }

    suspend fun getActiveSelfieBase64(): String = withContext(Dispatchers.IO) {
        Base64.encodeToString(getActiveSelfieBytes(), Base64.NO_WRAP)
    }

    suspend fun getActiveSelfieFileForChooser(): File = withContext(Dispatchers.IO) {
        if (customSelfieFile.exists() && customSelfieFile.length() > 0L) {
            customSelfieFile
        } else {
            val defaultCopy = File(selfieDir, "default_selfie_cache.jpg")
            if (!defaultCopy.exists() || defaultCopy.length() == 0L) {
                val bytes = context.assets.open("selfie.jpg").use { it.readBytes() }
                defaultCopy.writeBytes(bytes)
            }
            defaultCopy
        }
    }

    suspend fun loadPreviewBitmap(maxDim: Int = 512): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = getActiveSelfieBytes()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }.getOrNull()
    }
}
