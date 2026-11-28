package com.thraitha.granthalu.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.thraitha.granthalu.data.ApiClient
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
    private val initialUrl = prefs.getString("base_url", "http://10.0.2.2:8000") ?: "http://10.0.2.2:8000"
    private val initialVoiceEngine = prefs.getString("voice_engine", "server") ?: "server"
    private val initialGeminiVoice = prefs.getString("gemini_voice", "Kore") ?: "Kore"
    private val api = ApiClient(initialUrl)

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

    fun saveSettings(newUrl: String, newVoiceEngine: String, newGeminiVoice: String) {
        val cleaned = newUrl.trim().trimEnd('/')
        if (cleaned.isNotBlank()) {
            prefs.edit().putString("base_url", cleaned).apply()
            _baseUrl.value = cleaned
            api.baseUrl = cleaned
        }
        prefs.edit()
            .putString("voice_engine", newVoiceEngine)
            .putString("gemini_voice", newGeminiVoice)
            .apply()
        _voiceEngine.value = newVoiceEngine
        _geminiVoice.value = newGeminiVoice
        refreshAll()
    }

    fun refreshAll() {
        viewModelScope.launch {
            try {
                val (h, list) = withContext(Dispatchers.IO) {
                    api.fetchHealth() to api.fetchBooks(_libraryQuery.value)
                }
                _health.value = h
                _books.value = list
                _bannerMessage.value = null
            } catch (e: Exception) {
                _bannerMessage.value = "సర్వర్‌కు కనెక్ట్ కాలేదు (${_baseUrl.value}): ${e.message}"
            }
        }
    }

    fun searchLibrary(query: String) {
        _libraryQuery.value = query
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { api.fetchBooks(query) }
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

    fun sendQuestion(rawQuestion: String = _questionInput.value) {
        val q = rawQuestion.trim()
        if (q.isEmpty() || _isAsking.value) return

        _questionInput.value = ""
        val userMsg = ChatMessage(id = System.currentTimeMillis(), isUser = true, text = q)
        _messages.value = _messages.value + userMsg
        _isAsking.value = true

        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) { api.askQuestion(q) }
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
                    api.fetchBooks().find { it.id == bookId }
                }
                if (book == null) {
                    _bannerMessage.value = "పుస్తకం వివరాలు దొరకలేదు."
                    _isLoadingReader.value = false
                    return@launch
                }
                _activeBook.value = book

                val startOffset = (targetChunk - 2).coerceAtLeast(0)
                val (toc, chunkPair) = withContext(Dispatchers.IO) {
                    api.fetchToc(bookId) to api.fetchBookChunks(bookId, offset = startOffset, limit = 30)
                }
                _readerToc.value = toc
                _readerChunks.value = chunkPair.second

                if (autoPlay) {
                    ReadAloudService.playBook(
                        context = getApplication(),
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
                withContext(Dispatchers.IO) { api.fetchBookChunks(book.id, offset = nextOffset, limit = 30) }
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
                val bytes = withContext(Dispatchers.IO) {
                    cr.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("ఫైల్ చదవలేకపోయాము")
                }
                val (bookId, title) = withContext(Dispatchers.IO) {
                    api.uploadBook(filename, bytes, mime)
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
