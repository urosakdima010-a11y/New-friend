package com.example.ai

import android.util.Log
import com.example.data.model.WebSearchSource
import com.example.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "SecureSearchClient"

sealed interface SearchResult {
    data class Success(val sources: List<WebSearchSource>) : SearchResult
    data class NotConfigured(val message: String) : SearchResult
    data class Error(val message: String) : SearchResult
}

/**
 * Calls a user-configured HTTPS search backend proxy so third-party search API keys
 * never ship inside the Android APK.
 *
 * Expected backend contract:
 *   POST <searchBackendUrl>
 *   Body: { "query": "...", "lang": "ru", "maxResults": 5 }
 *   Response: { "results": [ { "title": "...", "url": "https://...", "snippet": "..." } ] }
 */
class SecureSearchClient(
    private val settingsRepository: SettingsRepository,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun search(query: String, lang: String = "ru"): SearchResult =
        withContext(Dispatchers.IO) {
            val settings = settingsRepository.getSnapshot()
            val url = settings.searchBackendUrl.trim()
            if (url.isBlank()) {
                return@withContext SearchResult.NotConfigured(
                    "Веб-поиск требует HTTPS-адреса вашего защищённого бэкенд-прокси. Настройте его в разделе «Настройки → Веб-поиск»."
                )
            }
            if (!url.startsWith("https://")) {
                return@withContext SearchResult.Error(
                    "Небезопасный URL поиска: разрешён только протокол HTTPS."
                )
            }
            val token = settingsRepository.readDecryptedSearchApiKey()
            val body = JSONObject().apply {
                put("query", query.trim())
                put("lang", lang)
                put("maxResults", 5)
            }.toString().toRequestBody(jsonMediaType)

            val builder = Request.Builder()
                .url(url)
                .post(body)
                .header("Content-Type", "application/json")
            if (token.isNotBlank()) {
                builder.header("Authorization", "Bearer $token")
            }

            try {
                httpClient.newCall(builder.build()).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext SearchResult.Error("Ошибка сервера поиска (HTTP ${resp.code}).")
                    }
                    val root = JSONObject(raw)
                    val arr = root.optJSONArray("results") ?: return@withContext SearchResult.Success(emptyList())
                    val sources = buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            val link = obj.optString("url")
                            if (link.startsWith("https://") || link.startsWith("http://")) {
                                add(
                                    WebSearchSource(
                                        title = obj.optString("title", link),
                                        url = link,
                                        snippet = obj.optString("snippet")
                                    )
                                )
                            }
                        }
                    }
                    SearchResult.Success(sources)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Backend web search failed", e)
                SearchResult.Error("Не удалось выполнить поиск: ${e.localizedMessage ?: "ошибка сети"}")
            }
        }
}
