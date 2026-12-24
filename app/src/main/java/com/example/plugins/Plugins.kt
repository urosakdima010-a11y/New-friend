package com.example.plugins

import com.example.data.settings.AppSettings

/**
 * Встроенные модули My AI. Каждый можно выключить в разделе «Автоматизации и модули».
 * Сторонний код не загружается: так приложение не может получить чужой исполняемый модуль.
 */
data class PluginInfo(val id: String, val title: String, val description: String, val uses: String)

object Plugins {
    const val AUTOMATIONS = "automations"
    const val GITHUB = "github"
    const val DEVICE_ACTIONS = "device_actions"
    const val DOCUMENTS = "documents"
    const val DEV_STUDIO = "dev_studio"

    val all = listOf(
        PluginInfo(AUTOMATIONS, "Автоматизации", "Сценарии по расписанию, на зарядке и при Wi-Fi", "Фоновые задачи Android, уведомления"),
        PluginInfo(DEV_STUDIO, "Developer Studio", "Проекты, редактор кода, AI-архитектор", "Хранилище приложения"),
        PluginInfo(GITHUB, "GitHub", "Отправка проектов и сборки GitHub Actions", "Интернет, ваш токен GitHub"),
        PluginInfo(DEVICE_ACTIONS, "Действия на телефоне", "Заметки, события календаря, будильники из чата", "Системные приложения по вашему подтверждению"),
        PluginInfo(DOCUMENTS, "Документы и фото", "Кнопки «Распознать текст», «Пересказать» под вложениями", "Выбранные вами файлы")
    )

    fun isEnabled(settings: AppSettings, id: String): Boolean = id !in settings.disabledPlugins
}
