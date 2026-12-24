package com.example.studio

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class GitHubRepo(val fullName: String, val isPrivate: Boolean, val defaultBranch: String, val htmlUrl: String)

data class GitHubRun(
    val id: Long,
    val name: String,
    val branch: String,
    val headSha: String,
    val status: String,
    val conclusion: String?,
    val htmlUrl: String,
    val createdAt: String
) {
    val statusLabel: String get() = GitHubParsing.statusLabel(status, conclusion)
    val isFailed: Boolean get() = conclusion in setOf("failure", "timed_out", "startup_failure")
}

data class GitHubPushResult(val commitSha: String, val commitUrl: String, val filesPushed: Int)

/** Разбор ответов GitHub без сети: удобно проверять тестами. */
object GitHubParsing {
    private val REPO_NAME = Regex("^[A-Za-z0-9-]{1,39}/[A-Za-z0-9._-]{1,100}$")
    private val NEW_REPO = Regex("^[A-Za-z0-9._-]{1,100}$")
    private val BRANCH = Regex("^[A-Za-z0-9._/-]{1,100}$")

    fun isValidFullName(name: String): Boolean = REPO_NAME.matches(name.trim()) && ".." !in name
    fun isValidNewRepoName(name: String): Boolean = NEW_REPO.matches(name.trim()) && name.trim() !in setOf(".", "..")
    fun isValidBranch(name: String): Boolean =
        BRANCH.matches(name) && ".." !in name && !name.startsWith("/") && !name.endsWith("/") && !name.endsWith(".lock")

    fun repos(json: String): List<GitHubRepo> {
        val arr = JSONArray(json)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            GitHubRepo(
                fullName = o.getString("full_name"),
                isPrivate = o.optBoolean("private"),
                defaultBranch = o.optString("default_branch", "main"),
                htmlUrl = o.optString("html_url")
            )
        }
    }

    fun runs(json: String): List<GitHubRun> {
        val arr = JSONObject(json).optJSONArray("workflow_runs") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            GitHubRun(
                id = o.getLong("id"),
                name = o.optString("name"),
                branch = o.optString("head_branch"),
                headSha = o.optString("head_sha").take(7),
                status = o.optString("status"),
                conclusion = o.optString("conclusion").takeIf { it.isNotBlank() && it != "null" },
                htmlUrl = o.optString("html_url"),
                createdAt = o.optString("created_at")
            )
        }
    }

    /** Названия упавших шагов из ответа /jobs. */
    fun failedSteps(json: String): List<String> {
        val jobs = JSONObject(json).optJSONArray("jobs") ?: return emptyList()
        val result = mutableListOf<String>()
        for (i in 0 until jobs.length()) {
            val job = jobs.getJSONObject(i)
            val steps = job.optJSONArray("steps") ?: continue
            for (j in 0 until steps.length()) {
                val s = steps.getJSONObject(j)
                if (s.optString("conclusion") == "failure") result.add("${job.optString("name")} → ${s.optString("name")}")
            }
        }
        return result
    }

    fun firstFailedJobId(json: String): Long? {
        val jobs = JSONObject(json).optJSONArray("jobs") ?: return null
        for (i in 0 until jobs.length()) {
            val job = jobs.getJSONObject(i)
            if (job.optString("conclusion") == "failure") return job.getLong("id")
        }
        return null
    }

    fun statusLabel(status: String, conclusion: String?): String = when {
        status == "queued" || status == "waiting" || status == "pending" -> "В очереди"
        status == "in_progress" -> "Идёт сборка"
        conclusion == "success" -> "Успешно"
        conclusion == "failure" -> "Ошибка"
        conclusion == "cancelled" -> "Отменена"
        conclusion == "timed_out" -> "Превышено время"
        conclusion == "skipped" -> "Пропущена"
        else -> conclusion ?: status
    }

    /** Строки лога, где упала сборка: ошибки компилятора, тестов, Gradle. */
    fun errorExcerpt(log: String, maxChars: Int = 6_000): String {
        val lines = log.lines()
        val markers = Regex("(^e: |error:|FAILED|Exception|AssertionError|BUILD FAILED|Traceback|##\\[error\\])")
        val hits = lines.withIndex().filter { markers.containsMatchIn(it.value) }.map { it.index }
        val picked = sortedSetOf<Int>()
        hits.forEach { idx -> for (k in (idx - 2).coerceAtLeast(0)..(idx + 3).coerceAtMost(lines.lastIndex)) picked.add(k) }
        val text = if (picked.isEmpty()) lines.takeLast(80).joinToString("\n")
        else picked.joinToString("\n") { lines[it] }
        return text.takeLast(maxChars)
    }
}

