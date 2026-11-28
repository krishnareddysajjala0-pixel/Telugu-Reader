package com.thraitha.granthalu.data

import android.content.Context
import android.util.Base64
import com.thraitha.granthalu.model.AskResult
import com.thraitha.granthalu.model.BookReference
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

class GeminiDirectClient(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val pkgName = context.packageName
    private val sha1Header: String by lazy { AppSignatureHelper.getSha1Header(context) }

    private val qaModels = listOf(
        "gemini-3.6-flash",
        "gemini-3.5-flash",
        "gemini-3.8-flash",
        "gemini-flash-latest"
    )

    private val ttsModels = listOf(
        "gemini-3.8-flash-tts",
        "gemini-3.8-flash-lite-tts",
        "gemini-3.1-flash-tts-preview",
        "gemini-2.5-flash-preview-tts"
    )

    private fun postGenerateContent(model: String, apiKey: String, bodyJson: JSONObject): JSONObject {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val reqBuilder = Request.Builder()
            .url(url)
            .addHeader("X-Goog-Api-Key", apiKey.trim())
            .addHeader("X-Android-Package", pkgName)
            .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))

        if (sha1Header.isNotEmpty()) {
            reqBuilder.addHeader("X-Android-Cert", sha1Header)
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching {
                    JSONObject(raw).getJSONObject("error").optString("message", raw)
                }.getOrElse { raw.take(240) }
                throw ApiHttpException(resp.code, msg)
            }
            return JSONObject(raw)
        }
    }

    private fun postWithFallback(models: List<String>, apiKey: String, bodyJson: JSONObject): JSONObject {
        var lastErr: Exception? = null
        for (m in models) {
            try {
                return postGenerateContent(m, apiKey, bodyJson)
            } catch (e: ApiHttpException) {
                lastErr = e
                if (e.code in setOf(404, 429, 500, 503)) continue
                throw e
            }
        }
        throw lastErr ?: IOException("Gemini API request failed")
    }

    private fun extractFirstText(resp: JSONObject): String {
        val cands = resp.optJSONArray("candidates") ?: return ""
        if (cands.length() == 0) return ""
        val parts = cands.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val t = parts.getJSONObject(i).optString("text", "")
            if (t.isNotEmpty()) sb.append(t)
        }
        return sb.toString().trim()
    }

    fun expandSearchTerms(question: String, apiKey: String): List<String> {
        if (apiKey.isBlank()) return emptyList()
        return runCatching {
            val payload = JSONObject().put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put(
                                "text",
                                "For this spiritual/devotional question about Thraitha Siddhantham Telugu books, " +
                                    "give 5 to 7 key Telugu keywords or synonyms (comma-separated, Telugu script only, no explanation):\n" +
                                    "Question: $question"
                            )
                        )
                    )
                )
            )
            val resp = postWithFallback(qaModels, apiKey, payload)
            val raw = extractFirstText(resp)
            Regex("[\\u0c00-\\u0c7fa-zA-Z0-9]+").findAll(raw)
                .map { it.value }
                .filter { it.length >= 2 }
                .distinct()
                .take(7)
                .toList()
        }.getOrElse { emptyList() }
    }

    fun answerGroundedQuestion(
        question: String,
        chunks: List<LocalRetrievedChunk>,
        apiKey: String
    ): AskResult {
        val contextBlob = chunks.mapIndexed { idx, ch ->
            val loc = listOf(ch.bookTitle, ch.heading, ch.pageLabel).filter { it.isNotBlank() }.joinToString(" | ")
            "[REF $idx] ($loc)\n${ch.content}"
        }.joinToString("\n\n---\n\n")

        val prompt = """
            మీరు త్రైత సిద్ధాంత తెలుగు ఆధ్యాత్మిక గ్రంథాలపై లోతైన అవగాహన ఉన్న సహాయక AI గురువు.
            నియమాలు:
            1. కేవలం క్రింద ఇచ్చిన [REF N] గ్రంథ భాగాల ఆధారంగానే ఖచ్చితమైన, స్పష్టమైన తెలుగు సమాధానం (answer_telugu) ఇవ్వండి.
            2. బయటి ఊహలు కలపకండి. సమాధానం ఈ గ్రంథాలలో లేకపోతే లేదని నిజాయితీగా చెప్పండి.
            3. spoken_reply లో markdown (*, #, బ్రాకెట్లు, [REF 0]) లేకుండా Android వాయిస్ సహజంగా చదివేలా సరళమైన తెలుగు వాక్యాలు ఇవ్వండి.
            4. selected_refs లో సమాధానానికి ఆధారమైన REF సంఖ్యలను (ref_index) మరియు ఆ భాగంలోని చిన్న తెలుగు వాక్యాన్ని (quote) ఇవ్వండి.

            ప్రశ్న: $question

            గ్రంథ భాగాలు:
            $contextBlob
        """.trimIndent()

        val schema = JSONObject()
            .put("type", "OBJECT")
            .put(
                "properties",
                JSONObject()
                    .put("answer_telugu", JSONObject().put("type", "STRING"))
                    .put("spoken_reply", JSONObject().put("type", "STRING"))
                    .put(
                        "selected_refs",
                        JSONObject()
                            .put("type", "ARRAY")
                            .put(
                                "items",
                                JSONObject()
                                    .put("type", "OBJECT")
                                    .put(
                                        "properties",
                                        JSONObject()
                                            .put("ref_index", JSONObject().put("type", "INTEGER"))
                                            .put("quote", JSONObject().put("type", "STRING"))
                                    )
                                    .put("required", JSONArray().put("ref_index").put("quote"))
                            )
                    )
            )
            .put("required", JSONArray().put("answer_telugu").put("spoken_reply").put("selected_refs"))

        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.2)
                    .put("responseMimeType", "application/json")
                    .put("responseSchema", schema)
            )

        val resp = postWithFallback(qaModels, apiKey, payload)
        val jsonText = extractFirstText(resp)
        val parsed = JSONObject(jsonText)

        val answerTe = parsed.optString("answer_telugu", "").trim()
        val spoken = parsed.optString("spoken_reply", "").trim().ifBlank { answerTe }
        val picks = parsed.optJSONArray("selected_refs") ?: JSONArray()

        val refsOut = mutableListOf<BookReference>()
        val seen = mutableSetOf<Pair<Int, Int>>()
        for (i in 0 until picks.length()) {
            val pick = picks.getJSONObject(i)
            val idx = pick.optInt("ref_index", -1)
            if (idx in chunks.indices) {
                val ch = chunks[idx]
                val key = ch.bookId to ch.chunkIndex
                if (seen.add(key)) {
                    val quote = pick.optString("quote", "").trim()
                    refsOut.add(
                        BookReference(
                            bookId = ch.bookId,
                            bookNumber = ch.bookNumber,
                            bookTitle = ch.bookTitle,
                            chunkIndex = ch.chunkIndex,
                            heading = ch.heading,
                            pageLabel = ch.pageLabel,
                            excerpt = quote.ifBlank { makeExcerpt(ch.content) }
                        )
                    )
                }
            }
        }

        if (refsOut.isEmpty()) {
            chunks.take(5).forEach { ch ->
                refsOut.add(
                    BookReference(
                        bookId = ch.bookId,
                        bookNumber = ch.bookNumber,
                        bookTitle = ch.bookTitle,
                        chunkIndex = ch.chunkIndex,
                        heading = ch.heading,
                        pageLabel = ch.pageLabel,
                        excerpt = makeExcerpt(ch.content)
                    )
                )
            }
        }

        return AskResult(
            answerTelugu = answerTe,
            spokenReply = spoken,
            intent = "qa",
            readBookId = null,
            readBookTitle = null,
            readStartChunk = 0,
            references = refsOut,
            usedGemini = true
        )
    }

    fun synthesizeTeluguSpeech(text: String, voiceName: String, apiKey: String): Pair<ByteArray, String> {
        val clean = text.replace(Regex("[*#_`]+"), " ")
            .replace(Regex("\\[REF\\s*\\d+]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(1200)
        if (clean.isEmpty()) throw IllegalArgumentException("Empty text")

        val payload = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", clean))
                    )
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put(
                        "speechConfig",
                        JSONObject().put(
                            "voiceConfig",
                            JSONObject().put(
                                "prebuiltVoiceConfig",
                                JSONObject().put("voiceName", voiceName.ifBlank { "Kore" })
                            )
                        )
                    )
            )

        val resp = postWithFallback(ttsModels, apiKey, payload)
        val cands = resp.optJSONArray("candidates") ?: throw IOException("No TTS candidates")
        val parts = cands.getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        for (i in 0 until parts.length()) {
            val inline = parts.getJSONObject(i).optJSONObject("inlineData") ?: continue
            val b64 = inline.optString("data", "")
            val mime = inline.optString("mimeType", "audio/wav")
            if (b64.isNotEmpty()) {
                val raw = Base64.decode(b64, Base64.DEFAULT)
                val wav = ensureWav(raw, mime)
                return wav to "wav"
            }
        }
        throw IOException("No inlineData audio in Gemini TTS response")
    }

    fun ocrPdfPagePng(pngBytes: ByteArray, apiKey: String): String {
        val b64 = Base64.encodeToString(pngBytes, Base64.NO_WRAP)
        val payload = JSONObject().put(
            "contents",
            JSONArray().put(
                JSONObject().put(
                    "parts",
                    JSONArray()
                        .put(
                            JSONObject().put(
                                "inlineData",
                                JSONObject()
                                    .put("mimeType", "image/png")
                                    .put("data", b64)
                            )
                        )
                        .put(
                            JSONObject().put(
                                "text",
                                "Extract ALL Telugu and English text from this book page into clean UTF-8 Unicode Telugu. Preserve paragraphs and headings. Return only the extracted text."
                            )
                        )
                )
            )
        )
        val resp = postWithFallback(qaModels, apiKey, payload)
        return extractFirstText(resp)
    }

    private fun ensureWav(raw: ByteArray, mime: String): ByteArray {
        if (raw.size >= 12 &&
            raw[0] == 'R'.code.toByte() && raw[1] == 'I'.code.toByte() &&
            raw[2] == 'F'.code.toByte() && raw[3] == 'F'.code.toByte()
        ) {
            return raw
        }
        val rate = Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull() ?: 24000
        val out = ByteArrayOutputStream(44 + raw.size)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + raw.size)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16) // PCM chunk size
            putShort(1.toShort()) // PCM format
            putShort(1.toShort()) // Mono
            putInt(rate)
            putInt(rate * 2) // byte rate
            putShort(2.toShort()) // block align
            putShort(16.toShort()) // bits per sample
            put("data".toByteArray())
            putInt(raw.size)
        }.array()
        out.write(header)
        out.write(raw)
        return out.toByteArray()
    }

    companion object {
        fun makeExcerpt(text: String, maxLen: Int = 240): String {
            val clean = text.replace(Regex("\\s+"), " ").trim()
            return if (clean.length <= maxLen) clean else clean.take(maxLen - 1).trimEnd() + "…"
        }
    }
}

class ApiHttpException(val code: Int, message: String) : IOException("HTTP $code: $message")
