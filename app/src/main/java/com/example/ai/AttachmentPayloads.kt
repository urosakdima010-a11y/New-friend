package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.example.data.model.ChatAttachment
import java.io.ByteArrayOutputStream

/**
 * Готовит вложения чата для облачных моделей: фото уменьшаются и кодируются в JPEG,
 * PDF передаются целиком в base64. Всё читается только по выбранному пользователем файлу.
 */
object AttachmentPayloads {
    private const val TAG = "AttachmentPayloads"

    /** Длинная сторона фото; больше моделям не нужно, а запрос становится легче. */
    const val MAX_IMAGE_DIM = 1568

    /** PDF больше этого размера не отправляем (лимит запроса у моделей ~20–32 МБ). */
    const val MAX_PDF_BYTES = 18L * 1024 * 1024

    fun isPdf(att: ChatAttachment): Boolean =
        att.mimeType == "application/pdf" || att.displayName.lowercase().endsWith(".pdf")

    /** Фото в JPEG base64 или null, если файл не читается. */
    fun imageJpegBase64(context: Context, att: ChatAttachment): String? = runCatching {
        val uri = Uri.parse(att.uriString)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_IMAGE_DIM * 2 || bounds.outHeight / sample > MAX_IMAGE_DIM * 2) sample *= 2
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val scale = MAX_IMAGE_DIM.toFloat() / maxOf(decoded.width, decoded.height)
        val bitmap = if (scale < 1f) {
            Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt(), (decoded.height * scale).toInt(), true)
        } else decoded
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.onFailure { Log.e(TAG, "Не удалось прочитать фото ${att.displayName}", it) }.getOrNull()

    /** PDF в base64 или null, если файл слишком большой или не читается. */
    fun pdfBase64(context: Context, att: ChatAttachment): String? = runCatching {
        if (att.sizeBytes > MAX_PDF_BYTES) return null
        val bytes = context.contentResolver.openInputStream(Uri.parse(att.uriString))?.use { it.readBytes() } ?: return null
        if (bytes.size > MAX_PDF_BYTES) return null
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    }.onFailure { Log.e(TAG, "Не удалось прочитать PDF ${att.displayName}", it) }.getOrNull()

    /** Пояснение для модели о файлах, которые не удалось приложить. */
    fun skippedNote(skipped: List<ChatAttachment>): String =
        if (skipped.isEmpty()) "" else
            "\n[Не удалось приложить: ${skipped.joinToString { it.displayName }} — файл не читается или больше ${MAX_PDF_BYTES / 1024 / 1024} МБ]"
}
