package com.thraitha.granthalu.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.thraitha.granthalu.model.BookChunk
import com.thraitha.granthalu.model.BookSummary
import com.thraitha.granthalu.model.HealthInfo
import com.thraitha.granthalu.model.TocEntry
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream

data class LocalRetrievedChunk(
    val chunkId: Int,
    val bookId: Int,
    val bookNumber: Int?,
    val bookTitle: String,
    val chunkIndex: Int,
    val heading: String,
    val pageLabel: String,
    val content: String,
    val score: Double
)

class LocalLibraryDb(private val context: Context) {

    private val lock = Any()
    private var db: SQLiteDatabase? = null

    private val stopwords = setOf(
        "ఏమిటి", "ఎవరు", "ఎక్కడ", "ఎప్పుడు", "ఎందుకు", "ఎలా", "గురించి", "అంటే",
        "చెప్పు", "చెప్పండి", "తెలుపు", "తెలపండి", "ఉంది", "ఉన్నాయి", "ఉన్నవి", "వివరించు",
        "వివరించండి", "పుస్తకం", "పుస్తకము", "గ్రంథం", "గ్రంథము", "బిగ్గరగా", "చదువు", "వినిపించు",
        "what", "who", "where", "when", "why", "how", "is", "are", "the", "a", "an",
        "in", "of", "to", "for", "and", "or", "about", "tell", "me", "explain",
        "book", "books", "read", "aloud", "loudly", "please", "meaning"
    )

    private val readTriggers = listOf(
        "చదువు", "చదివి", "వినిపించు", "బిగ్గరగా", "ఆడియో",
        "read aloud", "read loudly", "read the book", "read this book", "play book"
    )

    fun ensureReady(): SQLiteDatabase {
        synchronized(lock) {
            db?.takeIf { it.isOpen }?.let { return it }

            val dbFile = context.getDatabasePath("granthalu_standalone.db")
            dbFile.parentFile?.mkdirs()

            val prefs = context.getSharedPreferences("thraitha_prefs", Context.MODE_PRIVATE)
            val unpacked = prefs.getBoolean("db_unpacked_v1", false) && dbFile.exists() && dbFile.length() > 1_000_000L

            if (!unpacked) {
                val tmpFile = File(dbFile.parentFile, "granthalu_tmp.db")
                context.assets.open("granthalu.db.gz").use { rawIn ->
                    GZIPInputStream(rawIn).use { gzIn ->
                        FileOutputStream(tmpFile).use { out ->
                            gzIn.copyTo(out, bufferSize = 64 * 1024)
                        }
                    }
                }
                if (dbFile.exists()) dbFile.delete()
                tmpFile.renameTo(dbFile)
                prefs.edit().putBoolean("db_unpacked_v1", true).apply()
            }

            val opened = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
            ensureFts4Index(opened)
            db = opened
            return opened
        }
    }

    private fun ensureFts4Index(database: SQLiteDatabase) {
        val exists = database.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='chunks_fts4'",
            null
        ).use { it.moveToFirst() }
        if (exists) return

