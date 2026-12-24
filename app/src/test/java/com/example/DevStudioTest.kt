package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MyAiDatabase
import com.example.studio.ArchitectParser
import com.example.studio.CodeChecker
import com.example.studio.DevStudioRepository
import com.example.studio.ProjectPaths
import com.example.studio.ProjectTemplate
import com.example.studio.ProjectZip
import com.example.studio.StudioFile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DevStudioTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun paths_rejectEscapesAndAbsolute() {
        assertTrue(ProjectPaths.isSafe("src/main/kotlin/Main.kt"))
        assertFalse(ProjectPaths.isSafe("../secret.txt"))
        assertFalse(ProjectPaths.isSafe("/etc/passwd"))
        assertFalse(ProjectPaths.isSafe("src//Main.kt"))
        assertFalse(ProjectPaths.isSafe("файл.kt"))
        assertEquals("src/Main.kt", ProjectPaths.normalize("./src\\Main.kt/"))
    }

    @Test
    fun templates_haveOnlySafePaths() {
        ProjectTemplate.entries.forEach { t ->
            val files = t.starterFiles("Мой проект")
            assertTrue(t.name, files.isNotEmpty())
            files.forEach { assertTrue("${t.name}: ${it.path}", ProjectPaths.isSafe(it.path)) }
            files.filter { it.path.endsWith(".kt") || it.path.endsWith(".kts") || it.path.endsWith(".py") }.forEach {
                assertTrue("${t.name}: ${it.path}", CodeChecker.check(it.path, it.content).none { i -> i.severity == CodeChecker.Severity.ERROR })
            }
        }
    }

    @Test
    fun tree_putsFoldersBeforeFiles() {
        val rows = ProjectPaths.tree(listOf("README.md", "src/b.kt", "src/a.kt", "src/util/c.kt"))
        assertEquals(listOf("src", "util", "c.kt", "a.kt", "b.kt", "README.md"), rows.map { it.name })
        assertEquals(listOf(0, 1, 2, 1, 1, 0), rows.map { it.depth })
    }

    @Test
    fun parser_readsFilesAndRejectsUnsafePaths() {
        val text = """
            Делаю консольную утилиту.
            === FILE: src/Main.kt ===
            ```kotlin
            fun main() = println("hi")
            ```
            === END ===
            === FILE: ../evil.sh ===
            rm -rf /
            === END ===
            === FILE: README.md ===
            # Утилита
            === END ===
        """.trimIndent()
        val result = ArchitectParser.parse(text)
        assertEquals("Делаю консольную утилиту.", result.summary)
        assertEquals(listOf("src/Main.kt", "README.md"), result.files.map { it.path })
        assertEquals("fun main() = println(\"hi\")\n", result.files.first().content)
        assertEquals(listOf("../evil.sh"), result.rejectedPaths)
    }

    @Test
    fun checker_findsUnbalancedBrackets_ignoresStringsAndComments() {
        assertTrue(CodeChecker.check("a.kt", "fun a() {\n  val s = \"}\" // )\n}\n").none { it.severity == CodeChecker.Severity.ERROR })
        val missing = CodeChecker.check("a.kt", "fun a() {\n  if (x) {\n}\n")
        assertEquals(1, missing.count { it.severity == CodeChecker.Severity.ERROR })
        val extra = CodeChecker.check("a.js", "f())\n")
        assertTrue(extra.first().message.contains(")"))
        val py = CodeChecker.check("m.py", "def f():\n \tpass\n")
        assertTrue(py.any { it.severity == CodeChecker.Severity.ERROR })
    }

    @Test
    fun zip_containsAllFilesUnderProjectFolder() {
        val out = ByteArrayOutputStream()
        ProjectZip.write("My App", listOf(StudioFile("README.md", "x"), StudioFile("src/Main.kt", "fun main(){}")), out)
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) { val e = zip.nextEntry ?: break; names.add(e.name) }
        }
        assertEquals(listOf("my-app/README.md", "my-app/src/Main.kt"), names)
    }

    @Test
    fun repository_createsFromTemplate_savesAndApplies() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, MyAiDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repo = DevStudioRepository(db.devStudioDao())
            val id = repo.createProject("Скрипт", ProjectTemplate.PYTHON_SCRIPT)
            assertEquals(setOf("README.md", "requirements.txt", "main.py"), repo.getFiles(id).map { it.path }.toSet())

            assertTrue(repo.saveFile(id, "../x", "nope").isFailure)
            assertEquals(true, repo.saveFile(id, "tests/test_main.py", "def test(): pass\n").getOrNull())
            assertEquals(false, repo.saveFile(id, "main.py", "print('new')\n").getOrNull())

            val applied = repo.applyFiles(id, listOf(StudioFile("main.py", "print(1)\n"), StudioFile("util.py", "x = 1\n")))
            assertEquals(1, applied.created)
            assertEquals(1, applied.updated)
            assertEquals("print(1)\n", repo.getFiles(id).first { it.path == "main.py" }.content)

            repo.deleteProject(id)
            assertTrue(repo.getFiles(id).isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun migration4to5_createsStudioTables() {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) = Unit
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        try {
            val db = helper.writableDatabase
            MyAiDatabase.MIGRATION_4_5.migrate(db)
            db.execSQL("INSERT INTO dev_projects (name, description, template, createdAt, updatedAt) VALUES ('p', '', 'empty', 0, 0)")
            db.execSQL("INSERT INTO dev_files (projectId, path, content, updatedAt) VALUES (1, 'a.kt', '', 0)")
            val duplicate = runCatching {
                db.execSQL("INSERT INTO dev_files (projectId, path, content, updatedAt) VALUES (1, 'a.kt', '', 0)")
            }
            assertTrue("путь в проекте должен быть уникальным", duplicate.isFailure)
        } finally {
            helper.close()
        }
    }
}
