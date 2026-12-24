package com.example.studio

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Один файл проекта в памяти: путь от корня проекта и текст. */
data class StudioFile(val path: String, val content: String)

/** Стартовые шаблоны проекта. Файлы рабочие, без заглушек «TODO: реализовать». */
enum class ProjectTemplate(val key: String, val title: String) {
    EMPTY("empty", "Пустой"),
    KOTLIN_CONSOLE("kotlin_console", "Kotlin, консоль"),
    ANDROID_COMPOSE("android_compose", "Android, Compose"),
    PYTHON_SCRIPT("python_script", "Python, скрипт"),
    WEB_PAGE("web_page", "Сайт, HTML");

    fun starterFiles(projectName: String): List<StudioFile> {
        val safeName = projectName.ifBlank { "Проект" }
        val readme = StudioFile("README.md", "# $safeName\n\nСоздано в My AI Developer Studio.\n")
        return when (this) {
            EMPTY -> listOf(readme)
            KOTLIN_CONSOLE -> listOf(
                readme,
                StudioFile(
                    "settings.gradle.kts",
                    "rootProject.name = \"${ProjectPaths.slug(safeName)}\"\n"
                ),
                StudioFile(
                    "build.gradle.kts",
                    """
                    plugins {
                        kotlin("jvm") version "2.4.21"
                        application
                    }

                    repositories { mavenCentral() }

                    kotlin { jvmToolchain(21) }

                    application { mainClass.set("MainKt") }
                    """.trimIndent() + "\n"
                ),
                StudioFile(
                    "src/main/kotlin/Main.kt",
                    """
                    fun main(args: Array<String>) {
                        val name = args.firstOrNull() ?: "мир"
                        println("Привет, ${'$'}name!")
                    }
                    """.trimIndent() + "\n"
                )
            )
            ANDROID_COMPOSE -> listOf(
                readme,
                StudioFile(
                    "settings.gradle.kts",
                    """
                    pluginManagement {
                        repositories { google(); mavenCentral(); gradlePluginPortal() }
                    }
                    dependencyResolutionManagement {
                        repositories { google(); mavenCentral() }
                    }
                    rootProject.name = "${ProjectPaths.slug(safeName)}"
                    include(":app")
                    """.trimIndent() + "\n"
                ),
                StudioFile(
                    "build.gradle.kts",
                    """
                    plugins {
                        id("com.android.application") version "9.1.1" apply false
                        id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
                    }
                    """.trimIndent() + "\n"
                ),
                StudioFile(
                    "app/build.gradle.kts",
                    """
                    plugins {
                        id("com.android.application")
                        id("org.jetbrains.kotlin.plugin.compose")
                    }

                    android {
                        namespace = "com.example.app"
                        compileSdk = 36
                        defaultConfig {
                            applicationId = "com.example.app"
                            minSdk = 24
                            targetSdk = 36
                            versionCode = 1
                            versionName = "1.0"
                        }
                        buildFeatures { compose = true }
                    }

                    dependencies {
                        implementation(platform("androidx.compose:compose-bom:2025.12.00"))
                        implementation("androidx.activity:activity-compose:1.12.1")
                        implementation("androidx.compose.material3:material3")
                    }
                    """.trimIndent() + "\n"
                ),
                StudioFile(
                    "app/src/main/AndroidManifest.xml",
                    """
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <application android:label="$safeName">
                            <activity android:name=".MainActivity" android:exported="true">
                                <intent-filter>
                                    <action android:name="android.intent.action.MAIN" />
                                    <category android:name="android.intent.category.LAUNCHER" />
                                </intent-filter>
                            </activity>
                        </application>
                    </manifest>
                    """.trimIndent() + "\n"
                ),
                StudioFile(
                    "app/src/main/java/com/example/app/MainActivity.kt",
                    """
                    package com.example.app

                    import android.os.Bundle
                    import androidx.activity.ComponentActivity
                    import androidx.activity.compose.setContent
                    import androidx.compose.material3.MaterialTheme
                    import androidx.compose.material3.Text

                    class MainActivity : ComponentActivity() {
                        override fun onCreate(savedInstanceState: Bundle?) {
                            super.onCreate(savedInstanceState)
                            setContent {
                                MaterialTheme { Text("Привет из $safeName") }
                            }
                        }
                    }
                    """.trimIndent() + "\n"
                )
            )
            PYTHON_SCRIPT -> listOf(
                readme,
                StudioFile("requirements.txt", ""),
                StudioFile(
                    "main.py",
                    """
                    import sys


                    def main() -> None:
                        name = sys.argv[1] if len(sys.argv) > 1 else "мир"
                        print(f"Привет, {name}!")


                    if __name__ == "__main__":
                        main()
                    """.trimIndent() + "\n"
                )
            )
            WEB_PAGE -> listOf(
                readme,
                StudioFile(
                    "index.html",
                    """
                    <!DOCTYPE html>
                    <html lang="ru">
                    <head>
                      <meta charset="utf-8">
                      <meta name="viewport" content="width=device-width, initial-scale=1">
                      <title>$safeName</title>
                      <link rel="stylesheet" href="style.css">
                    </head>
                    <body>
                      <h1>$safeName</h1>
                      <button id="hello">Нажми</button>
                      <script src="script.js"></script>
                    </body>
                    </html>
                    """.trimIndent() + "\n"
                ),
                StudioFile(
                    "style.css",
                    "body { font-family: sans-serif; background: #0b1020; color: #e6f1ff; padding: 24px; }\n"
                ),
                StudioFile(
                    "script.js",
                    "document.getElementById('hello').addEventListener('click', () => alert('Привет!'));\n"
                )
            )
        }
    }