        runCatching {
            database.beginTransaction()
            try {
                database.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS chunks_fts4 USING fts4(content, heading, book_title)"
                )
                database.execSQL(
                    """
                    INSERT INTO chunks_fts4(docid, content, heading, book_title)
                    SELECT c.id, c.content, c.heading, b.title_te
                    FROM chunks c JOIN books b ON b.id = c.book_id
                    """.trimIndent()
                )
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
        }
    }

    fun getHealth(geminiConfigured: Boolean, model: String): HealthInfo {
        val d = ensureReady()
        val booksCnt = d.rawQuery("SELECT COUNT(*) FROM books", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        val chunksCnt = d.rawQuery("SELECT COUNT(*) FROM chunks", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        return HealthInfo(
            status = "standalone",
            booksCount = booksCnt,
            chunksCount = chunksCnt,
            embeddingsCount = chunksCnt,
            geminiConfigured = geminiConfigured,
            model = model
        )
    }

    fun fetchBooks(query: String = ""): List<BookSummary> {
        val d = ensureReady()
        val q = query.trim()
        val cursor = if (q.isNotEmpty()) {
            val like = "%$q%"
            d.rawQuery(
                """
                SELECT id, book_number, title_te, filename, total_chunks, total_chars, source_type
                FROM books
                WHERE title_te LIKE ? OR filename LIKE ?
                ORDER BY COALESCE(book_number, 999999), id
                """.trimIndent(),
                arrayOf(like, like)
            )
        } else {
            d.rawQuery(
                """
                SELECT id, book_number, title_te, filename, total_chunks, total_chars, source_type
                FROM books
                ORDER BY COALESCE(book_number, 999999), id
                """.trimIndent(),
                null
            )
        }

        val out = mutableListOf<BookSummary>()
        cursor.use { c ->
            while (c.moveToNext()) {
                out.add(
                    BookSummary(
                        id = c.getInt(0),
                        bookNumber = if (c.isNull(1)) null else c.getInt(1),
                        titleTe = c.getString(2),
                        filename = c.getString(3),
                        totalChunks = c.getInt(4),
                        totalChars = c.getInt(5),
                        sourceType = c.getString(6)
                    )
                )
            }
        }
        return out
    }

    fun fetchToc(bookId: Int): List<TocEntry> {
        val d = ensureReady()
        val out = mutableListOf<TocEntry>()
        d.rawQuery(
            """
            SELECT MIN(chunk_index) AS start_chunk, heading, page_label
            FROM chunks
            WHERE book_id = ?
            GROUP BY heading
            ORDER BY start_chunk
            """.trimIndent(),
            arrayOf(bookId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    TocEntry(
                        startChunk = c.getInt(0),
                        heading = c.getString(1).orEmpty(),
                        pageLabel = c.getString(2).orEmpty()
                    )
                )
            }
        }
        return out
    }

    fun fetchBookChunks(bookId: Int, offset: Int, limit: Int = 30): Pair<Int, List<BookChunk>> {
        val d = ensureReady()
        val total = d.rawQuery(
            "SELECT total_chunks FROM books WHERE id = ?",
            arrayOf(bookId.toString())
        ).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

        val out = mutableListOf<BookChunk>()
        d.rawQuery(
            """
            SELECT id, book_id, chunk_index, heading, page_label, content
            FROM chunks
            WHERE book_id = ? AND chunk_index >= ?
            ORDER BY chunk_index
            LIMIT ?
            """.trimIndent(),
            arrayOf(bookId.toString(), offset.toString(), limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    BookChunk(
                        id = c.getInt(0),
                        bookId = c.getInt(1),
                        chunkIndex = c.getInt(2),
                        heading = c.getString(3).orEmpty(),
                        pageLabel = c.getString(4).orEmpty(),
                        content = c.getString(5)
                    )
                )
            }
        }
        return total to out
    }

    fun cleanTerms(query: String): List<String> {
        val regex = Regex("[\\u0c00-\\u0c7fa-zA-Z0-9]+")
        val seen = linkedSetOf<String>()
        for (m in regex.findAll(query)) {
            val tok = m.value
            if (tok.length >= 2 && tok.lowercase() !in stopwords) {
                seen.add(tok)
                if (seen.size >= 10) break
            }
        }
        return seen.toList()
    }

    fun detectReadBookIntent(question: String): Pair<Int, String>? {
        val qLow = question.lowercase()
        if (readTriggers.none { it in qLow }) return null

        val qTerms = cleanTerms(question).toSet()
        if (qTerms.isEmpty()) return null

        val books = fetchBooks()
        var bestScore = 0.0
        var bestBook: Pair<Int, String>? = null
        for (b in books) {
            if (b.titleTe.length >= 3 && b.titleTe.lowercase() in qLow) {
                return b.id to b.titleTe
            }
            val bTerms = cleanTerms("${b.titleTe} ${b.filename}").toSet()
            if (bTerms.isEmpty()) continue
            val overlap = qTerms.intersect(bTerms).size
            if (overlap > 0) {
                val score = overlap.toDouble() / bTerms.size.coerceAtLeast(1)
                if (score > bestScore) {
                    bestScore = score
                    bestBook = b.id to b.titleTe
                }
            }
        }
        return if (bestBook != null && bestScore >= 0.4) bestBook else null
    }

    fun searchDiverseChunks(
        terms: List<String>,
        topK: Int = 12,
        maxPerBook: Int = 2
    ): List<LocalRetrievedChunk> {
        if (terms.isEmpty()) return emptyList()
        val d = ensureReady()

        val candidatesById = linkedMapOf<Int, LocalRetrievedChunk>()

        // 1. Fast FTS4 prefix query when available
        val ftsAvailable = d.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='chunks_fts4'",
            null
        ).use { it.moveToFirst() }

        if (ftsAvailable) {
            val ftsTerms = terms.filter { it.length >= 2 }.take(8)
            if (ftsTerms.isNotEmpty()) {
                val expr = ftsTerms.joinToString(" OR ") { t ->
                    val safe = t.replace("\"", "")
                    "$safe*"
                }
                runCatching {
                    d.rawQuery(
                        """
                        SELECT c.id, b.id, b.book_number, b.title_te, c.chunk_index, c.heading, c.page_label, c.content
                        FROM chunks_fts4
                        JOIN chunks c ON c.id = chunks_fts4.docid
                        JOIN books b ON b.id = c.book_id
                        WHERE chunks_fts4 MATCH ?
                        LIMIT 90
                        """.trimIndent(),
                        arrayOf(expr)
                    ).use { c ->
                        while (c.moveToNext()) {
                            val item = readRetrievedRow(c, terms, baseBonus = 1.0)
                            candidatesById[item.chunkId] = item
                        }
                    }
                }
            }
        }

        // 2. Substring LIKE search catches inflected Telugu compound words reliably
        if (candidatesById.size < 40) {
            val subTerms = terms.take(5)
            val where = subTerms.joinToString(" OR ") { "c.content LIKE ? OR b.title_te LIKE ?" }
            val args = mutableListOf<String>()
            for (t in subTerms) {
                args.add("%$t%")
                args.add("%$t%")
            }
            d.rawQuery(
                """
                SELECT c.id, b.id, b.book_number, b.title_te, c.chunk_index, c.heading, c.page_label, c.content
                FROM chunks c
                JOIN books b ON b.id = c.book_id
                WHERE $where
                LIMIT 80
                """.trimIndent(),
                args.toTypedArray()
            ).use { c ->
                while (c.moveToNext()) {
                    val cid = c.getInt(0)
                    if (!candidatesById.containsKey(cid)) {
                        candidatesById[cid] = readRetrievedRow(c, terms, baseBonus = 0.5)
                    }
                }
            }
        }

        val sorted = candidatesById.values.sortedByDescending { it.score }
        val selected = mutableListOf<LocalRetrievedChunk>()
        val perBook = mutableMapOf<Int, Int>()
        for (item in sorted) {
            val cnt = perBook[item.bookId] ?: 0
            if (cnt >= maxPerBook) continue
            perBook[item.bookId] = cnt + 1
            selected.add(item)
            if (selected.size >= topK) break
        }
        return selected
    }

    private fun readRetrievedRow(
        c: android.database.Cursor,
        terms: List<String>,
        baseBonus: Double
    ): LocalRetrievedChunk {
        val title = c.getString(3)
        val heading = c.getString(5).orEmpty()
        val content = c.getString(7)
        val hay = "$title $heading $content".lowercase()
        var score = baseBonus
        for (t in terms) {
            val tl = t.lowercase()
            if (tl in hay) {
                score += if (tl in title.lowercase() || tl in heading.lowercase()) 3.0 else 2.0
            }
        }
        return LocalRetrievedChunk(
            chunkId = c.getInt(0),
            bookId = c.getInt(1),
            bookNumber = if (c.isNull(2)) null else c.getInt(2),
            bookTitle = title,
            chunkIndex = c.getInt(4),
            heading = heading,
            pageLabel = c.getString(6).orEmpty(),
            content = content,
            score = score
        )
    }

    fun insertNewBook(
        bookNumber: Int?,
        titleTe: String,
        filename: String,
        sourceType: String,
        chunks: List<Triple<String, String, String>>, // (heading, pageLabel, content)
        totalChars: Int
    ): Int {
        val d = ensureReady()
        d.beginTransaction()
        try {
            val existingId = d.rawQuery(
                "SELECT id FROM books WHERE filename = ?",
                arrayOf(filename)
            ).use { if (it.moveToFirst()) it.getInt(0) else null }

            val ftsExists = d.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='chunks_fts4'",
                null
            ).use { it.moveToFirst() }

            val bookId: Int
            if (existingId != null) {
                bookId = existingId
                if (ftsExists) {
                    d.execSQL(
                        "DELETE FROM chunks_fts4 WHERE docid IN (SELECT id FROM chunks WHERE book_id = ?)",
                        arrayOf(bookId)
                    )
                }
                d.delete("chunks", "book_id = ?", arrayOf(bookId.toString()))
                val bv = ContentValues().apply {
                    put("book_number", bookNumber)
                    put("title_te", titleTe)
                    put("total_chunks", chunks.size)
                    put("total_chars", totalChars)
                    put("source_type", sourceType)
                }
                d.update("books", bv, "id = ?", arrayOf(bookId.toString()))
            } else {
                val bv = ContentValues().apply {
                    put("book_number", bookNumber)
                    put("title_te", titleTe)
                    put("filename", filename)
                    put("total_chunks", chunks.size)
                    put("total_chars", totalChars)
                    put("source_type", sourceType)
                }
                bookId = d.insertOrThrow("books", null, bv).toInt()
            }

            chunks.forEachIndexed { idx, (heading, pageLabel, content) ->
                val cv = ContentValues().apply {
                    put("book_id", bookId)
                    put("chunk_index", idx)
                    put("heading", heading)
                    put("page_label", pageLabel)
                    put("content", content)
                }
                val chunkId = d.insertOrThrow("chunks", null, cv)
                if (ftsExists) {
                    val fv = ContentValues().apply {
                        put("docid", chunkId)
                        put("content", content)
                        put("heading", heading)
                        put("book_title", titleTe)
                    }
                    d.insert("chunks_fts4", null, fv)
                }
            }

            d.setTransactionSuccessful()
            return bookId
        } finally {
            d.endTransaction()
        }
    }
}