/**
 * Клиент GitHub REST API по личному токену пользователя.
 * Токен хранится зашифрованным в Android Keystore и никогда не пишется в логи.
 */
class GitHubClient(
    private val token: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
    private val baseUrl: String = "https://api.github.com"
) {
    private val json = "application/json; charset=utf-8".toMediaType()

    class GitHubException(val code: Int, message: String) : Exception(message)

    private fun request(method: String, path: String, body: JSONObject? = null): String {
        val builder = Request.Builder()
            .url(baseUrl + path)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "MyAI-Android")
        val reqBody = body?.toString()?.toRequestBody(json)
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(reqBody ?: "{}".toRequestBody(json))
            "PATCH" -> builder.patch(reqBody ?: "{}".toRequestBody(json))
            else -> error("Метод $method не поддерживается")
        }
        http.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw GitHubException(resp.code, describeError(resp.code, text))
            return text
        }
    }

    private fun describeError(code: Int, body: String): String {
        val apiMessage = runCatching { JSONObject(body).optString("message") }.getOrNull().orEmpty()
        val hint = when (code) {
            401 -> "Токен не подходит или истёк"
            403 -> "У токена нет нужного доступа (Contents, Actions, Workflows) или лимит запросов"
            404 -> "Репозиторий или ветка не найдены, либо у токена нет к ним доступа"
            409 -> "Репозиторий пустой"
            422 -> "GitHub не принял данные"
            else -> "Ошибка GitHub"
        }
        return if (apiMessage.isNotBlank()) "$hint ($code): $apiMessage" else "$hint ($code)"
    }

    fun login(): String = JSONObject(request("GET", "/user")).getString("login")

    fun listRepos(): List<GitHubRepo> =
        GitHubParsing.repos(request("GET", "/user/repos?per_page=50&sort=updated&affiliation=owner,collaborator"))

    /** Создаёт приватный репозиторий с первым коммитом (README), чтобы в нём была ветка. */
    fun createPrivateRepo(name: String, description: String): GitHubRepo {
        require(GitHubParsing.isValidNewRepoName(name)) { "Имя репозитория: латиница, цифры, . _ -" }
        val body = JSONObject()
            .put("name", name.trim())
            .put("description", description.take(300))
            .put("private", true)
            .put("auto_init", true)
        val o = JSONObject(request("POST", "/user/repos", body))
        return GitHubRepo(o.getString("full_name"), o.optBoolean("private"), o.optString("default_branch", "main"), o.optString("html_url"))
    }

    /**
     * Один коммит со всеми файлами проекта через Git Data API.
     * Если ветки ещё нет, она создаётся от ветки по умолчанию.
     */
    fun pushFiles(repo: String, branch: String, files: List<StudioFile>, message: String): GitHubPushResult {
        require(GitHubParsing.isValidFullName(repo)) { "Репозиторий в виде владелец/имя" }
        require(GitHubParsing.isValidBranch(branch)) { "Недопустимое имя ветки" }
        val safeFiles = files.filter { ProjectPaths.isSafe(it.path) }
        require(safeFiles.isNotEmpty()) { "В проекте нет файлов" }

        val branchSha = runCatching {
            JSONObject(request("GET", "/repos/$repo/git/ref/heads/$branch")).getJSONObject("object").getString("sha")
        }.getOrElse { e -> if (e is GitHubException && e.code == 404) null else throw e }

        val parentSha = branchSha ?: run {
            val defaultBranch = JSONObject(request("GET", "/repos/$repo")).optString("default_branch", "main")
            JSONObject(request("GET", "/repos/$repo/git/ref/heads/$defaultBranch")).getJSONObject("object").getString("sha")
        }
        val baseTree = JSONObject(request("GET", "/repos/$repo/git/commits/$parentSha"))
            .getJSONObject("tree").getString("sha")

        val treeItems = JSONArray()
        safeFiles.forEach { f ->
            val blob = JSONObject(
                request(
                    "POST", "/repos/$repo/git/blobs",
                    JSONObject()
                        .put("content", Base64.encodeToString(f.content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                        .put("encoding", "base64")
                )
            ).getString("sha")
            treeItems.put(JSONObject().put("path", f.path).put("mode", "100644").put("type", "blob").put("sha", blob))
        }
        val treeSha = JSONObject(
            request("POST", "/repos/$repo/git/trees", JSONObject().put("base_tree", baseTree).put("tree", treeItems))
        ).getString("sha")
        val commit = JSONObject(
            request(
                "POST", "/repos/$repo/git/commits",
                JSONObject().put("message", message).put("tree", treeSha).put("parents", JSONArray().put(parentSha))
            )
        )
        val commitSha = commit.getString("sha")
        if (branchSha == null) {
            request("POST", "/repos/$repo/git/refs", JSONObject().put("ref", "refs/heads/$branch").put("sha", commitSha))
        } else {
            request("PATCH", "/repos/$repo/git/refs/heads/$branch", JSONObject().put("sha", commitSha).put("force", false))
        }
        return GitHubPushResult(commitSha, commit.optString("html_url"), safeFiles.size)
    }

    fun listRuns(repo: String, branch: String?): List<GitHubRun> {
        val query = if (branch.isNullOrBlank()) "" else "&branch=" + java.net.URLEncoder.encode(branch, "UTF-8")
        return GitHubParsing.runs(request("GET", "/repos/$repo/actions/runs?per_page=10$query"))
    }

    fun rerunFailed(repo: String, runId: Long) {
        request("POST", "/repos/$repo/actions/runs/$runId/rerun-failed-jobs")
    }

    /** Упавшие шаги и выдержка из лога первой упавшей задачи. */
    fun failureReport(repo: String, runId: Long): Pair<List<String>, String> {
        val jobsJson = request("GET", "/repos/$repo/actions/runs/$runId/jobs")
        val steps = GitHubParsing.failedSteps(jobsJson)
        val jobId = GitHubParsing.firstFailedJobId(jobsJson) ?: return steps to ""
        val log = runCatching { request("GET", "/repos/$repo/actions/jobs/$jobId/logs") }.getOrDefault("")
        return steps to GitHubParsing.errorExcerpt(log)
    }
}

/** Готовые файлы GitHub Actions для шаблонов Developer Studio. */
object CiWorkflows {
    const val PATH = ".github/workflows/ci.yml"

    fun forTemplate(template: ProjectTemplate): String = when (template) {
        ProjectTemplate.KOTLIN_CONSOLE -> gradle("gradle build")
        ProjectTemplate.ANDROID_COMPOSE -> gradle("gradle assembleDebug", uploadApk = true)
        ProjectTemplate.PYTHON_SCRIPT -> """
            name: CI
            on:
              push:
              workflow_dispatch:
            jobs:
              build:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@v4
                  - uses: actions/setup-python@v5
                    with:
                      python-version: "3.12"
                  - name: Зависимости
                    run: if [ -s requirements.txt ]; then pip install -r requirements.txt; fi
                  - name: Проверка синтаксиса
                    run: python -m compileall -q .
                  - name: Тесты
                    run: if ls tests/test_*.py >/dev/null 2>&1; then pip install pytest && pytest -q; else echo "Тестов нет"; fi
        """.trimIndent() + "\n"
        ProjectTemplate.WEB_PAGE, ProjectTemplate.EMPTY -> """
            name: CI
            on:
              push:
              workflow_dispatch:
            jobs:
              check:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@v4
                  - name: Проверка файлов
                    run: |
                      ls -la
                      test -f README.md
        """.trimIndent() + "\n"
    }

    private fun gradle(task: String, uploadApk: Boolean = false): String = buildString {
        append(
            """
            name: CI
            on:
              push:
              workflow_dispatch:
            jobs:
              build:
                runs-on: ubuntu-latest
                steps:
                  - uses: actions/checkout@v4
                  - uses: actions/setup-java@v4
                    with:
                      distribution: temurin
                      java-version: "21"
                  - uses: gradle/actions/setup-gradle@v4
                    with:
                      gradle-version: "9.2.1"
                  - name: Сборка
                    run: $task
            """.trimIndent()
        )
        if (uploadApk) {
            append(
                "\n" + """
                  - uses: actions/upload-artifact@v4
                    with:
                      name: apk
                      path: app/build/outputs/apk/debug/*.apk
                """.trimIndent().prependIndent("      ")
            )
        }
        append("\n")
    }
}
