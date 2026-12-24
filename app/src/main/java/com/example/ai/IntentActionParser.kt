package com.example.ai

import com.example.data.model.ActionKind
import com.example.data.model.PendingAction
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Parses clear user requests for reminders, app/setting intents, and memory facts
 * into explicit PendingAction cards requiring user confirmation before execution.
 */
object IntentActionParser {
    private val MINUTES_REGEX = Regex("через\\s+(\\d+)\\s*(мин|минут|минуты|минуту)", RegexOption.IGNORE_CASE)
    private val HOURS_REGEX = Regex("через\\s+(\\d+)\\s*(ч|час|часа|часов)", RegexOption.IGNORE_CASE)
    private val TIME_REGEX = Regex("в\\s+(\\d{1,2})[:.](\\d{2})", RegexOption.IGNORE_CASE)

    fun detect(raw: String): PendingAction? {
        val text = raw.trim()
        val lower = text.lowercase(Locale.getDefault())

        detectMemoryProposal(text, lower)?.let { return it }
        detectNoteProposal(text, lower)?.let { return it }
        detectCalendarProposal(text, lower)?.let { return it }
        detectReminderProposal(text, lower)?.let { return it }
        detectSettingProposal(lower)?.let { return it }
        detectAppProposal(lower)?.let { return it }
        return null
    }

    private fun detectMemoryProposal(text: String, lower: String): PendingAction? {
        val prefixes = listOf(
            "запомни, что ",
            "запомни что ",
            "запомни: ",
            "сохрани в память: ",
            "сохрани в память ",
            "remember that "
        )
        val matched = prefixes.firstOrNull { lower.startsWith(it) } ?: return null
        val fact = text.substring(matched.length).trim().trimEnd('.')
        if (fact.length < 3) return null
        return PendingAction(
            kind = ActionKind.PROPOSE_MEMORY,
            title = "Сохранить в память",
            detail = fact,
            payload = fact
        )
    }

    private val NOTE_PREFIXES = listOf(
        "заметка:", "заметка ", "запиши заметку:", "запиши заметку", "создай заметку:", "создай заметку",
        "сделай заметку:", "сделай заметку", "новая заметка:", "новая заметка"
    )

    private fun detectNoteProposal(text: String, lower: String): PendingAction? {
        val matched = NOTE_PREFIXES.firstOrNull { lower.startsWith(it) } ?: return null
        val body = text.substring(matched.length).trim().trim(':', '-', ',').trim()
        if (body.length < 2) return null
        return PendingAction(
            kind = ActionKind.CREATE_NOTE,
            title = "Сохранить заметку",
            detail = body,
            payload = body
        )
    }

    private val CALENDAR_PREFIX = Regex(
        "^(добавь в календарь|запиши в календарь|внеси в календарь|создай событие|добавь событие|запланируй встречу|запланируй)\\s*",
        RegexOption.IGNORE_CASE
    )