    companion object {
        fun fromKey(key: String): ProjectTemplate = entries.firstOrNull { it.key == key } ?: EMPTY
    }
}

/** Проверка и разбор путей внутри проекта. */
object ProjectPaths {
    private val SAFE_SEGMENT = Regex("[A-Za-z0-9._\\-]+")
    const val MAX_PATH = 200

    fun normalize(raw: String): String {
        var p = raw.trim().replace('\\', '/')
        while (p.startsWith("./")) p = p.removePrefix("./")
        return p.replace(Regex("/{2,}"), "/").trimEnd('/')
    }

    /** Путь безопасен: относительный, без «..», только латиница, цифры, точка, дефис, подчёркивание. */
    fun isSafe(path: String): Boolean {
        if (path.isBlank() || path.length > MAX_PATH || path.startsWith("/")) return false
        val segments = path.split('/')
        return segments.all { it.isNotEmpty() && it != "." && it != ".." && SAFE_SEGMENT.matches(it) }
    }

    fun slug(name: String): String =
        name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "project" }

    fun languageOf(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "kt", "kts" -> "Kotlin"
        "java" -> "Java"
        "py" -> "Python"
        "js" -> "JavaScript"
        "ts" -> "TypeScript"
        "html", "htm" -> "HTML"
        "css" -> "CSS"
        "json" -> "JSON"
        "xml" -> "XML"
        "md" -> "Markdown"
        "yml", "yaml" -> "YAML"
        "gradle" -> "Gradle"
        "sh" -> "Shell"
        else -> "Текст"
    }

    data class TreeRow(val depth: Int, val name: String, val path: String, val isDir: Boolean)

    /** Плоское дерево: папки перед файлами, всё по алфавиту. */
    fun tree(paths: Collection<String>): List<TreeRow> {
        val dirs = sortedSetOf<String>()
        paths.forEach { p ->
            val parts = p.split('/')
            for (i in 1 until parts.size) dirs.add(parts.take(i).joinToString("/"))
        }
        val rows = mutableListOf<TreeRow>()
        fun walk(prefix: String, depth: Int) {
            val childDirs = dirs.filter { parentOf(it) == prefix }.sorted()
            val childFiles = paths.filter { parentOf(it) == prefix }.sorted()
            childDirs.forEach { d ->
                rows.add(TreeRow(depth, d.substringAfterLast('/'), d, true))
                walk(d, depth + 1)
            }
            childFiles.forEach { f -> rows.add(TreeRow(depth, f.substringAfterLast('/'), f, false)) }
        }
        walk("", 0)
        return rows
    }

    private fun parentOf(path: String): String = if ('/' in path) path.substringBeforeLast('/') else ""
}

/**
 * Разбор ответа AI-архитектора. Формат, который мы просим у модели:
 * === FILE: путь ===
 * содержимое
 * === END ===
 */
object ArchitectParser {
    data class Result(val summary: String, val files: List<StudioFile>, val rejectedPaths: List<String>)

    private val START = Regex("^===\\s*FILE:\\s*(.+?)\\s*===\\s*$")
    private val END = Regex("^===\\s*END\\s*===\\s*$")

    fun parse(text: String): Result {
        val summary = StringBuilder()
        val files = linkedMapOf<String, String>()
        val rejected = mutableListOf<String>()
        var currentPath: String? = null
        val buffer = StringBuilder()

        fun flush() {
            val raw = currentPath ?: return
            val path = ProjectPaths.normalize(raw)
            if (ProjectPaths.isSafe(path)) files[path] = stripFences(buffer.toString())
            else rejected.add(raw)
            currentPath = null
            buffer.clear()
        }

        text.lines().forEach { line ->
            val start = START.find(line)
            when {
                start != null -> {
                    flush()
                    currentPath = start.groupValues[1]
                }
                currentPath != null && END.matches(line) -> flush()
                currentPath != null -> buffer.append(line).append('\n')
                else -> summary.append(line).append('\n')
            }
        }
        flush()
        return Result(summary.toString().trim(), files.map { StudioFile(it.key, it.value) }, rejected)
    }

    /** Убирает обёртку ```lang ... ```, если модель её добавила. */
    fun stripFences(content: String): String {
        val lines = content.trimEnd('\n').lines().toMutableList()
        if (lines.isNotEmpty() && lines.first().trim().startsWith("```")) lines.removeAt(0)
        if (lines.isNotEmpty() && lines.last().trim() == "```") lines.removeAt(lines.lastIndex)
        return lines.joinToString("\n") + "\n"
    }
}

