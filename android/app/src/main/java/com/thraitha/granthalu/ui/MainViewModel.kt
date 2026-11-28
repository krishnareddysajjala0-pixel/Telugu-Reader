package com.thraitha.granthalu.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.thraitha.granthalu.data.ApiClient
import com.thraitha.granthalu.data.AppSignatureHelper
import com.thraitha.granthalu.data.DocumentImporter
import com.thraitha.granthalu.data.GeminiDirectClient
import com.thraitha.granthalu.data.LocalLibraryDb
import com.thraitha.granthalu.model.AskResult
import com.thraitha.granthalu.model.BookChunk
import com.thraitha.granthalu.model.BookReference
import com.thraitha.granthalu.model.BookSummary
import com.thraitha.granthalu.model.ChatMessage
import com.thraitha.granthalu.model.HealthInfo
import com.thraitha.granthalu.model.PlaybackState
import com.thraitha.granthalu.model.TocEntry
import com.thraitha.granthalu.tts.PlaybackBus
import com.thraitha.granthalu.tts.ReadAloudService
import com.thraitha.granthalu.voice.TeluguVoiceRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab {
    ASK,
    LIBRARY,
    READER
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("thraitha_prefs", Context.MODE_PRIVATE)
    private val initialRunMode = prefs.getString("run_mode", "standalone") ?: "standalone"
    private val initialApiKey = prefs.getString("gemini_api_key", "") ?: ""
    private val initialUrl = prefs.getString("base_url", "http://10.0.2.2:8000") ?: "http://10.0.2.2:8000"
    private val initialVoiceEngine = prefs.getString("voice_engine", "server") ?: "server"
    private val initialGeminiVoice = prefs.getString("gemini_voice", "Kore") ?: "Kore"

    private val api = ApiClient(initialUrl)
    private val localDb = LocalLibraryDb(application)
    private val geminiDirect = GeminiDirectClient(application)

    val appPackageName: String = application.packageName
    val appSha1Display: String = AppSignatureHelper.getSha1Display(application)

    private val _runMode = MutableStateFlow(initialRunMode)
    val runMode: StateFlow<String> = _runMode.asStateFlow()

    private val _geminiApiKey = MutableStateFlow(initialApiKey)
    val geminiApiKey: StateFlow<String> = _geminiApiKey.asStateFlow()

    private val _baseUrl = MutableStateFlow(initialUrl)
    val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    private val _voiceEngine = MutableStateFlow(initialVoiceEngine)
    val voiceEngine: StateFlow<String> = _voiceEngine.asStateFlow()

    private val _geminiVoice = MutableStateFlow(initialGeminiVoice)
    val geminiVoice: StateFlow<String> = _geminiVoice.asStateFlow()

    private val _currentTab = MutableStateFlow(AppTab.ASK)
    val currentTab: StateFlow<AppTab> = _currentTab.asStateFlow()

    private val _health = MutableStateFlow<HealthInfo?>(null)
    val health: StateFlow<HealthInfo?> = _health.asStateFlow()

    private val _books = MutableStateFlow<List<BookSummary>>(emptyList())
    val books: StateFlow<List<BookSummary>> = _books.asStateFlow()

    private val _libraryQuery = MutableStateFlow("")
    val libraryQuery: StateFlow<String> = _libraryQuery.asStateFlow()

    private val _messages = MutableStateFlow(
        listOf(
            ChatMessage(
                id = 1L,
                isUser = false,
                text = "నమస్కారం! మీ 99 తెలుగు ఆధ్యాత్మిక గ్రంథాలపై ఏ ప్రశ్నైనా టెక్స్ట్ లేదా వాయిస్ ద్వారా అడగండి. సమాధానంతో పాటు ఏ పుస్తకంలో ఉందో రిఫరెన్సులు చూపిస్తాను. ఏదైనా పుస్తకం పేరు చెప్పి 'బిగ్గరగా చదువు' అంటే చదివి వినిపిస్తాను."
            )
        )
    )
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _questionInput = MutableStateFlow("")
    val questionInput: StateFlow<String> = _questionInput.asStateFlow()

    private val _isAsking = MutableStateFlow(false)
    val isAsking: StateFlow<Boolean> = _isAsking.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _autoSpeak = MutableStateFlow(true)
    val autoSpeak: StateFlow<Boolean> = _autoSpeak.asStateFlow()

    private val _isUploading = MutableStateFlow(false)
    val isUploading: StateFlow<Boolean> = _isUploading.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    // Reader state
    private val _activeBook = MutableStateFlow<BookSummary?>(null)
    val activeBook: StateFlow<BookSummary?> = _activeBook.asStateFlow()

    private val _readerChunks = MutableStateFlow<List<BookChunk>>(emptyList())
    val readerChunks: StateFlow<List<BookChunk>> = _readerChunks.asStateFlow()

    private val _readerToc = MutableStateFlow<List<TocEntry>>(emptyList())
    val readerToc: StateFlow<List<TocEntry>> = _readerToc.asStateFlow()

    private val _highlightedChunkIndex = MutableStateFlow<Int?>(null)
    val highlightedChunkIndex: StateFlow<Int?> = _highlightedChunkIndex.asStateFlow()

    private val _isLoadingReader = MutableStateFlow(false)
    val isLoadingReader: StateFlow<Boolean> = _isLoadingReader.asStateFlow()

    private val _readerFontSp = MutableStateFlow(18)
    val readerFontSp: StateFlow<Int> = _readerFontSp.asStateFlow()

    val playbackState: StateFlow<PlaybackState> = PlaybackBus.state

    private val voiceRecognizer = TeluguVoiceRecognizer(
        context = application,
        onPartialText = { partial -> _questionInput.value = partial },
        onFinalText = { finalTxt ->
            _questionInput.value = finalTxt
            sendQuestion(finalTxt)
        },
        onListeningChanged = { listening -> _isListening.value = listening },
        onErrorMessage = { msg -> _bannerMessage.value = msg }
    )

    init {
        refreshAll()
    }

    fun selectTab(tab: AppTab) {
        _currentTab.value = tab
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun updateQuestionInput(text: String) {
        _questionInput.value = text
    }

    fun toggleAutoSpeak() {
        _autoSpeak.value = !_autoSpeak.value
    }

    fun adjustFontSize(delta: Int) {
        _readerFontSp.value = (_readerFontSp.value + delta).coerceIn(14, 28)
    }

    fun saveSettings(
        newRunMode: String,
        newApiKey: String,
        newUrl: String,
        newVoiceEngine: String,
        newGeminiVoice: String
    ) {
        val cleanedKey = newApiKey.trim()
        val cleanedUrl = newUrl.trim().trimEnd('/')
        prefs.edit()
            .putString("run_mode", newRunMode)
            .putString("gemini_api_key", cleanedKey)
            .putString("base_url", cleanedUrl.ifBlank { _baseUrl.value })
            .putString("voice_engine", newVoiceEngine)
            .putString("gemini_voice", newGeminiVoice)
            .apply()

        _runMode.value = newRunMode
        _geminiApiKey.value = cleanedKey
        if (cleanedUrl.isNotBlank()) {
            _baseUrl.value = cleanedUrl
            api.baseUrl = cleanedUrl
        }
        _voiceEngine.value = newVoiceEngine
        _geminiVoice.value = newGeminiVoice
        refreshAll()
    }

    fun refreshAll() {
        viewModelScope.launch {
            try {
                val (h, list) = withContext(Dispatchers.IO) {
                    if (_runMode.value == "standalone") {
                        val hInfo = localDb.getHealth(
                            geminiConfigured = _geminiApiKey.value.isNotBlank(),
                            model = "gemini-3.6-flash"
                        )
                        hInfo to localDb.fetchBooks(_libraryQuery.value)
                    } else {
                        api.fetchHealth() to api.fetchBooks(_libraryQuery.value)
                    }
                }
                _health.value = h
                _books.value = list
                _bannerMessage.value = null
            } catch (e: Exception) {
                _bannerMessage.value = "లోడ్ చేయడంలో సమస్య: ${e.message}"
            }
        }
    }

    fun searchLibrary(query: String) {
        _libraryQuery.value = query
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    if (_runMode.value == "standalone") localDb.fetchBooks(query)
                    else api.fetchBooks(query)
                }
            }.onSuccess { list ->
                _books.value = list
            }.onFailure { e ->
                _bannerMessage.value = "పుస్తకాల జాబితా లోడ్ కాలేదు: ${e.message}"
            }
        }
    }

    fun startVoiceInput() {
        voiceRecognizer.startListening()
    }

    fun stopVoiceInput() {
        voiceRecognizer.stopListening()
    }

    private fun askStandalone(question: String): AskResult {
        val readMatch = localDb.detectReadBookIntent(question)
        if (readMatch != null) {
            val (bid, title) = readMatch
            return AskResult(
                answerTelugu = "సరే, '$title' గ్రంథాన్ని ఇప్పుడే తెరిచి బిగ్గరగా చదువుతున్నాను.",
                spokenReply = "$title పుస్తకాన్ని చదివి వినిపిస్తున్నాను.",
                intent = "read_book",
                readBookId = bid,
                readBookTitle = title,
                readStartChunk = 0,
                references = emptyList(),
                usedGemini = false
            )
        }

        val key = _geminiApiKey.value.trim()
        val baseTerms = localDb.cleanTerms(question)
        val extraTerms = if (key.isNotEmpty()) geminiDirect.expandSearchTerms(question, key) else emptyList()
        val allTerms = (baseTerms + extraTerms).distinct()

        val retrieved = localDb.searchDiverseChunks(allTerms, topK = 12, maxPerBook = 2)
        if (retrieved.isEmpty()) {
            return AskResult(
                answerTelugu = "క్షమించండి, ఈ ప్రశ్నకు సంబంధించిన సమాచారం ప్రస్తుత గ్రంథాలలో కనుగొనబడలేదు. దయచేసి వేరే తెలుగు పదాలతో ప్రయత్నించండి.",
                spokenReply = "ఈ ప్రశ్నకు సంబంధించిన సమాచారం ప్రస్తుత గ్రంథాలలో దొరకలేదు.",
                intent = "qa",
                readBookId = null,
                readBookTitle = null,
                readStartChunk = 0,
                references = emptyList(),
                usedGemini = false
            )
        }

        if (key.isEmpty()) {
            val refs = retrieved.take(8).map {
                BookReference(
                    bookId = it.bookId,
                    bookNumber = it.bookNumber,
                    bookTitle = it.bookTitle,
                    chunkIndex = it.chunkIndex,
                    heading = it.heading,
                    pageLabel = it.pageLabel,
                    excerpt = GeminiDirectClient.makeExcerpt(it.content)
                )
            }
            val names = refs.map { it.bookTitle }.distinct().take(4).joinToString(", ")
            return AskResult(
                answerTelugu = "ఈ అంశానికి సంబంధించి ${refs.size} రిఫరెన్సులు ($names మొదలైనవి) ఫోన్‌లోనే దొరికాయి. పూర్తి Gemini AI విశ్లేషణ కోసం పై-కుడి ⚙ సెట్టింగ్‌లలో మీ Gemini API Key ఇవ్వండి.",
                spokenReply = "ఈ అంశానికి సంబంధించి ${refs.size} పుస్తక రిఫరెన్సులు దొరికాయి. మొదటిది ${refs.first().bookTitle} గ్రంథంలో ఉంది.",
                intent = "qa",
                readBookId = null,
                readBookTitle = null,
                readStartChunk = 0,
                references = refs,
                usedGemini = false
            )
        }

        return try {
            geminiDirect.answerGroundedQuestion(question, retrieved, key)
        } catch (e: Exception) {
            val refs = retrieved.take(6).map {
                BookReference(
                    bookId = it.bookId,
                    bookNumber = it.bookNumber,
                    bookTitle = it.bookTitle,
                    chunkIndex = it.chunkIndex,
                    heading = it.heading,
                    pageLabel = it.pageLabel,
                    excerpt = GeminiDirectClient.makeExcerpt(it.content)
                )
            }
            AskResult(
                answerTelugu = "Gemini AI కాల్ విఫలమైంది (${e.message}). కానీ ఈ క్రింది గ్రంథ భాగాలలో సంబంధిత సమాచారం ఉంది:",
                spokenReply = "AI లో తాత్కాలిక సమస్య వల్ల సరిపోయే పుస్తక రిఫరెన్సులను చూపిస్తున్నాను.",
                intent = "qa",
                readBookId = null,
                readBookTitle = null,
                readStartChunk = 0,
                references = refs,
                usedGemini = false
            )
        }
    }

    fun sendQuestion(rawQuestion: String = _questionInput.value) {
        val q = rawQuestion.trim()
        if (q.isEmpty() || _isAsking.value) return

        _questionInput.value = ""
        val userMsg = ChatMessage(id = System.currentTimeMillis(), isUser = true, text = q)
        _messages.value = _messages.value + userMsg
        _isAsking.value = true

        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    if (_runMode.value == "standalone") askStandalone(q)
                    else api.askQuestion(q)
                }
                val aiMsg = ChatMessage(
                    id = System.currentTimeMillis() + 1,
                    isUser = false,
                    text = res.answerTelugu,
                    spokenReply = res.spokenReply,
                    references = res.references,
                    usedGemini = res.usedGemini
                )
                _messages.value = _messages.value + aiMsg

                if (res.intent == "read_book" && res.readBookId != null) {
                    openBookAndPlay(res.readBookId, res.readStartChunk, autoPlay = true)
                } else if (_autoSpeak.value && res.spokenReply.isNotBlank()) {
                    ReadAloudService.speakReply(
                        context = getApplication(),
                        runMode = _runMode.value,
                        apiKey = _geminiApiKey.value,
                        baseUrl = _baseUrl.value,
                        text = res.spokenReply,
                        voiceEngine = _voiceEngine.value,
                        voiceName = _geminiVoice.value
                    )
                }
            } catch (e: Exception) {
                _messages.value = _messages.value + ChatMessage(
                    id = System.currentTimeMillis() + 1,
                    isUser = false,
                    text = "సమాధానం పొందడంలో సమస్య వచ్చింది: ${e.message}"
                )
            } finally {
                _isAsking.value = false
            }
        }
    }

    fun speakMessage(msg: ChatMessage) {
        val toSpeak = msg.spokenReply.ifBlank { msg.text }
        if (toSpeak.isNotBlank()) {
            ReadAloudService.speakReply(
                context = getApplication(),
                runMode = _runMode.value,
                apiKey = _geminiApiKey.value,
                baseUrl = _baseUrl.value,
                text = toSpeak,
                voiceEngine = _voiceEngine.value,
                voiceName = _geminiVoice.value
            )
        }
    }

    fun openReference(ref: BookReference) {
        openBookAndPlay(ref.bookId, ref.chunkIndex, autoPlay = false)
    }

    fun openBook(book: BookSummary, startChunk: Int = 0, autoPlay: Boolean = false) {
        openBookAndPlay(book.id, startChunk, autoPlay)
    }

    private fun openBookAndPlay(bookId: Int, targetChunk: Int, autoPlay: Boolean) {
        _currentTab.value = AppTab.READER
        _highlightedChunkIndex.value = targetChunk
        _isLoadingReader.value = true

        viewModelScope.launch {
            try {
                val book = _books.value.find { it.id == bookId } ?: withContext(Dispatchers.IO) {
                    val list = if (_runMode.value == "standalone") localDb.fetchBooks() else api.fetchBooks()
                    list.find { it.id == bookId }
                }
                if (book == null) {
                    _bannerMessage.value = "పుస్తకం వివరాలు దొరకలేదు."
                    _isLoadingReader.value = false
                    return@launch
                }
                _activeBook.value = book

                val startOffset = (targetChunk - 2).coerceAtLeast(0)
                val (toc, chunkPair) = withContext(Dispatchers.IO) {
                    if (_runMode.value == "standalone") {
                        localDb.fetchToc(bookId) to localDb.fetchBookChunks(bookId, offset = startOffset, limit = 30)
                    } else {
                        api.fetchToc(bookId) to api.fetchBookChunks(bookId, offset = startOffset, limit = 30)
                    }
                }
                _readerToc.value = toc
                _readerChunks.value = chunkPair.second

                if (autoPlay) {
                    ReadAloudService.playBook(
                        context = getApplication(),
                        runMode = _runMode.value,
                        apiKey = _geminiApiKey.value,
                        baseUrl = _baseUrl.value,
                        bookId = book.id,
                        bookTitle = book.titleTe,
                        startChunk = targetChunk,
                        totalChunks = chunkPair.first,
                        rate = playbackState.value.speechRate,
                        voiceEngine = _voiceEngine.value,
                        voiceName = _geminiVoice.value
                    )
                }
            } catch (e: Exception) {
                _bannerMessage.value = "పుస్తకం లోడ్ కాలేదు: ${e.message}"
            } finally {
                _isLoadingReader.value = false
            }
        }
    }

    fun loadMoreChunksAfter() {
        val book = _activeBook.value ?: return
        val current = _readerChunks.value
        val nextOffset = (current.lastOrNull()?.chunkIndex ?: -1) + 1
        if (nextOffset >= book.totalChunks || _isLoadingReader.value) return

        _isLoadingReader.value = true
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    if (_runMode.value == "standalone") {
                        localDb.fetchBookChunks(book.id, offset = nextOffset, limit = 30)
                    } else {
                        api.fetchBookChunks(book.id, offset = nextOffset, limit = 30)
                    }
                }
            }.onSuccess { (_, more) ->
                if (more.isNotEmpty()) {
                    _readerChunks.value = (current + more).distinctBy { it.chunkIndex }
                }
            }.onFailure { e ->
                _bannerMessage.value = "మరిన్ని పేజీలు లోడ్ కాలేదు: ${e.message}"
            }
            _isLoadingReader.value = false
        }
    }

    fun loadChunksFrom(startChunk: Int) {
        val book = _activeBook.value ?: return
        openBookAndPlay(book.id, startChunk, autoPlay = false)
    }

    fun playFromChunk(chunkIndex: Int) {
        val book = _activeBook.value ?: return
        ReadAloudService.playBook(
            context = getApplication(),
            runMode = _runMode.value,
            apiKey = _geminiApiKey.value,
            baseUrl = _baseUrl.value,
            bookId = book.id,
            bookTitle = book.titleTe,
            startChunk = chunkIndex,
            totalChunks = book.totalChunks,
            rate = playbackState.value.speechRate,
            voiceEngine = _voiceEngine.value,
            voiceName = _geminiVoice.value
        )
    }

    fun togglePlayPause() = ReadAloudService.sendControl(getApplication(), ReadAloudService.ACTION_TOGGLE_PAUSE)
    fun nextAudioChunk() = ReadAloudService.sendControl(getApplication(), ReadAloudService.ACTION_NEXT_CHUNK)
    fun prevAudioChunk() = ReadAloudService.sendControl(getApplication(), ReadAloudService.ACTION_PREV_CHUNK)
    fun stopAudio() = ReadAloudService.sendControl(getApplication(), ReadAloudService.ACTION_STOP)
    fun setSpeechRate(rate: Float) =
        ReadAloudService.sendControl(getApplication(), ReadAloudService.ACTION_SET_RATE, rate = rate)

    fun uploadBookUri(uri: Uri) {
        if (_isUploading.value) return
        _isUploading.value = true
        _bannerMessage.value = "పుస్తకం అప్‌లోడ్ మరియు ప్రాసెసింగ్ జరుగుతోంది..."

        viewModelScope.launch {
            try {
                val cr = getApplication<Application>().contentResolver
                val filename = resolveFileName(uri)
                val mime = cr.getType(uri) ?: if (filename.endsWith(".pdf", true)) "application/pdf" else "text/plain"
                val (bookId, title) = withContext(Dispatchers.IO) {
                    if (_runMode.value == "standalone") {
                        DocumentImporter.importBookToLocalDb(
                            context = getApplication(),
                            uri = uri,
                            filename = filename,
                            mimeType = mime,
                            db = localDb,
                            gemini = geminiDirect,
                            apiKey = _geminiApiKey.value
                        )
                    } else {
                        val bytes = cr.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw IllegalStateException("ఫైల్ చదవలేకపోయాము")
                        api.uploadBook(filename, bytes, mime)
                    }
                }
                _bannerMessage.value = "'$title' విజయవంతంగా ఇండెక్స్ చేయబడింది!"
                refreshAll()
                openBookAndPlay(bookId, 0, autoPlay = false)
            } catch (e: Exception) {
                _bannerMessage.value = "అప్‌లోడ్ విఫలమైంది: ${e.message}"
            } finally {
                _isUploading.value = false
            }
        }
    }

    private fun resolveFileName(uri: Uri): String {
        val cr = getApplication<Application>().contentResolver
        cr.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment ?: "book.pdf"
    }

    override fun onCleared() {
        voiceRecognizer.stopListening()
        super.onCleared()
    }
}
