package com.example.system

import android.os.Build
import android.util.Base64
import com.example.data.local.AutomationEntity
import com.example.data.local.MemoryFactEntity
import com.example.data.local.MyAiDatabase
import com.example.data.local.ReminderEntity
import com.example.studio.ProjectPaths
import com.example.studio.ProjectTemplate
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Резервная копия My AI: память, напоминания, проекты Developer Studio и сценарии.
 * Ключи API и токены в копию не попадают никогда.
 */
object Backup {
    const val FORMAT = "myai-backup"
    const val ENCRYPTED_FORMAT = "myai-backup-encrypted"
    const val VERSION = 1
    private const val ITERATIONS = 210_000
    const val MIN_PASSWORD = 8

    data class Contents(
        val memory: List<MemoryFactEntity>,
        val reminders: List<ReminderEntity>,
        val projects: List<ProjectBackup>,
        val automations: List<AutomationEntity>
    )

    data class ProjectBackup(val name: String, val description: String, val template: String, val githubRepo: String, val githubBranch: String, val files: Map<String, String>)

    data class RestoreResult(val memory: Int, val reminders: Int, val projects: Int, val automations: Int, val skipped: Int)

    suspend fun collect(db: MyAiDatabase): Contents {
        val studio = db.devStudioDao()
        val projects = studio.getProjectsOnce().map { p ->
            ProjectBackup(p.name, p.description, p.template, p.githubRepo, p.githubBranch, studio.getFiles(p.id).associate { it.path to it.content })
        }
        return Contents(
            memory = db.memoryDao().getAllOnce(),
            reminders = db.reminderDao().getActiveOnce(),
            projects = projects,
            automations = db.automationDao().getAll()
        )
    }

    fun toJson(c: Contents, createdAt: Long = System.currentTimeMillis()): String = JSONObject()
        .put("format", FORMAT)
        .put("version", VERSION)
        .put("createdAt", createdAt)
        .put("memory", JSONArray().apply {
            c.memory.forEach {
                put(JSONObject().put("category", it.category).put("content", it.content).put("isApproved", it.isApproved)
                    .put("isEnabled", it.isEnabled).put("scope", it.scope).put("createdAt", it.createdAt))
            }
        })
        .put("reminders", JSONArray().apply {
            c.reminders.forEach {
                put(JSONObject().put("title", it.title).put("notes", it.notes).put("triggerAtMillis", it.triggerAtMillis).put("repeatDaily", it.repeatDaily))
            }
        })
        .put("projects", JSONArray().apply {
            c.projects.forEach { p ->
                put(JSONObject().put("name", p.name).put("description", p.description).put("template", p.template)
                    .put("githubRepo", p.githubRepo).put("githubBranch", p.githubBranch)
                    .put("files", JSONObject().apply { p.files.forEach { (k, v) -> put(k, v) } }))
            }
        })
        .put("automations", JSONArray().apply {
            c.automations.forEach {
                put(JSONObject().put("name", it.name).put("triggerType", it.triggerType).put("triggerParam", it.triggerParam)
                    .put("actionType", it.actionType).put("actionParam", it.actionParam))
            }
        })
        .toString(2)

    /** Разбирает копию. Бросает понятную ошибку, если файл не тот. */
    fun parse(json: String): Contents {
        val root = runCatching { JSONObject(json) }.getOrElse { throw IllegalArgumentException("Это не файл резервной копии My AI") }
        when (root.optString("format")) {
            ENCRYPTED_FORMAT -> throw IllegalArgumentException("Копия зашифрована: введите пароль")
            FORMAT -> Unit
            else -> throw IllegalArgumentException("Это не файл резервной копии My AI")
        }
        require(root.optInt("version") <= VERSION) { "Копия сделана более новой версией приложения" }
        val memory = root.optJSONArray("memory").objects().map {
            MemoryFactEntity(
                category = it.optString("category", "other"),
                content = it.getString("content"),
                isApproved = it.optBoolean("isApproved", true),
                isEnabled = it.optBoolean("isEnabled", true),
                createdAt = it.optLong("createdAt", System.currentTimeMillis()),
                scope = it.optString("scope", "all")
            )
        }
        val reminders = root.optJSONArray("reminders").objects().map {
            ReminderEntity(title = it.getString("title"), notes = it.optString("notes"), triggerAtMillis = it.getLong("triggerAtMillis"), repeatDaily = it.optBoolean("repeatDaily"))
        }
        val projects = root.optJSONArray("projects").objects().map { p ->
            val filesObj = p.optJSONObject("files") ?: JSONObject()
            ProjectBackup(
                name = p.getString("name"),
                description = p.optString("description"),
                template = p.optString("template", ProjectTemplate.EMPTY.key),
                githubRepo = p.optString("githubRepo"),
                githubBranch = p.optString("githubBranch", "main"),
                files = filesObj.keys().asSequence().associateWith { filesObj.getString(it) }
            )
        }
        val automations = root.optJSONArray("automations").objects().map {
            AutomationEntity(
                name = it.getString("name"), triggerType = it.getString("triggerType"), triggerParam = it.getString("triggerParam"),
                actionType = it.getString("actionType"), actionParam = it.optString("actionParam"),
                // После восстановления сценарии выключены: человек сам решает, что запускать на новом телефоне.
                isEnabled = false
            )
        }
        return Contents(memory, reminders, projects, automations)
    }