/** Быстрая проверка текста кода. Это не компиляция: она ловит только очевидные ошибки. */
object CodeChecker {
    enum class Severity { ERROR, WARNING, INFO }
    data class Issue(val line: Int, val message: String, val severity: Severity)

    const val LONG_LINE = 160

    fun check(path: String, content: String): List<Issue> {
        val issues = mutableListOf<Issue>()
        val lang = ProjectPaths.languageOf(path)
        val hashComments = lang == "Python" || lang == "Shell" || lang == "YAML"
        if (lang in setOf("Kotlin", "Java", "JavaScript", "TypeScript", "CSS", "JSON", "Gradle", "Python")) {
            issues += checkBrackets(content, hashComments)
        }
        content.lines().forEachIndexed { index, line ->
            if (line.length > LONG_LINE) issues += Issue(index + 1, "Строка длиннее $LONG_LINE символов", Severity.INFO)
            if (Regex("\\bTODO\\b").containsMatchIn(line)) issues += Issue(index + 1, "Есть TODO", Severity.INFO)
        }
        if (lang == "Python") {
            val mixed = content.lines().withIndex().firstOrNull { (_, l) ->
                val indent = l.takeWhile { it == ' ' || it == '\t' }
                ' ' in indent && '\t' in indent
            }
            if (mixed != null) issues += Issue(mixed.index + 1, "Табы и пробелы в одном отступе", Severity.ERROR)
        }
        return issues
    }

    private fun checkBrackets(content: String, hashComments: Boolean): List<Issue> {
        val pairs = mapOf(')' to '(', '}' to '{', ']' to '[')
        val stack = ArrayDeque<Pair<Char, Int>>()
        var line = 1
        var i = 0
        var inString: Char? = null
        var inBlockComment = false
        while (i < content.length) {
            val c = content[i]
            val next = content.getOrNull(i + 1)
            if (c == '\n') {
                line++
                if (inString != null && inString != '`') inString = null
                i++
                continue
            }
            when {
                inBlockComment -> if (c == '*' && next == '/') { inBlockComment = false; i++ }
                inString != null -> when {
                    c == '\\' -> i++
                    c == inString -> inString = null
                }
                c == '/' && next == '/' && !hashComments -> {
                    while (i < content.length && content[i] != '\n') i++
                    continue
                }
                c == '#' && hashComments -> {
                    while (i < content.length && content[i] != '\n') i++
                    continue
                }
                c == '/' && next == '*' && !hashComments -> { inBlockComment = true; i++ }
                c == '"' || c == '\'' || c == '`' -> inString = c
                c == '(' || c == '{' || c == '[' -> stack.addLast(c to line)
                c in pairs -> {
                    val open = stack.removeLastOrNull()
                    if (open == null || open.first != pairs[c]) {
                        return listOf(Issue(line, "Лишняя или не та закрывающая скобка «$c»", Severity.ERROR))
                    }
                }
            }
            i++
        }
        return stack.lastOrNull()?.let { (ch, ln) -> listOf(Issue(ln, "Скобка «$ch» не закрыта", Severity.ERROR)) }
            ?: emptyList()
    }
}

/** Архив проекта для отправки или переноса на компьютер. */
object ProjectZip {
    fun write(rootFolder: String, files: List<StudioFile>, out: OutputStream) {
        val root = ProjectPaths.slug(rootFolder)
        ZipOutputStream(out).use { zip ->
            files.filter { ProjectPaths.isSafe(it.path) }.forEach { file ->
                zip.putNextEntry(ZipEntry("$root/${file.path}"))
                zip.write(file.content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }
}

/** Подсказки для AI-архитектора. */
object ArchitectPrompts {
    const val SYSTEM = """Ты — AI-архитектор в My AI Developer Studio. Проектируешь структуру проекта и пишешь рабочий код.
Правила:
- Сначала 2–4 строки: что делаешь и почему так.
- Потом каждый файл строго в формате:
=== FILE: относительный/путь/файла.ext ===
полное содержимое файла
=== END ===
- Пути только латиницей, цифрами и символами . _ - /, без «..» и без ведущего «/».
- Пиши файлы целиком, без «...» и без заглушек «TODO: реализовать».
- Не добавляй ключи, пароли и токены в код. Секреты читаются из окружения или настроек.
- Меняй только файлы, которые нужны для задачи."""

    fun projectContext(projectName: String, template: String, files: List<StudioFile>, maxChars: Int = 12_000): String =
        buildString {
            append("Проект: $projectName (шаблон: $template)\n")
            append("Файлы:\n")
            files.forEach { append("- ${it.path} (${it.content.length} симв.)\n") }
            var budget = maxChars
            files.forEach { f ->
                if (budget <= 0) return@forEach
                val chunk = f.content.take(budget)
                append("\n=== FILE: ${f.path} ===\n").append(chunk)
                if (!chunk.endsWith("\n")) append('\n')
                append("=== END ===\n")
                budget -= chunk.length
            }
        }
}
