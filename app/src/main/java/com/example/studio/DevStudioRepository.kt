package com.example.studio

import com.example.data.local.DevFileEntity
import com.example.data.local.DevProjectEntity
import com.example.data.local.DevStudioDao
import kotlinx.coroutines.flow.Flow

class DevStudioRepository(private val dao: DevStudioDao) {
    fun observeProjects(): Flow<List<DevProjectEntity>> = dao.observeProjects()
    fun observeFiles(projectId: Long): Flow<List<DevFileEntity>> = dao.observeFiles(projectId)

    suspend fun getProject(id: Long): DevProjectEntity? = dao.getProject(id)
    suspend fun getFiles(projectId: Long): List<StudioFile> = dao.getFiles(projectId).map { StudioFile(it.path, it.content) }

    suspend fun createProject(name: String, template: ProjectTemplate, description: String = ""): Long {
        val cleanName = name.trim().ifBlank { template.title }
        val id = dao.insertProject(DevProjectEntity(name = cleanName, description = description.trim(), template = template.key))
        template.starterFiles(cleanName).forEach { dao.insertFile(DevFileEntity(projectId = id, path = it.path, content = it.content)) }
        return id
    }

    suspend fun linkGitHub(projectId: Long, repo: String, branch: String) =
        dao.linkGitHub(projectId, repo.trim(), branch.trim().ifBlank { "main" })

    suspend fun deleteProject(id: Long) {
        dao.deleteFilesOf(id)
        dao.deleteProject(id)
    }

    /** Создаёт или обновляет файл. Возвращает true, если файл новый. */
    suspend fun saveFile(projectId: Long, rawPath: String, content: String): Result<Boolean> {
        val path = ProjectPaths.normalize(rawPath)
        if (!ProjectPaths.isSafe(path)) {
            return Result.failure(IllegalArgumentException("Путь «$rawPath» не подходит: только латиница, цифры, . _ - и /"))
        }
        val existing = dao.getFile(projectId, path)
        if (existing == null) {
            dao.insertFile(DevFileEntity(projectId = projectId, path = path, content = content))
        } else {
            dao.updateFile(existing.copy(content = content, updatedAt = System.currentTimeMillis()))
        }
        dao.touchProject(projectId)
        return Result.success(existing == null)
    }

    suspend fun deleteFile(projectId: Long, path: String) {
        dao.getFile(projectId, path)?.let { dao.deleteFile(it.id) }
        dao.touchProject(projectId)
    }

    data class ApplyResult(val created: Int, val updated: Int)

    suspend fun applyFiles(projectId: Long, files: List<StudioFile>): ApplyResult {
        var created = 0
        var updated = 0
        files.forEach { f ->
            saveFile(projectId, f.path, f.content).onSuccess { isNew -> if (isNew) created++ else updated++ }
        }
        return ApplyResult(created, updated)
    }
}
