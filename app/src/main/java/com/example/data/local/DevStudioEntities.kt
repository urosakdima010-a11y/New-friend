package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Проект Developer Studio. Файлы лежат в dev_files. */
@Entity(tableName = "dev_projects")
data class DevProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val template: String,
    /** Связанный репозиторий GitHub в виде владелец/имя; пусто — не связан. */
    val githubRepo: String = "",
    val githubBranch: String = "main",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "dev_files",
    indices = [Index(value = ["projectId", "path"], unique = true)]
)
data class DevFileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val path: String,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface DevStudioDao {
    @Query("SELECT * FROM dev_projects ORDER BY updatedAt DESC")
    fun observeProjects(): Flow<List<DevProjectEntity>>

    @Query("SELECT * FROM dev_projects ORDER BY id")
    suspend fun getProjectsOnce(): List<DevProjectEntity>

    @Query("SELECT * FROM dev_projects WHERE id = :id")
    suspend fun getProject(id: Long): DevProjectEntity?

    @Insert
    suspend fun insertProject(project: DevProjectEntity): Long

    @Update
    suspend fun updateProject(project: DevProjectEntity)

    @Query("UPDATE dev_projects SET githubRepo = :repo, githubBranch = :branch WHERE id = :id")
    suspend fun linkGitHub(id: Long, repo: String, branch: String)

    @Query("UPDATE dev_projects SET updatedAt = :now WHERE id = :id")
    suspend fun touchProject(id: Long, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM dev_projects WHERE id = :id")
    suspend fun deleteProject(id: Long)

    @Query("SELECT * FROM dev_files WHERE projectId = :projectId ORDER BY path")
    fun observeFiles(projectId: Long): Flow<List<DevFileEntity>>

    @Query("SELECT * FROM dev_files WHERE projectId = :projectId ORDER BY path")
    suspend fun getFiles(projectId: Long): List<DevFileEntity>

    @Query("SELECT * FROM dev_files WHERE projectId = :projectId AND path = :path LIMIT 1")
    suspend fun getFile(projectId: Long, path: String): DevFileEntity?

    @Insert
    suspend fun insertFile(file: DevFileEntity): Long

    @Update
    suspend fun updateFile(file: DevFileEntity)

    @Query("DELETE FROM dev_files WHERE id = :id")
    suspend fun deleteFile(id: Long)

    @Query("DELETE FROM dev_files WHERE projectId = :projectId")
    suspend fun deleteFilesOf(projectId: Long)
}
