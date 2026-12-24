package com.example.automation

import com.example.data.local.AutomationEntity
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Когда срабатывает сценарий. Все триггеры — штатный WorkManager, без скрытых служб. */
enum class AutomationTrigger(val key: String, val title: String, val paramHint: String) {
    EVERY_HOURS("every_hours", "Каждые N часов", "Часы, от 1 до 168"),
    DAILY_AT("daily_at", "Каждый день в", "Время, например 08:30"),
    WHILE_CHARGING("while_charging", "Когда телефон заряжается", "Не чаще раза в N часов"),
    ON_WIFI("on_wifi", "Когда есть Wi-Fi", "Не чаще раза в N часов");

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key }
    }
}

/** Что делает сценарий. */
enum class AutomationAction(val key: String, val title: String, val paramHint: String) {
    AGENT_TASK("agent_task", "Задача агентам", "Цель, например: собери новости по ИИ"),
    NOTIFY("notify", "Уведомление", "Текст уведомления"),
    DEVICE_REPORT("device_report", "Отчёт о телефоне", "Не нужен");

    val needsParam: Boolean get() = this != DEVICE_REPORT

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key }
    }
}

object AutomationRules {
    /** Защита от зацикливания: не больше этого числа запусков одного сценария в сутки. */
    const val MAX_RUNS_PER_DAY = 24
    private val TIME = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$")

    fun parseHours(param: String): Int? = param.trim().toIntOrNull()?.takeIf { it in 1..168 }

    fun parseTime(param: String): LocalTime? =
        TIME.find(param.trim())?.let { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }

    /** Текст ошибки или null, если сценарий можно сохранить. */
    fun validate(name: String, trigger: AutomationTrigger, triggerParam: String, action: AutomationAction, actionParam: String): String? = when {
        name.isBlank() -> "Введите название"
        trigger == AutomationTrigger.DAILY_AT && parseTime(triggerParam) == null -> "Время в формате ЧЧ:ММ"
        trigger != AutomationTrigger.DAILY_AT && parseHours(triggerParam) == null -> "Часы от 1 до 168"
        action.needsParam && actionParam.isBlank() -> "Заполните: ${action.paramHint}"
        actionParam.length > 1000 -> "Слишком длинный текст действия"
        else -> null
    }

    fun intervalHours(trigger: AutomationTrigger, triggerParam: String): Long = when (trigger) {
        AutomationTrigger.DAILY_AT -> 24
        else -> (parseHours(triggerParam) ?: 24).toLong()
    }

    /** Сколько ждать до первого запуска «каждый день в». */
    fun initialDelay(trigger: AutomationTrigger, triggerParam: String, now: LocalDateTime): Duration {
        if (trigger != AutomationTrigger.DAILY_AT) return Duration.ZERO
        val time = parseTime(triggerParam) ?: return Duration.ZERO
        var next = now.toLocalDate().atTime(time)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next)
    }

    /** Можно ли запустить сейчас с учётом суточного лимита. Возвращает новые счётчики. */
    fun nextCounters(entity: AutomationEntity, today: LocalDate): Pair<Boolean, Int> {
        val day = today.toString()
        val runs = if (entity.runsDay == day) entity.runsToday else 0
        return (runs < MAX_RUNS_PER_DAY) to (runs + 1)
    }

    fun describe(entity: AutomationEntity): String {
        val trigger = AutomationTrigger.fromKey(entity.triggerType)
        val action = AutomationAction.fromKey(entity.actionType)
        val whenText = when (trigger) {
            AutomationTrigger.EVERY_HOURS -> "каждые ${entity.triggerParam} ч"
            AutomationTrigger.DAILY_AT -> "каждый день в ${entity.triggerParam}"
            AutomationTrigger.WHILE_CHARGING -> "на зарядке, не чаще раза в ${entity.triggerParam} ч"
            AutomationTrigger.ON_WIFI -> "при Wi-Fi, не чаще раза в ${entity.triggerParam} ч"
            null -> "неизвестный триггер"
        }
        val whatText = when (action) {
            AutomationAction.AGENT_TASK -> "задача агентам: ${entity.actionParam.take(60)}"
            AutomationAction.NOTIFY -> "уведомление: ${entity.actionParam.take(60)}"
            AutomationAction.DEVICE_REPORT -> "отчёт о телефоне"
            null -> "неизвестное действие"
        }
        return "${whenText.replaceFirstChar { it.uppercase() }} → $whatText"
    }
}