    private fun detectCalendarProposal(text: String, lower: String): PendingAction? {
        if (!CALENDAR_PREFIX.containsMatchIn(lower)) return null
        val start = resolveTime(lower)
        var title = text
            .replace(CALENDAR_PREFIX, "")
            .replace(MINUTES_REGEX, "")
            .replace(HOURS_REGEX, "")
            .replace(TIME_REGEX, "")
            // Без \b: на JVM он не видит границ русских слов
            .replace(Regex("(?<!\\p{L})(завтра|сегодня|пожалуйста|на)(?!\\p{L})", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim(',', ':', '-')
            .trim()
        if (title.isBlank()) title = "Событие"
        title = title.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
        return PendingAction(
            kind = ActionKind.CREATE_CALENDAR_EVENT,
            title = title,
            detail = "Начало: ${fmt.format(Date(start))}, 1 час. Событие откроется в календаре для проверки.",
            payload = title,
            triggerAtMillis = start
        )
    }

    /** Время из фразы: «через N минут/часов», «завтра», «в 15:30». По умолчанию — через час. */
    fun resolveTime(lower: String, now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val minMatch = MINUTES_REGEX.find(lower)
        val hrMatch = HOURS_REGEX.find(lower)
        val timeMatch = TIME_REGEX.find(lower)
        var matched = false
        if (minMatch != null) {
            cal.add(Calendar.MINUTE, (minMatch.groupValues[1].toIntOrNull() ?: 10).coerceAtLeast(1))
            matched = true
        } else if (hrMatch != null) {
            cal.add(Calendar.HOUR_OF_DAY, (hrMatch.groupValues[1].toIntOrNull() ?: 1).coerceAtLeast(1))
            matched = true
        } else {
            if (lower.contains("завтра")) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
                matched = true
            }
            if (timeMatch != null) {
                cal.set(Calendar.HOUR_OF_DAY, (timeMatch.groupValues[1].toIntOrNull() ?: 9).coerceIn(0, 23))
                cal.set(Calendar.MINUTE, (timeMatch.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59))
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
                matched = true
            }
        }
        if (!matched) cal.add(Calendar.HOUR_OF_DAY, 1)
        return cal.timeInMillis
    }

    private fun detectReminderProposal(text: String, lower: String): PendingAction? {
        if (!lower.startsWith("напомни") && !lower.contains("поставь напоминание") && !lower.startsWith("remind me")) {
            return null
        }
        val cal = Calendar.getInstance()
        var matchedTime = false

        val minMatch = MINUTES_REGEX.find(lower)
        val hrMatch = HOURS_REGEX.find(lower)
        val timeMatch = TIME_REGEX.find(lower)

        if (minMatch != null) {
            val mins = minMatch.groupValues[1].toIntOrNull() ?: 10
            cal.add(Calendar.MINUTE, mins.coerceAtLeast(1))
            matchedTime = true
        } else if (hrMatch != null) {
            val hours = hrMatch.groupValues[1].toIntOrNull() ?: 1
            cal.add(Calendar.HOUR_OF_DAY, hours.coerceAtLeast(1))
            matchedTime = true
        } else {
            if (lower.contains("завтра")) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
                matchedTime = true
            }
            if (timeMatch != null) {
                val h = (timeMatch.groupValues[1].toIntOrNull() ?: 9).coerceIn(0, 23)
                val m = (timeMatch.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
                cal.set(Calendar.HOUR_OF_DAY, h)
                cal.set(Calendar.MINUTE, m)
                cal.set(Calendar.SECOND, 0)
                if (cal.timeInMillis <= System.currentTimeMillis()) {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                }
                matchedTime = true
            }
        }

        if (!matchedTime) {
            cal.add(Calendar.HOUR_OF_DAY, 1)
        }

        var title = text
            .replace(Regex("^(поставь напоминание|напомни мне|напомни|remind me)\\s*", RegexOption.IGNORE_CASE), "")
            .replace(MINUTES_REGEX, "")
            .replace(HOURS_REGEX, "")
            .replace(TIME_REGEX, "")
            .replace(Regex("\\b(завтра|сегодня|пожалуйста|о том что|чтобы)\\b", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim(',', ':', '-')
            .trim()

        if (title.isBlank()) title = "Напоминание My AI"
        title = title.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }

        val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
        return PendingAction(
            kind = ActionKind.CREATE_REMINDER,
            title = title,
            detail = "Время: ${fmt.format(Date(cal.timeInMillis))}",
            payload = title,
            triggerAtMillis = cal.timeInMillis
        )
    }

    private fun detectSettingProposal(lower: String): PendingAction? {
        if (!lower.contains("открой") && !lower.contains("перейди") && !lower.contains("включи настройк") && !lower.contains("open")) {
            return null
        }
        val mapping = listOf(
            listOf("wi-fi", "wifi", "вайфай", "вай-фай") to ("wifi" to "Настройки Wi-Fi"),
            listOf("bluetooth", "блютуз", "блютуc") to ("bluetooth" to "Настройки Bluetooth"),
            listOf("звук", "громкост", "sound") to ("sound" to "Настройки звука"),
            listOf("экран", "яркость", "display") to ("display" to "Настройки экрана"),
            listOf("батаре", "энергосбер", "battery") to ("battery" to "Настройки батареи"),
            listOf("уведомлени", "notifications") to ("notifications" to "Настройки уведомлений"),
            listOf("язык", "language") to ("language" to "Язык и ввод"),
            listOf("приложени", "apps") to ("apps" to "Настройки приложений"),
            listOf("дата", "время", "date") to ("date" to "Дата и время"),
            listOf("о телефоне", "about phone") to ("about" to "О телефоне")
        )
        for ((keywords, target) in mapping) {
            if (keywords.any { it in lower }) {
                return PendingAction(
                    kind = ActionKind.OPEN_SETTING,
                    title = target.second,
                    detail = "Будет открыт системный экран Android. Приложение не меняет настройки автоматически.",
                    payload = target.first
                )
            }
        }
        if (lower.contains("настройки") || lower.contains("settings")) {
            return PendingAction(
                kind = ActionKind.OPEN_SETTING,
                title = "Настройки Android",
                detail = "Открыть главный экран системных настроек.",
                payload = "main"
            )
        }
        return null
    }

    private fun detectAppProposal(lower: String): PendingAction? {
        if (!lower.contains("открой") && !lower.contains("запусти") && !lower.contains("open")) {
            return null
        }
        val apps = listOf(
            listOf("камер", "camera") to ("camera" to "Камера"),
            listOf("браузер", "интернет", "browser") to ("browser" to "Браузер"),
            listOf("калькулятор", "calculator") to ("calculator" to "Калькулятор"),
            listOf("часы", "будильник", "таймер", "clock", "alarm") to ("clock" to "Часы и будильник"),
            listOf("календарь", "calendar") to ("calendar" to "Календарь"),
            listOf("карты", "навигатор", "maps") to ("maps" to "Карты"),
            listOf("телефон", "звонилка", "phone") to ("phone" to "Телефон"),
            listOf("сообщени", "смс", "sms") to ("messages" to "Сообщения"),
            listOf("файлы", "проводник", "files") to ("files" to "Файловый менеджер")
        )
        for ((keywords, target) in apps) {
            if (keywords.any { it in lower }) {
                return PendingAction(
                    kind = ActionKind.OPEN_APP,
                    title = target.second,
                    detail = "Запуск внешнего приложения через стандартный Android Intent.",
                    payload = target.first
                )
            }
        }
        return null
    }
}
