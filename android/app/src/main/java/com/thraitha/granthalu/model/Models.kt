package com.thraitha.granthalu.model

data class HealthInfo(
    val status: String,
    val booksCount: Int,
    val chunksCount: Int,
    val embeddingsCount: Int,
    val geminiConfigured: Boolean,
    val model: String
)

data class BookSummary(
    val id: Int,
    val bookNumber: Int?,
    val titleTe: String,
    val filename: String,
    val totalChunks: Int,
    val totalChars: Int,
    val sourceType: String
)

data class BookChunk(
    val id: Int,
    val bookId: Int,
    val chunkIndex: Int,
    val heading: String,
    val pageLabel: String,
    val content: String
)

data class TocEntry(
    val startChunk: Int,
    val heading: String,
    val pageLabel: String
)

data class BookReference(
    val bookId: Int,
    val bookNumber: Int?,
    val bookTitle: String,
    val chunkIndex: Int,
    val heading: String,
    val pageLabel: String,
    val excerpt: String
)

data class AskResult(
    val answerTelugu: String,
    val spokenReply: String,
    val intent: String,
    val readBookId: Int?,
    val readBookTitle: String?,
    val readStartChunk: Int,
    val references: List<BookReference>,
    val usedGemini: Boolean
)

data class ChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val spokenReply: String = "",
    val references: List<BookReference> = emptyList(),
    val usedGemini: Boolean = false
)

data class PlaybackState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isBookMode: Boolean = false,
    val bookId: Int? = null,
    val bookTitle: String = "",
    val currentChunkIndex: Int = 0,
    val totalChunks: Int = 0,
    val speechRate: Float = 1.0f,
    val statusNote: String = ""
)
