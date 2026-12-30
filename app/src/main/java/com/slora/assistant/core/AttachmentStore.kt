package com.slora.assistant.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

sealed interface AttachmentImport {
    data class Success(val attachment: Attachment) : AttachmentImport
    data class Failure(val message: String) : AttachmentImport
}

class AttachmentStore(private val context: Context) {

    private val attachmentsDir: File
        get() = File(context.filesDir, "attachments").apply { mkdirs() }

    private val avatarsDir: File
        get() = File(context.filesDir, "avatars").apply { mkdirs() }

    fun capturesDir(): File = File(context.cacheDir, "captures").apply { mkdirs() }

    fun importFromUri(uri: Uri, overrideMime: String? = null, overrideName: String? = null): AttachmentImport {
        return try {
            val resolver = context.contentResolver
            val mime = (overrideMime ?: resolver.getType(uri) ?: guessMime(displayName(uri, overrideName))).lowercase()
            val display = overrideName ?: displayName(uri, null)
            when {
                mime.startsWith("image/") -> importImage(uri, display)
                mime == "application/pdf" -> copyDocument(uri, display, mime, "pdf")
                mime.startsWith("text/") || mime == "application/json" || mime == "application/xml" -> {
                    copyDocument(uri, display, mime, extensionFor(display, "txt"))
                }
                else -> AttachmentImport.Failure(
                    "Unsupported file type ($mime). SLORA can analyze images, PDFs and text-based files."
                )
            }
        } catch (e: Exception) {
            AttachmentImport.Failure(e.message ?: "Could not read that file.")
        }
    }

    private fun importImage(uri: Uri, displayName: String): AttachmentImport {
        val bitmap = decodeImage(uri, MAX_IMAGE_DIMENSION)
            ?: return AttachmentImport.Failure("That image could not be decoded.")
        val file = File(attachmentsDir, "img_${UUID.randomUUID()}.jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        bitmap.recycle()
        if (file.length() > MAX_FILE_BYTES) {
            file.delete()
            return AttachmentImport.Failure("That image is too large even after compression (limit 6 MB).")
        }
        return AttachmentImport.Success(
            Attachment(
                path = file.absolutePath,
                mime = "image/jpeg",
                name = displayName.ifBlank { "Image" },
                sizeBytes = file.length()
            )
        )
    }

    private fun copyDocument(uri: Uri, displayName: String, mime: String, extension: String): AttachmentImport {
        val file = File(attachmentsDir, "doc_${UUID.randomUUID()}.$extension")
        var total = 0L
        context.contentResolver.openInputStream(uri).use { input ->
            if (input == null) return AttachmentImport.Failure("The selected file could not be opened.")
            FileOutputStream(file).use { out ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_FILE_BYTES) {
                        out.close()
                        file.delete()
                        return AttachmentImport.Failure("That file is larger than the 6 MB attachment limit.")
                    }
                    out.write(buffer, 0, read)
                }
            }
        }
        return AttachmentImport.Success(
            Attachment(
                path = file.absolutePath,
                mime = mime,
                name = displayName.ifBlank { "Document" },
                sizeBytes = file.length()
            )
        )
    }

    fun saveCustomAvatar(uri: Uri): String? {
        return try {
            val bitmap = decodeImage(uri, 1024) ?: return null
            val file = File(avatarsDir, "custom_avatar.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            bitmap.recycle()
            file.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeImage(uri: Uri, maxDimension: Int): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val largest = maxOf(w, h)
                    if (largest > maxDimension) {
                        val scale = maxDimension.toFloat() / largest.toFloat()
                        decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                    }
                }
            } catch (_: Exception) {
                null
            }
        } else {
            try {
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDimension * 2) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
                val largest = maxOf(decoded.width, decoded.height)
                if (largest > maxDimension) {
                    val scale = maxDimension.toFloat() / largest.toFloat()
                    val scaled = Bitmap.createScaledBitmap(
                        decoded,
                        (decoded.width * scale).toInt().coerceAtLeast(1),
                        (decoded.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                    if (scaled != decoded) decoded.recycle()
                    scaled
                } else decoded
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun displayName(uri: Uri, overrideName: String?): String {
        if (!overrideName.isNullOrBlank()) return overrideName
        if (uri.scheme == "file") return uri.lastPathSegment ?: "File"
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: uri.lastPathSegment ?: "File"
        } catch (_: Exception) {
            uri.lastPathSegment ?: "File"
        }
    }

    private fun guessMime(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "heic", "heif" -> "image/heic"
            "pdf" -> "application/pdf"
            "txt", "md", "log" -> "text/plain"
            "csv" -> "text/csv"
            "json" -> "application/json"
            "xml" -> "application/xml"
            else -> "application/octet-stream"
        }
    }

    private fun extensionFor(name: String, fallback: String): String =
        name.substringAfterLast('.', "").lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,5}")) } ?: fallback

    fun clearAttachments() {
        attachmentsDir.listFiles()?.forEach { it.delete() }
    }

    fun delete(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            val file = File(path)
            if (file.canonicalPath.startsWith(context.filesDir.canonicalPath)) file.delete()
        } catch (_: Exception) {
        }
    }

    companion object {
        const val MAX_FILE_BYTES = 6L * 1024L * 1024L
        private const val MAX_IMAGE_DIMENSION = 1600
    }
}