    /** Добавляет данные к существующим, ничего не удаляя. Повторы памяти пропускаются. */
    suspend fun restore(db: MyAiDatabase, c: Contents, now: Long = System.currentTimeMillis()): Pair<RestoreResult, List<ReminderEntity>> {
        var skipped = 0
        val existingFacts = db.memoryDao().getAllOnce().map { it.content.trim() }.toMutableSet()
        var memory = 0
        c.memory.forEach { f ->
            if (f.content.trim() in existingFacts) skipped++ else {
                db.memoryDao().insert(f.copy(id = 0)); existingFacts.add(f.content.trim()); memory++
            }
        }
        val restoredReminders = mutableListOf<ReminderEntity>()
        c.reminders.forEach { r ->
            if (!r.repeatDaily && r.triggerAtMillis < now) skipped++ else {
                val id = db.reminderDao().insert(r.copy(id = 0, isDone = false, isAlarmScheduled = false))
                restoredReminders.add(r.copy(id = id))
            }
        }
        val studio = db.devStudioDao()
        c.projects.forEach { p ->
            val id = studio.insertProject(
                com.example.data.local.DevProjectEntity(name = p.name, description = p.description, template = p.template, githubRepo = p.githubRepo, githubBranch = p.githubBranch)
            )
            p.files.forEach { (path, content) ->
                if (ProjectPaths.isSafe(path)) studio.insertFile(com.example.data.local.DevFileEntity(projectId = id, path = path, content = content)) else skipped++
            }
        }
        c.automations.forEach { db.automationDao().insert(it.copy(id = 0, isEnabled = false)) }
        return RestoreResult(memory, restoredReminders.size, c.projects.size, c.automations.size, skipped) to restoredReminders
    }

    // ---------- Шифрование паролем ----------

    fun canEncrypt(): Boolean = Build.VERSION.SDK_INT >= 26

    fun encrypt(plainJson: String, password: CharArray): String {
        check(canEncrypt()) { "Шифрование копии доступно с Android 8" }
        require(password.size >= MIN_PASSWORD) { "Пароль копии — от $MIN_PASSWORD символов" }
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(128, iv))
        val data = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("format", ENCRYPTED_FORMAT)
            .put("version", VERSION)
            .put("kdf", "PBKDF2WithHmacSHA256").put("iterations", ITERATIONS)
            .put("salt", b64(salt)).put("iv", b64(iv)).put("data", b64(data))
            .toString()
    }

    fun isEncrypted(text: String): Boolean = runCatching { JSONObject(text).optString("format") == ENCRYPTED_FORMAT }.getOrDefault(false)

    fun decrypt(encryptedJson: String, password: CharArray): String {
        check(canEncrypt()) { "Расшифровка копии доступна с Android 8" }
        val o = JSONObject(encryptedJson)
        require(o.optString("format") == ENCRYPTED_FORMAT) { "Копия не зашифрована" }
        val salt = unb64(o.getString("salt"))
        val iv = unb64(o.getString("iv"))
        val iterations = o.optInt("iterations", ITERATIONS)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt, iterations), GCMParameterSpec(128, iv))
        return runCatching { String(cipher.doFinal(unb64(o.getString("data"))), Charsets.UTF_8) }
            .getOrElse { throw IllegalArgumentException("Неверный пароль или файл повреждён") }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int = ITERATIONS): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
}
