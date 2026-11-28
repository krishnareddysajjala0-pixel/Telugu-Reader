package com.thraitha.granthalu.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import java.io.ByteArrayOutputStream

object DocumentImporter {

    private val teluguCharRegex = Regex("[\\u0c00-\\u0c7f]")
    private val pageMarkerRegex = Regex("^---\\s*Page\\s*(\\d+)\\s*---$", RegexOption.IGNORE_CASE)

    fun importBookToLocalDb(
        context: Context,
        uri: Uri,
        filename: String,
        mimeType: String,
        db: LocalLibraryDb,
        gemini: GeminiDirectClient,
        apiKey: String
    ): Pair<Int, String> {
        val isPdf = filename.endsWith(".pdf", ignoreCase = true) || "pdf" in mimeType.lowercase()
        val rawText = if (!isPdf) {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.readBytes().toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
            } ?: throw IllegalStateException("ఫైల్ చదవలేకపోయాము")
        } else {
            extractPdfWithRendererAndGemini(context, uri, gemini, apiKey)
        }

        if (rawText.isBlank()) {
            throw IllegalStateException("ఈ ఫైల్ నుండి తెలుగు టెక్స్ట్ తీయలేకపోయాము.")
        }

        val (bookNum, titleTe) = parseBookMeta(filename, rawText)
        val chunks = splitIntoChunks(rawText, titleTe)
        val bookId = db.insertNewBook(
            bookNumber = bookNum,
            titleTe = titleTe,
            filename = filename,
            sourceType = if (isPdf) "pdf" else "txt",
            chunks = chunks,
            totalChars = rawText.length
        )
        return bookId to titleTe
    }

    private fun extractPdfWithRendererAndGemini(
        context: Context,
        uri: Uri,
        gemini: GeminiDirectClient,
        apiKey: String
    ): String {
        if (apiKey.isBlank()) {
            throw IllegalStateException(
                "PDF ఫైల్‌ను చదవడానికి ముందుగా ⚙ సెట్టింగ్‌లలో Gemini API Key ఇవ్వండి."
            )
        }
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("PDF ఫైల్ ఓపెన్ కాలేదు")

        val pagesOut = mutableListOf<String>()
        pfd.use { fd ->
            PdfRenderer(fd).use { renderer ->
                val count = renderer.pageCount
                for (i in 0 until count) {
                    renderer.openPage(i).use { page ->
                        val scale = 2.0f
                        val width = (page.width * scale).toInt().coerceAtMost(1800)
                        val height = (page.height * scale).toInt().coerceAtMost(2400)
                        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        val pngStream = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.PNG, 90, pngStream)
                        bmp.recycle()

                        val extracted = gemini.ocrPdfPagePng(pngStream.toByteArray(), apiKey)
                        if (extracted.isNotBlank()) {
                            pagesOut.add("--- Page ${i + 1} ---\n$extracted")
                        }
                    }
                }
            }
        }
        return pagesOut.joinToString("\n\n")
    }

    private fun parseBookMeta(filename: String, text: String): Pair<Int?, String> {
        val numMatch = Regex("^(\\d+)").find(filename)
        val bookNum = numMatch?.groupValues?.get(1)?.toIntOrNull()

        var stem = filename.replace(Regex("\\.[^.]+$"), "")
        stem = stem.replace(Regex("^\\d+[\\s_.-]*"), "")
        stem = stem.replace(Regex("(\\(\\d+\\)|1\\s*\\(\\d+\\)|1$)"), "")
        stem = stem.replace('_', ' ').trim(' ', '-', '.')

        val firstLines = text.lineSequence().map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }.take(8).toList()
        val first = firstLines.firstOrNull()
        if (first != null && first.length in 2..80 && teluguCharRegex.findAll(first).count() >= 2 && !first.startsWith("---")) {
            return bookNum to first
        }
        return bookNum to stem.ifBlank { filename }
    }

    private fun splitIntoChunks(
        text: String,
        bookTitle: String,
        targetChars: Int = 1100,
        overlapChars: Int = 160
    ): List<Triple<String, String, String>> {
        val normalized = text.replace("\r\n", "\n").replace("\r", "\n")
        val rawBlocks = normalized.split(Regex("\n{2,}")).map { it.trim() }.filter { it.isNotEmpty() }

        val paragraphs = mutableListOf<Triple<String, String, String>>()
        var currentHeading = bookTitle
        var currentPage = ""

        for (block in rawBlocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val buf = mutableListOf<String>()
            for (ln in lines) {
                val pm = pageMarkerRegex.matchEntire(ln)
                if (pm != null) {
                    if (buf.isNotEmpty()) {
                        paragraphs.add(Triple(currentHeading, currentPage, buf.joinToString("\n")))
                        buf.clear()
                    }
                    currentPage = "పేజీ ${pm.groupValues[1]}"
                    continue
                }
                if (lines.size <= 4 && ln.length <= 45 && !ln.endsWith(".") && !ln.endsWith("।") && !ln.endsWith(",")) {
                    if (buf.isNotEmpty()) {
                        paragraphs.add(Triple(currentHeading, currentPage, buf.joinToString("\n")))
                        buf.clear()
                    }
                    currentHeading = ln.trimEnd(':')
                }
                buf.add(ln)
            }
            if (buf.isNotEmpty()) {
                val joined = buf.joinToString("\n")
                if (joined.length <= targetChars) {
                    paragraphs.add(Triple(currentHeading, currentPage, joined))
                } else {
                    joined.chunked(targetChars).forEach { piece ->
                        paragraphs.add(Triple(currentHeading, currentPage, piece))
                    }
                }
            }
        }

        val chunks = mutableListOf<Triple<String, String, String>>()
        var curParts = mutableListOf<String>()
        var curLen = 0
        var chunkHeading = bookTitle
        var chunkPage = ""

        fun flush() {
            if (curParts.isEmpty()) return
            val body = curParts.joinToString("\n\n").trim()
            if (body.isNotEmpty()) {
                chunks.add(Triple(chunkHeading, chunkPage, body))
            }
            val tail = if (body.length > overlapChars) body.takeLast(overlapChars).trim() else ""
            val cleanTail = if ('\n' in tail) tail.substringAfter('\n').trim() else tail
            curParts = if (cleanTail.length >= 40) mutableListOf(cleanTail) else mutableListOf()
            curLen = curParts.firstOrNull()?.length ?: 0
        }

        for ((heading, pageLabel, para) in paragraphs) {
            if (curParts.isEmpty() || curLen <= overlapChars) {
                chunkHeading = heading
                chunkPage = pageLabel
            } else if (pageLabel.isNotEmpty() && chunkPage.isEmpty()) {
                chunkPage = pageLabel
            }

            if (curLen + para.length + 2 > targetChars && curLen > overlapChars) {
                flush()
                chunkHeading = heading
                chunkPage = pageLabel
            }
            curParts.add(para)
            curLen += para.length + 2
        }
        if (curParts.isNotEmpty()) flush()

        return chunks
    }
}
