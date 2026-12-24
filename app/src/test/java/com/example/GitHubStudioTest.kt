package com.example

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MyAiDatabase
import com.example.studio.CiWorkflows
import com.example.studio.GitHubClient
import com.example.studio.GitHubParsing
import com.example.studio.ProjectTemplate
import com.example.studio.StudioFile
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GitHubStudioTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun names_validated() {
        assertTrue(GitHubParsing.isValidFullName("urosakdima010-a11y/New-friend"))
        assertFalse(GitHubParsing.isValidFullName("New-friend"))
        assertFalse(GitHubParsing.isValidFullName("a/../b"))
        assertTrue(GitHubParsing.isValidBranch("v2/stage-7"))
        assertFalse(GitHubParsing.isValidBranch("bad..branch"))
        assertFalse(GitHubParsing.isValidNewRepoName("моё"))
    }

    @Test
    fun runs_parsedWithRussianLabels() {
        val json = """{"workflow_runs":[
            {"id":1,"name":"CI","head_branch":"main","head_sha":"abcdef123","status":"completed","conclusion":"failure","html_url":"https://github.com/o/r/actions/runs/1","created_at":"2026-12-24T10:00:00Z"},
            {"id":2,"name":"CI","head_branch":"main","head_sha":"999","status":"in_progress","conclusion":null,"html_url":"u","created_at":"t"}]}"""
        val runs = GitHubParsing.runs(json)
        assertEquals("Ошибка", runs[0].statusLabel)
        assertTrue(runs[0].isFailed)
        assertEquals("abcdef1", runs[0].headSha)
        assertEquals("Идёт сборка", runs[1].statusLabel)
        assertNull(runs[1].conclusion)
    }

    @Test
    fun failedSteps_andLogExcerpt() {
        val jobs = """{"jobs":[{"id":7,"name":"build","conclusion":"failure","steps":[
            {"name":"Checkout","conclusion":"success"},{"name":"Сборка","conclusion":"failure"}]}]}"""
        assertEquals(listOf("build → Сборка"), GitHubParsing.failedSteps(jobs))
        assertEquals(7L, GitHubParsing.firstFailedJobId(jobs))
        val log = (1..50).joinToString("\n") { "строка $it" } + "\ne: Main.kt:3 Unresolved reference 'x'\n" + "ещё"
        val excerpt = GitHubParsing.errorExcerpt(log)
        assertTrue(excerpt.contains("Unresolved reference"))
        assertFalse(excerpt.contains("строка 10\n"))
    }

    @Test
    fun ciWorkflows_areValidLookingYaml() {
        ProjectTemplate.entries.forEach { t ->
            val yml = CiWorkflows.forTemplate(t)
            assertFalse(t.name, '\t' in yml)
            assertTrue(t.name, yml.contains("runs-on: ubuntu-latest"))
            assertTrue(t.name, yml.contains("actions/checkout@v4"))
        }
        val android = CiWorkflows.forTemplate(ProjectTemplate.ANDROID_COMPOSE)
        assertTrue(android.contains("\n      - uses: actions/upload-artifact@v4\n        with:\n          name: apk"))
    }

    @Test
    fun pushFiles_makesOneCommitAndMovesBranch() {
        val calls = mutableListOf<String>()
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val path = req.url.encodedPath
            calls.add("${req.method} $path")
            assertEquals("Bearer t0ken", req.header("Authorization"))
            val body = when {
                req.method == "GET" && path.endsWith("/git/ref/heads/main") -> """{"object":{"sha":"parent1"}}"""
                req.method == "GET" && path.endsWith("/git/commits/parent1") -> """{"tree":{"sha":"tree0"}}"""
                req.method == "POST" && path.endsWith("/git/blobs") -> """{"sha":"blob${calls.size}"}"""
                req.method == "POST" && path.endsWith("/git/trees") -> {
                    val sent = Buffer().also { req.body!!.writeTo(it) }.readUtf8()
                    assertEquals("tree0", JSONObject(sent).getString("base_tree"))
                    assertEquals(2, JSONObject(sent).getJSONArray("tree").length())
                    """{"sha":"tree1"}"""
                }
                req.method == "POST" && path.endsWith("/git/commits") -> """{"sha":"commit1234567","html_url":"https://github.com/o/r/commit/commit1234567"}"""
                req.method == "PATCH" && path.endsWith("/git/refs/heads/main") -> """{"object":{"sha":"commit1234567"}}"""
                else -> error("Неожиданный запрос ${req.method} $path")
            }
            Response.Builder()
                .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
        val client = GitHubClient("t0ken", OkHttpClient.Builder().addInterceptor(interceptor).build())
        val result = client.pushFiles(
            "o/r", "main",
            listOf(StudioFile("README.md", "# Привет"), StudioFile("src/Main.kt", "fun main(){}"), StudioFile("../evil", "x")),
            "test"
        )
        assertEquals(2, result.filesPushed)
        assertEquals("commit1234567", result.commitSha)
        assertEquals("PATCH /repos/o/r/git/refs/heads/main", calls.last())
        assertEquals(2, calls.count { it.endsWith("/git/blobs") })
    }

    @Test
    fun migration5to6_addsGitHubColumns() {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(db: SupportSQLiteDatabase) = MyAiDatabase.MIGRATION_4_5.migrate(db)
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        try {
            val db = helper.writableDatabase
            db.execSQL("INSERT INTO dev_projects (name, description, template, createdAt, updatedAt) VALUES ('p', '', 'empty', 0, 0)")
            MyAiDatabase.MIGRATION_5_6.migrate(db)
            db.query("SELECT githubRepo, githubBranch FROM dev_projects").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("", c.getString(0))
                assertEquals("main", c.getString(1))
            }
        } finally {
            helper.close()
        }
    }
}
