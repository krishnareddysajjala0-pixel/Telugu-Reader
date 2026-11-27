package com.thraitha.granthalu.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.thraitha.granthalu.MainActivity
import com.thraitha.granthalu.data.ApiClient
import com.thraitha.granthalu.model.BookChunk
import com.thraitha.granthalu.model.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

object PlaybackBus {
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    internal fun update(transform: (PlaybackState) -> PlaybackState) {
        _state.value = transform(_state.value)
    }
}

class ReadAloudService : Service(), TextToSpeech.OnInitListener {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingAction: (() -> Unit)? = null

    private var apiClient = ApiClient()
    private val loadedChunks = mutableMapOf<Int, BookChunk>()
    private var fetchJob: Job? = null

    private var isBookMode = false
    private var activeBookId: Int? = null
    private var activeBookTitle: String = ""
    private var activeTotalChunks: Int = 0
    private var currentChunkIdx: Int = 0
    private var speechRate: Float = 1.0f

    private var sentenceQueue: List<String> = emptyList()
    private var sentenceCursor: Int = 0

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale("te", "IN"))
            ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            if (!ttsReady) {
                // Fall back to default locale if te-IN voice pack needs download
                tts?.language = Locale.getDefault()
                ttsReady = true
                PlaybackBus.update {
                    it.copy(statusNote = "ఫోన్‌లో తెలుగు TTS వాయిస్ ప్యాక్ లేకపోతే Settings > TTS లో te-IN డౌన్‌లోడ్ చేయండి.")
                }
            }
            tts?.setSpeechRate(speechRate)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onError(utteranceId: String?) {
                    handleUtteranceFinished()
                }

                override fun onDone(utteranceId: String?) {
                    handleUtteranceFinished()
                }
            })
            pendingAction?.invoke()
            pendingAction = null
        } else {
            PlaybackBus.update {
                it.copy(isActive = false, isPlaying = false, statusNote = "Text-to-Speech ప్రారంభించలేకపోయాము.")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_NOT_STICKY

        when (action) {
            ACTION_SPEAK_REPLY -> {
                val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "AI సమాధానం"
                ensureForeground(title)
                runWhenTtsReady {
                    isBookMode = false
                    activeBookId = null
                    activeBookTitle = title
                    currentChunkIdx = 0
                    activeTotalChunks = 1
                    sentenceQueue = splitIntoSentences(text)
                    sentenceCursor = 0
                    PlaybackBus.update {
                        it.copy(
                            isActive = true,
                            isPlaying = true,
                            isBookMode = false,
                            bookId = null,
                            bookTitle = title,
                            currentChunkIndex = 0,
                            totalChunks = 1,
                            statusNote = ""
                        )
                    }
                    speakCurrentSentence()
                }
            }

            ACTION_PLAY_BOOK -> {
                val baseUrl = intent.getStringExtra(EXTRA_BASE_URL) ?: "http://10.0.2.2:8000"
                val bookId = intent.getIntExtra(EXTRA_BOOK_ID, -1)
                val bookTitle = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                val startChunk = intent.getIntExtra(EXTRA_START_CHUNK, 0)
                val totalChunks = intent.getIntExtra(EXTRA_TOTAL_CHUNKS, 0)
                val rate = intent.getFloatExtra(EXTRA_RATE, speechRate)
                if (bookId <= 0) return START_NOT_STICKY

                apiClient.baseUrl = baseUrl
                speechRate = rate
                ensureForeground(bookTitle)
                runWhenTtsReady {
                    tts?.setSpeechRate(speechRate)
                    isBookMode = true
                    if (activeBookId != bookId) {
                        loadedChunks.clear()
                    }
                    activeBookId = bookId
                    activeBookTitle = bookTitle
                    activeTotalChunks = totalChunks
                    currentChunkIdx = startChunk.coerceAtLeast(0)
                    PlaybackBus.update {
                        it.copy(
                            isActive = true,
                            isPlaying = true,
                            isBookMode = true,
                            bookId = bookId,
                            bookTitle = bookTitle,
                            currentChunkIndex = currentChunkIdx,
                            totalChunks = totalChunks,
                            speechRate = speechRate,
                            statusNote = ""
                        )
                    }
                    loadAndSpeakChunk(currentChunkIdx)
                }
            }

            ACTION_TOGGLE_PAUSE -> {
                val st = PlaybackBus.state.value
                if (!st.isActive) return START_NOT_STICKY
                if (st.isPlaying) {
                    tts?.stop()
                    PlaybackBus.update { it.copy(isPlaying = false) }
                    updateNotification(activeBookTitle, paused = true)
                } else {
                    PlaybackBus.update { it.copy(isPlaying = true) }
                    updateNotification(activeBookTitle, paused = false)
                    if (sentenceCursor < sentenceQueue.size) {
                        speakCurrentSentence()
                    } else if (isBookMode) {
                        loadAndSpeakChunk(currentChunkIdx)
                    }
                }
            }

            ACTION_NEXT_CHUNK -> {
                if (isBookMode && currentChunkIdx + 1 < activeTotalChunks) {
                    tts?.stop()
                    currentChunkIdx += 1
                    PlaybackBus.update { it.copy(isPlaying = true, currentChunkIndex = currentChunkIdx) }
                    loadAndSpeakChunk(currentChunkIdx)
                }
            }

            ACTION_PREV_CHUNK -> {
                if (isBookMode && currentChunkIdx > 0) {
                    tts?.stop()
                    currentChunkIdx -= 1
                    PlaybackBus.update { it.copy(isPlaying = true, currentChunkIndex = currentChunkIdx) }
                    loadAndSpeakChunk(currentChunkIdx)
                }
            }

            ACTION_SET_RATE -> {
                speechRate = intent.getFloatExtra(EXTRA_RATE, 1.0f).coerceIn(0.6f, 2.0f)
                tts?.setSpeechRate(speechRate)
                PlaybackBus.update { it.copy(speechRate = speechRate) }
                if (PlaybackBus.state.value.isPlaying && sentenceCursor < sentenceQueue.size) {
                    tts?.stop()
                    speakCurrentSentence()
                }
            }

            ACTION_STOP -> {
                stopPlayback()
            }
        }
        return START_NOT_STICKY
    }

    private fun runWhenTtsReady(block: () -> Unit) {
        if (ttsReady) {
            block()
        } else {
            pendingAction = block
        }
    }

    private fun loadAndSpeakChunk(chunkIndex: Int) {
        val bid = activeBookId ?: return
        val cached = loadedChunks[chunkIndex]
        if (cached != null) {
            PlaybackBus.update {
                it.copy(isPlaying = true, currentChunkIndex = chunkIndex, totalChunks = activeTotalChunks)
            }
            updateNotification("$activeBookTitle • భాగం ${chunkIndex + 1}", paused = false)
            sentenceQueue = splitIntoSentences(cached.content)
            sentenceCursor = 0
            speakCurrentSentence()
            prefetchIfNeeded(bid, chunkIndex)
            return
        }

        fetchJob?.cancel()
        fetchJob = serviceScope.launch {
            try {
                val (total, chunks) = apiClient.fetchBookChunks(bid, offset = chunkIndex, limit = 20)
                activeTotalChunks = total
                chunks.forEach { loadedChunks[it.chunkIndex] = it }
                val target = loadedChunks[chunkIndex]
                if (target == null) {
                    stopPlayback()
                } else {
                    PlaybackBus.update {
                        it.copy(
                            isPlaying = true,
                            currentChunkIndex = chunkIndex,
                            totalChunks = total
                        )
                    }
                    updateNotification("$activeBookTitle • భాగం ${chunkIndex + 1}", paused = false)
                    sentenceQueue = splitIntoSentences(target.content)
                    sentenceCursor = 0
                    speakCurrentSentence()
                }
            } catch (e: Exception) {
                PlaybackBus.update {
                    it.copy(isPlaying = false, statusNote = "ఆడియో లోడ్ కాలేదు: ${e.message}")
                }
            }
        }
    }

    private fun prefetchIfNeeded(bookId: Int, currentIdx: Int) {
        if (loadedChunks.containsKey(currentIdx + 3) || currentIdx + 3 >= activeTotalChunks) return
        serviceScope.launch {
            runCatching {
                val (total, chunks) = apiClient.fetchBookChunks(bookId, offset = currentIdx + 1, limit = 20)
                activeTotalChunks = total
                chunks.forEach { loadedChunks[it.chunkIndex] = it }
            }
        }
    }

    private fun speakCurrentSentence() {
        if (!PlaybackBus.state.value.isPlaying) return
        while (sentenceCursor < sentenceQueue.size && sentenceQueue[sentenceCursor].isBlank()) {
            sentenceCursor++
        }
        if (sentenceCursor >= sentenceQueue.size) {
            advanceAfterChunk()
            return
        }
        val sentence = sentenceQueue[sentenceCursor]
        tts?.speak(sentence, TextToSpeech.QUEUE_FLUSH, null, "utt_${currentChunkIdx}_$sentenceCursor")
    }

    private fun handleUtteranceFinished() {
        if (!PlaybackBus.state.value.isPlaying) return
        sentenceCursor++
        if (sentenceCursor < sentenceQueue.size) {
            speakCurrentSentence()
        } else {
            advanceAfterChunk()
        }
    }

    private fun advanceAfterChunk() {
        if (isBookMode && currentChunkIdx + 1 < activeTotalChunks) {
            currentChunkIdx++
            loadAndSpeakChunk(currentChunkIdx)
        } else {
            stopPlayback()
        }
    }

    private fun stopPlayback() {
        fetchJob?.cancel()
        tts?.stop()
        PlaybackBus.update {
            PlaybackState(speechRate = speechRate)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun splitIntoSentences(raw: String): List<String> {
        val clean = raw.replace(Regex("[*#_`]+"), " ").trim()
        if (clean.isEmpty()) return emptyList()
        val parts = clean.split(Regex("(?<=[.?!।\\n])\\s+"))
        val out = mutableListOf<String>()
        for (p in parts) {
            val s = p.trim()
            if (s.isEmpty()) continue
            if (s.length <= 1200) {
                out.add(s)
            } else {
                s.chunked(1000).forEach { out.add(it) }
            }
        }
        return out
    }

    private fun ensureForeground(title: String) {
        val notif = buildNotification(title, paused = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateNotification(title: String, paused: Boolean) {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.notify(NOTIF_ID, buildNotification(title, paused))
    }

    private fun buildNotification(title: String, paused: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ReadAloudService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, ReadAloudService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("త్రైత గ్రంథాలయ AI ఆడియో")
            .setContentText(title.ifBlank { "తెలుగు పఠనం" })
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .setOngoing(!paused)
            .addAction(
                if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (paused) "కొనసాగించు" else "పాజ్",
                pauseIntent
            )
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "ఆపు", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "తెలుగు పుస్తక ఆడియో పఠనం",
            NotificationManager.IMPORTANCE_LOW
        )
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        mgr.createNotificationChannel(channel)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "thraitha_tts_channel"
        private const val NOTIF_ID = 4101

        const val ACTION_SPEAK_REPLY = "com.thraitha.granthalu.SPEAK_REPLY"
        const val ACTION_PLAY_BOOK = "com.thraitha.granthalu.PLAY_BOOK"
        const val ACTION_TOGGLE_PAUSE = "com.thraitha.granthalu.TOGGLE_PAUSE"
        const val ACTION_NEXT_CHUNK = "com.thraitha.granthalu.NEXT_CHUNK"
        const val ACTION_PREV_CHUNK = "com.thraitha.granthalu.PREV_CHUNK"
        const val ACTION_SET_RATE = "com.thraitha.granthalu.SET_RATE"
        const val ACTION_STOP = "com.thraitha.granthalu.STOP"

        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_BASE_URL = "extra_base_url"
        const val EXTRA_BOOK_ID = "extra_book_id"
        const val EXTRA_START_CHUNK = "extra_start_chunk"
        const val EXTRA_TOTAL_CHUNKS = "extra_total_chunks"
        const val EXTRA_RATE = "extra_rate"

        fun speakReply(context: Context, text: String, title: String = "AI సమాధానం") {
            val i = Intent(context, ReadAloudService::class.java).apply {
                action = ACTION_SPEAK_REPLY
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_TITLE, title)
            }
            ContextCompat.startForegroundService(context, i)
        }

        fun playBook(
            context: Context,
            baseUrl: String,
            bookId: Int,
            bookTitle: String,
            startChunk: Int,
            totalChunks: Int,
            rate: Float = 1.0f
        ) {
            val i = Intent(context, ReadAloudService::class.java).apply {
                action = ACTION_PLAY_BOOK
                putExtra(EXTRA_BASE_URL, baseUrl)
                putExtra(EXTRA_BOOK_ID, bookId)
                putExtra(EXTRA_TITLE, bookTitle)
                putExtra(EXTRA_START_CHUNK, startChunk)
                putExtra(EXTRA_TOTAL_CHUNKS, totalChunks)
                putExtra(EXTRA_RATE, rate)
            }
            ContextCompat.startForegroundService(context, i)
        }

        fun sendControl(context: Context, action: String, rate: Float? = null) {
            val i = Intent(context, ReadAloudService::class.java).setAction(action)
            if (rate != null) i.putExtra(EXTRA_RATE, rate)
            context.startService(i)
        }
    }
}
