package com.example.data.model

import org.json.JSONArray
import org.json.JSONObject

data class ChatAttachment(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long = 0L,
    val isImage: Boolean = false,
    val extractedTextPreview: String? = null
)

data class WebSearchSource(
    val title: String,
    val url: String,
    val snippet: String
)

enum class ActionKind(val key: String) {
    CREATE_REMINDER("create_reminder"),
    OPEN_APP("open_app"),
    OPEN_SETTING("open_setting"),
    PROPOSE_MEMORY("propose_memory"),
    CREATE_CALENDAR_EVENT("create_calendar_event"),
    CREATE_NOTE("create_note")
}

data class PendingAction(
    val kind: ActionKind,
    val title: String,
    val detail: String,
    val payload: String,
    val triggerAtMillis: Long? = null,
    val status: String = "pending" // "pending" | "confirmed" | "cancelled"
)

object ChatJsonCodec {
    fun encodeAttachments(items: List<ChatAttachment>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("uri", item.uriString)
                    put("name", item.displayName)
                    put("mime", item.mimeType)
                    put("size", item.sizeBytes)
                    put("isImage", item.isImage)
                    if (!item.extractedTextPreview.isNullOrBlank()) {
                        put("preview", item.extractedTextPreview)
                    }
                }
            )
        }
        return arr.toString()
    }

    fun decodeAttachments(json: String): List<ChatAttachment> = runCatching {
        if (json.isBlank()) return emptyList()
        val arr = JSONArray(json)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    ChatAttachment(
                        uriString = obj.optString("uri"),
                        displayName = obj.optString("name", "Файл"),
                        mimeType = obj.optString("mime", "application/octet-stream"),
                        sizeBytes = obj.optLong("size", 0L),
                        isImage = obj.optBoolean("isImage", false),
                        extractedTextPreview = obj.optString("preview").takeIf { it.isNotBlank() }
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    fun encodeSources(items: List<WebSearchSource>): String {
        val arr = JSONArray()
        items.forEach { src ->
            arr.put(
                JSONObject().apply {
                    put("title", src.title)
                    put("url", src.url)
                    put("snippet", src.snippet)
                }
            )
        }
        return arr.toString()
    }

    fun decodeSources(json: String): List<WebSearchSource> = runCatching {
        if (json.isBlank()) return emptyList()
        val arr = JSONArray(json)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    WebSearchSource(
                        title = obj.optString("title", "Источник"),
                        url = obj.optString("url"),
                        snippet = obj.optString("snippet")
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    fun encodePendingAction(action: PendingAction?): String? {
        action ?: return null
        return JSONObject().apply {
            put("kind", action.kind.key)
            put("title", action.title)
            put("detail", action.detail)
            put("payload", action.payload)
            if (action.triggerAtMillis != null) put("triggerAtMillis", action.triggerAtMillis)
            put("status", action.status)
        }.toString()
    }

    fun decodePendingAction(json: String?): PendingAction? = runCatching {
        if (json.isNullOrBlank()) return null
        val obj = JSONObject(json)
        val kind = ActionKind.entries.firstOrNull { it.key == obj.optString("kind") } ?: return null
        PendingAction(
            kind = kind,
            title = obj.optString("title"),
            detail = obj.optString("detail"),
            payload = obj.optString("payload"),
            triggerAtMillis = if (obj.has("triggerAtMillis")) obj.optLong("triggerAtMillis") else null,
            status = obj.optString("status", "pending")
        )
    }.getOrNull()
}
