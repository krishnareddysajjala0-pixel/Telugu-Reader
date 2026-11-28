package com.thraitha.granthalu.data

import com.thraitha.granthalu.model.AskResult
import com.thraitha.granthalu.model.BookChunk
import com.thraitha.granthalu.model.BookReference
import com.thraitha.granthalu.model.BookSummary
import com.thraitha.granthalu.model.HealthInfo
import com.thraitha.granthalu.model.TocEntry
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ApiClient(baseUrl: String = "http://10.0.2.2:8000") {

    @Volatile
    var baseUrl: String = baseUrl.trimEnd('/')
        set(value) {
            field = value.trim().trimEnd('/')
        }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    private fun getJson(path: String): JSONObject {
        val req = Request.Builder().url("$baseUrl$path").get().build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${extractError(body)}")
            }
            return JSONObject(body)
        }
    }

    private fun extractError(body: String): String {
        return try {
            JSONObject(body).optString("detail", body.take(200))
        } catch (_: Exception) {
            body.take(200)
        }
    }

    fun fetchHealth(): HealthInfo {
        val j = getJson("/api/health")
        return HealthInfo(
            status = j.optString("status", "ok"),
            booksCount = j.optInt("books_count", 0),
            chunksCount = j.optInt("chunks_count", 0),
            embeddingsCount = j.optInt("embeddings_count", 0),
            geminiConfigured = j.optBoolean("gemini_configured", false),
            model = j.optString("model", "")
        )
    }

    fun fetchBooks(query: String = ""): List<BookSummary> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val j = getJson("/api/books?q=$encoded")
        val arr = j.getJSONArray("books")
        return List(arr.length()) { idx ->
            val o = arr.getJSONObject(idx)
            BookSummary(
                id = o.getInt("id"),
                bookNumber = if (o.isNull("book_number")) null else o.getInt("book_number"),
                titleTe = o.getString("title_te"),
                filename = o.getString("filename"),
                totalChunks = o.optInt("total_chunks", 0),
                totalChars = o.optInt("total_chars", 0),
                sourceType = o.optString("source_type", "txt")
            )
        }
    }

    fun fetchToc(bookId: Int): List<TocEntry> {
        val j = getJson("/api/books/$bookId")
        val arr = j.getJSONArray("toc")
        return List(arr.length()) { idx ->
            val o = arr.getJSONObject(idx)
            TocEntry(
                startChunk = o.getInt("start_chunk"),
                heading = o.optString("heading", ""),
                pageLabel = o.optString("page_label", "")
            )
        }
    }

    fun fetchBookChunks(bookId: Int, offset: Int, limit: Int = 25): Pair<Int, List<BookChunk>> {
        val j = getJson("/api/books/$bookId/chunks?offset=$offset&limit=$limit")
        val total = j.optInt("total_chunks", 0)
        val arr = j.getJSONArray("chunks")
        val list = List(arr.length()) { idx ->
            val o = arr.getJSONObject(idx)
            BookChunk(
                id = o.getInt("id"),
                bookId = o.getInt("book_id"),
                chunkIndex = o.getInt("chunk_index"),
                heading = o.optString("heading", ""),
                pageLabel = o.optString("page_label", ""),
                content = o.getString("content")
            )
        }
        return total to list
    }

    fun askQuestion(question: String, topK: Int = 12): AskResult {
        val payload = JSONObject()
            .put("question", question)
            .put("top_k", topK)
            .toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())

        val req = Request.Builder()
            .url("$baseUrl/api/ask")
            .post(payload)
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${extractError(body)}")
            }
            val j = JSONObject(body)
            val refsArr = j.optJSONArray("references")
            val refs = if (refsArr != null) {
                List(refsArr.length()) { i ->
                    val r = refsArr.getJSONObject(i)
                    BookReference(
                        bookId = r.getInt("book_id"),
                        bookNumber = if (r.isNull("book_number")) null else r.getInt("book_number"),
                        bookTitle = r.getString("book_title"),
                        chunkIndex = r.getInt("chunk_index"),
                        heading = r.optString("heading", ""),
                        pageLabel = r.optString("page_label", ""),
                        excerpt = r.optString("excerpt", "")
                    )
                }
            } else {
                emptyList()
            }

            return AskResult(
                answerTelugu = j.optString("answer_telugu", ""),
                spokenReply = j.optString("spoken_reply", ""),
                intent = j.optString("intent", "qa"),
                readBookId = if (j.isNull("read_book_id")) null else j.optInt("read_book_id"),
                readBookTitle = if (j.isNull("read_book_title")) null else j.optString("read_book_title"),
                readStartChunk = j.optInt("read_start_chunk", 0),
                references = refs,
                usedGemini = j.optBoolean("used_gemini", false)
            )
        }
    }

    fun uploadBook(filename: String, bytes: ByteArray, mimeType: String): Pair<Int, String> {
        val mediaType = mimeType.toMediaType()
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", filename, bytes.toRequestBody(mediaType))
            .build()

        val req = Request.Builder()
            .url("$baseUrl/api/books/upload")
            .post(multipart)
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code}: ${extractError(body)}")
            }
            val j = JSONObject(body)
            return j.getInt("book_id") to j.getString("title_te")
        }
    }

    fun synthesizeSpeech(text: String, voiceName: String = "Kore"): Pair<ByteArray, String> {
        val payload = JSONObject()
            .put("text", text)
            .put("voice_name", voiceName)
            .toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())

        val req = Request.Builder()
            .url("$baseUrl/api/tts")
            .post(payload)
            .build()

        client.newCall(req).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) {
                val msg = String(bytes, Charsets.UTF_8)
                throw IOException("HTTP ${resp.code}: ${extractError(msg)}")
            }
            val ctype = resp.header("Content-Type").orEmpty().lowercase()
            val ext = if ("mpeg" in ctype || "mp3" in ctype) "mp3" else "wav"
            return bytes to ext
        }
    }
}
