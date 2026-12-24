package com.example.system

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import com.example.data.model.ChatAttachment
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

data class QuickIntentItem(
    val id: String,
    val title: String,
    val description: String,
    val isSetting: Boolean
)

object DeviceActions {
    val supportedApps = listOf(
        QuickIntentItem("browser", "Браузер", "Открыть веб-браузер по умолчанию", false),
        QuickIntentItem("camera", "Камера", "Запустить приложение камеры", false),
        QuickIntentItem("clock", "Часы и будильник", "Посмотреть будильники", false),
        QuickIntentItem("calculator", "Калькулятор", "Открыть калькулятор", false),
        QuickIntentItem("calendar", "Календарь", "Открыть календарь", false),
        QuickIntentItem("maps", "Карты", "Открыть приложение карт", false),
        QuickIntentItem("phone", "Телефон", "Открыть экран набора номера", false),
        QuickIntentItem("messages", "Сообщения", "Открыть SMS-сообщения", false),
        QuickIntentItem("files", "Файлы", "Открыть проводник файлов", false)
    )

    val supportedSettings = listOf(
        QuickIntentItem("wifi", "Wi-Fi", "Подключение к беспроводным сетям", true),
        QuickIntentItem("bluetooth", "Bluetooth", "Сопряжение устройств", true),
        QuickIntentItem("sound", "Звук", "Громкость и мелодии", true),
        QuickIntentItem("display", "Экран", "Яркость и оформление", true),
        QuickIntentItem("battery", "Батарея", "Энергопотребление и режимы", true),
        QuickIntentItem("notifications", "Уведомления приложения", "Управление уведомлениями My AI", true),
        QuickIntentItem("language", "Язык и ввод", "Системные языки и клавиатура", true),
        QuickIntentItem("apps", "Разрешения My AI", "Системная карточка приложения", true),
        QuickIntentItem("date", "Дата и время", "Часовой пояс и синхронизация", true),
        QuickIntentItem("about", "О телефоне", "Информация об устройстве", true),
        QuickIntentItem("main", "Все настройки Android", "Главный экран настроек", true)
    )

    fun launchApp(context: Context, key: String): Result<Unit> = runCatching {
        val intent = when (key) {
            "browser" -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
            "camera" -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            "clock" -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
            "calculator" -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)
            "calendar" -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)
            "maps" -> Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MAPS)
            "phone" -> Intent(Intent.ACTION_DIAL)
            "messages" -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
            "files" -> Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*" }
            else -> throw ActivityNotFoundException("Неизвестное приложение: $key")
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        context.startActivity(intent)
    }.recoverCatching { err ->
        if (err is ActivityNotFoundException) {
            error("На устройстве не найдено подходящее приложение для этого действия.")
        } else {
            throw err
        }
    }

    fun launchSetting(context: Context, key: String): Result<Unit> = runCatching {
        val intent = when (key) {
            "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
            "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "battery" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            "notifications" -> if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                }
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
            }
            "language" -> Intent(Settings.ACTION_LOCALE_SETTINGS)
            "apps" -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
            "date" -> Intent(Settings.ACTION_DATE_SETTINGS)
            "about" -> Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
            "exact_alarm" -> when {
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S -> {
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                }
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O -> {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                }
                else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
            }
            else -> Intent(Settings.ACTION_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        context.startActivity(intent)
    }.recoverCatching {
        val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(fallback)
    }

    /**
     * Открывает системный календарь с заполненным событием. Пользователь сам сохраняет его там,
     * поэтому разрешение на календарь не требуется.
     */
    fun insertCalendarEvent(context: Context, title: String, beginMillis: Long, durationMinutes: Int = 60): Result<Unit> =
        runCatching {
            val intent = Intent(Intent.ACTION_INSERT)
                .setData(android.provider.CalendarContract.Events.CONTENT_URI)
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMillis)
                .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, beginMillis + durationMinutes * 60_000L)
                .putExtra(android.provider.CalendarContract.Events.TITLE, title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
            } catch (e: android.content.ActivityNotFoundException) {
                throw IllegalStateException("На телефоне нет приложения календаря")
            }
        }

    fun openExternalUrl(context: Context, url: String): Result<Unit> = runCatching {
        require(url.startsWith("https://") || url.startsWith("http://")) { "Неподдерживаемый адрес ссылки" }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

object AttachmentReader {
    private const val MAX_TEXT_CHARS = 8_000

    fun readMetadata(context: Context, uri: Uri, forceImage: Boolean = false): ChatAttachment {
        // Persist read grant when SAF supports it so thumbnails survive restarts.
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }

        var displayName = "Файл"
        var sizeBytes = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) displayName = cursor.getString(nameIdx)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
        }

        val mime = context.contentResolver.getType(uri)
            ?: if (forceImage) "image/*" else "application/octet-stream"
        val isImage = forceImage || mime.startsWith("image/")

        val isPdf = mime == "application/pdf" || displayName.lowercase().endsWith(".pdf")
        val textPreview = when {
            isImage -> null
            isPdf -> readPdfText(context, uri)
            isReadableTextMime(mime, displayName) -> readTextPreview(context, uri)
            else -> null
        }

        return ChatAttachment(
            uriString = uri.toString(),
            displayName = displayName,
            mimeType = mime,
            sizeBytes = sizeBytes,
            isImage = isImage,
            extractedTextPreview = textPreview
        )
    }

    private fun isReadableTextMime(mime: String, name: String): Boolean {
        val lowerName = name.lowercase()
        return mime.startsWith("text/") ||
            mime == "application/json" ||
            mime == "application/xml" ||
            lowerName.endsWith(".txt") ||
            lowerName.endsWith(".md") ||
            lowerName.endsWith(".json") ||
            lowerName.endsWith(".csv") ||
            lowerName.endsWith(".kt") ||
            lowerName.endsWith(".py") ||
            lowerName.endsWith(".log")
    }

    /**
     * Текст PDF прямо на телефоне. Системный PdfRenderer умеет отдавать текст страниц
     * только с Android 15 (API 35); на старых версиях PDF целиком уходит облачной модели.
     */
    private fun readPdfText(context: Context, uri: Uri): String? {
        if (android.os.Build.VERSION.SDK_INT < 35) return null
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                android.graphics.pdf.PdfRenderer(fd).use { renderer ->
                    val text = StringBuilder()
                    for (index in 0 until minOf(renderer.pageCount, MAX_PDF_PAGES)) {
                        renderer.openPage(index).use { page ->
                            page.textContents.forEach { text.append(it.text).append('\n') }
                        }
                        if (text.length >= MAX_TEXT_CHARS) break
                    }
                    text.toString().trim().take(MAX_TEXT_CHARS).ifBlank { null }
                }
            }
        }.getOrNull()
    }

    private const val MAX_PDF_PAGES = 30

    private fun readTextPreview(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { reader ->
                val buffer = CharArray(MAX_TEXT_CHARS)
                val read = reader.read(buffer)
                if (read > 0) String(buffer, 0, read) else null
            }
        }
    }.getOrNull()
}
