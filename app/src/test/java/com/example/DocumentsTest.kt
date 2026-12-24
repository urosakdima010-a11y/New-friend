package com.example

import com.example.ai.AiRequest
import com.example.ai.AttachmentPayloads
import com.example.ai.AttachmentPrompts
import com.example.ai.CloudPrompt
import com.example.data.model.ChatAttachment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentsTest {
    private val photo = ChatAttachment("content://photo/1", "чек.jpg", "image/jpeg", isImage = true)
    private val pdf = ChatAttachment("content://doc/2", "договор.pdf", "application/pdf", sizeBytes = 1000)
    private val txt = ChatAttachment("content://doc/3", "заметки.txt", "text/plain", extractedTextPreview = "строка 1")

    @Test
    fun suggestions_dependOnAttachmentKinds() {
        assertEquals(emptyList<AttachmentPrompts.Suggestion>(), AttachmentPrompts.suggestionsFor(emptyList()))
        assertEquals(listOf(AttachmentPrompts.OCR, AttachmentPrompts.DESCRIBE), AttachmentPrompts.suggestionsFor(listOf(photo)))
        assertEquals(listOf(AttachmentPrompts.SUMMARY, AttachmentPrompts.KEY_FACTS), AttachmentPrompts.suggestionsFor(listOf(pdf)))
        assertEquals(4, AttachmentPrompts.suggestionsFor(listOf(photo, txt)).size)
    }

    @Test
    fun pdfDetection_byMimeOrName() {
        assertTrue(AttachmentPayloads.isPdf(pdf))
        assertTrue(AttachmentPayloads.isPdf(pdf.copy(mimeType = "application/octet-stream")))
        assertFalse(AttachmentPayloads.isPdf(txt))
    }

    @Test
    fun userBody_skipsFilesSentAsMedia_butKeepsTextFiles() {
        val request = AiRequest(
            userPrompt = "Что тут?",
            history = emptyList(),
            attachments = listOf(pdf, txt),
            memoryFacts = emptyList(),
            searchSources = emptyList(),
            systemLanguageCode = "ru"
        )
        val body = CloudPrompt.userBody(request, setOf(pdf.uriString))
        assertFalse(body.contains("договор.pdf"))
        assertTrue(body.contains("заметки.txt"))
        assertTrue(body.contains("строка 1"))
    }

    @Test
    fun skippedNote_namesFiles() {
        assertEquals("", AttachmentPayloads.skippedNote(emptyList()))
        assertTrue(AttachmentPayloads.skippedNote(listOf(pdf)).contains("договор.pdf"))
    }
}
