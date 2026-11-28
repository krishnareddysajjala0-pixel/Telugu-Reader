package com.thraitha.granthalu.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thraitha.granthalu.model.BookChunk
import com.thraitha.granthalu.model.BookReference
import com.thraitha.granthalu.model.BookSummary
import com.thraitha.granthalu.model.ChatMessage
import com.thraitha.granthalu.model.PlaybackState
import com.thraitha.granthalu.model.TocEntry

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    vm: MainViewModel,
    onRequestAudioAndStartVoice: () -> Unit,
    onPickUploadFile: () -> Unit
) {
    val tab by vm.currentTab.collectAsState()
    val health by vm.health.collectAsState()
    val banner by vm.bannerMessage.collectAsState()
    val playback by vm.playbackState.collectAsState()
    val runMode by vm.runMode.collectAsState()
    val apiKey by vm.geminiApiKey.collectAsState()
    val baseUrl by vm.baseUrl.collectAsState()
    val voiceEngine by vm.voiceEngine.collectAsState()
    val geminiVoice by vm.geminiVoice.collectAsState()

    var showSettings by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "త్రైత గ్రంథాలయ AI",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        val subtitle = health?.let {
                            val modeLabel = if (runMode == "standalone") "ఫోన్ Standalone" else "సర్వర్"
                            "${it.booksCount} గ్రంథాలు ($modeLabel) • " +
                                if (it.geminiConfigured) "Gemini AI సిద్ధం" else "ఆఫ్‌లైన్ శోధన"
                        } ?: "గ్రంథాలయం లోడ్ అవుతోంది..."
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary
                ),
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = "సెట్టింగ్‌లు")
                    }
                }
            )
        },
        bottomBar = {
            Column {
                if (playback.isActive) {
                    StickyAudioBar(
                        state = playback,
                        onTogglePause = { vm.togglePlayPause() },
                        onPrev = { vm.prevAudioChunk() },
                        onNext = { vm.nextAudioChunk() },
                        onStop = { vm.stopAudio() },
                        onRateChange = { vm.setSpeechRate(it) }
                    )
                }
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == AppTab.ASK,
                        onClick = { vm.selectTab(AppTab.ASK) },
                        icon = { Icon(Icons.Filled.AutoAwesome, contentDescription = null) },
                        label = { Text("ప్రశ్నలు (AI)") }
                    )
                    NavigationBarItem(
                        selected = tab == AppTab.LIBRARY,
                        onClick = { vm.selectTab(AppTab.LIBRARY) },
                        icon = { Icon(Icons.Filled.LibraryBooks, contentDescription = null) },
                        label = { Text("గ్రంథాలు") }
                    )
                    NavigationBarItem(
                        selected = tab == AppTab.READER,
                        onClick = { vm.selectTab(AppTab.READER) },
                        icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) },
                        label = { Text("పఠనం") }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (banner != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = banner.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { vm.clearBanner() }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "మూసివేయి", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            when (tab) {
                AppTab.ASK -> AskTab(
                    vm = vm,
                    onVoiceClick = {
                        if (vm.isListening.value) vm.stopVoiceInput() else onRequestAudioAndStartVoice()
                    }
                )
                AppTab.LIBRARY -> LibraryTab(
                    vm = vm,
                    onUploadClick = onPickUploadFile
                )
                AppTab.READER -> ReaderTab(vm = vm)
            }
        }
    }

    if (showSettings) {
        ServerSettingsDialog(
            currentRunMode = runMode,
            currentApiKey = apiKey,
            currentUrl = baseUrl,
            currentVoiceEngine = voiceEngine,
            currentGeminiVoice = geminiVoice,
            appPackageName = vm.appPackageName,
            appSha1 = vm.appSha1Display,
            onDismiss = { showSettings = false },
            onSave = { mode, key, url, engine, voice ->
                vm.saveSettings(mode, key, url, engine, voice)
                showSettings = false
            }
        )
    }
}

@Composable
private fun AskTab(
    vm: MainViewModel,
    onVoiceClick: () -> Unit
) {
    val messages by vm.messages.collectAsState()
    val input by vm.questionInput.collectAsState()
    val isAsking by vm.isAsking.collectAsState()
    val isListening by vm.isListening.collectAsState()
    val autoSpeak by vm.autoSpeak.collectAsState()
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val sampleQuestions = listOf(
        "జీవాత్మ, ఆత్మ, పరమాత్మ తేడా ఏమిటి?",
        "కర్మ సిద్ధాంతము గురించి భగవద్గీత ఏమి చెబుతోంది?",
        "ప్రబోధ పుస్తకం బిగ్గరగా చదివి వినిపించు"
    )

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "సమాధానం వాయిస్‌లో వినిపించు",
                style = MaterialTheme.typography.labelMedium
            )
            Switch(checked = autoSpeak, onCheckedChange = { vm.toggleAutoSpeak() })
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.size <= 1) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        sampleQuestions.forEach { sample ->
                            AssistChip(
                                onClick = { vm.sendQuestion(sample) },
                                label = { Text(sample, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                ChatBubble(
                    msg = msg,
                    onSpeak = { vm.speakMessage(msg) },
                    onReferenceClick = { vm.openReference(it) }
                )
            }

            if (isAsking) {
                item {
                    Row(
                        modifier = Modifier.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("99 గ్రంథాలలో వెతుకుతున్నాను...", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onVoiceClick,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(
                            if (isListening) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.secondaryContainer
                        )
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                        contentDescription = "తెలుగు వాయిస్",
                        tint = if (isListening) Color.White else MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }

                Spacer(Modifier.width(8.dp))

                OutlinedTextField(
                    value = input,
                    onValueChange = { vm.updateQuestionInput(it) },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            if (isListening) "తెలుగులో మాట్లాడండి..." else "మీ ఆధ్యాత్మిక ప్రశ్న రాయండి...",
                            maxLines = 1
                        )
                    },
                    maxLines = 3
                )

                Spacer(Modifier.width(6.dp))

                IconButton(
                    onClick = { vm.sendQuestion() },
                    enabled = input.isNotBlank() && !isAsking
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "పంపు",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    msg: ChatMessage,
    onSpeak: () -> Unit,
    onReferenceClick: (BookReference) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (msg.isUser) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(0.92f)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = msg.text,
                    color = if (msg.isUser) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 22.sp
                )
                if (!msg.isUser) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onSpeak, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(Icons.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("వినండి", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        if (msg.references.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "గ్రంథ రిఫరెన్సులు (${msg.references.size}):",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            msg.references.forEach { ref ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.95f)
                        .padding(vertical = 3.dp)
                        .clickable { onReferenceClick(ref) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        val bookPrefix = ref.bookNumber?.let { "$it) " } ?: ""
                        val loc = listOfNotNull(
                            ref.heading.takeIf { it.isNotBlank() },
                            ref.pageLabel.takeIf { it.isNotBlank() }
                        ).joinToString(" • ")
                        Text(
                            text = "$bookPrefix${ref.bookTitle}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        if (loc.isNotBlank()) {
                            Text(
                                text = loc,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = ref.excerpt,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryTab(
    vm: MainViewModel,
    onUploadClick: () -> Unit
) {
    val books by vm.books.collectAsState()
    val query by vm.libraryQuery.collectAsState()
    val isUploading by vm.isUploading.collectAsState()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.searchLibrary(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("పుస్తకం పేరు వెతకండి...") },
                singleLine = true
            )

            if (isUploading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(books, key = { it.id }) { book ->
                    BookCard(
                        book = book,
                        onRead = { vm.openBook(book, startChunk = 0, autoPlay = false) },
                        onListen = { vm.openBook(book, startChunk = 0, autoPlay = true) }
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = onUploadClick,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = Color.White
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.UploadFile, contentDescription = "PDF అప్‌లోడ్")
                Spacer(Modifier.width(6.dp))
                Text("PDF అప్‌లోడ్", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun BookCard(
    book: BookSummary,
    onRead: () -> Unit,
    onListen: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onRead() },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                val prefix = book.bookNumber?.let { "$it) " } ?: ""
                Text(
                    text = "$prefix${book.titleTe}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${book.totalChunks} భాగాలు • ${book.sourceType.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(onClick = onListen) {
                Icon(
                    Icons.Filled.VolumeUp,
                    contentDescription = "బిగ్గరగా చదువు",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun ReaderTab(vm: MainViewModel) {
    val activeBook by vm.activeBook.collectAsState()
    val chunks by vm.readerChunks.collectAsState()
    val toc by vm.readerToc.collectAsState()
    val highlighted by vm.highlightedChunkIndex.collectAsState()
    val isLoading by vm.isLoadingReader.collectAsState()
    val fontSp by vm.readerFontSp.collectAsState()
    val playback by vm.playbackState.collectAsState()

    var showToc by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val book = activeBook
    if (book == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Text(
                    "చదవడానికి లేదా వినడానికి 'గ్రంథాలు' నుండి ఒక పుస్తకాన్ని ఎంచుకోండి.",
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = { vm.selectTab(AppTab.LIBRARY) }) {
                    Text("గ్రంథాలయం తెరువు")
                }
            }
        }
        return
    }

    val focusIdx = if (playback.isBookMode && playback.bookId == book.id) {
        playback.currentChunkIndex
    } else {
        highlighted
    }

    LaunchedEffect(focusIdx, chunks.size) {
        if (focusIdx != null) {
            val pos = chunks.indexOfFirst { it.chunkIndex == focusIdx }
            if (pos >= 0) {
                listState.animateScrollToItem(pos)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book.titleTe,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "మొత్తం ${book.totalChunks} భాగాలు",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = { vm.adjustFontSize(-2) }) {
                    Text("A-", fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = { vm.adjustFontSize(2) }) {
                    Text("A+", fontWeight = FontWeight.Bold)
                }
                if (toc.isNotEmpty()) {
                    IconButton(onClick = { showToc = true }) {
                        Icon(Icons.Filled.List, contentDescription = "అధ్యాయాలు")
                    }
                }
                Button(
                    onClick = {
                        val startIdx = focusIdx ?: chunks.firstOrNull()?.chunkIndex ?: 0
                        vm.playFromChunk(startIdx)
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("వినండి", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (isLoading && chunks.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(chunks, key = { it.chunkIndex }) { chunk ->
                    val isCurrent = chunk.chunkIndex == focusIdx
                    ChunkCard(
                        chunk = chunk,
                        fontSp = fontSp,
                        isHighlighted = isCurrent,
                        onPlayFromHere = { vm.playFromChunk(chunk.chunkIndex) }
                    )
                }
                val lastIdx = chunks.lastOrNull()?.chunkIndex ?: -1
                if (lastIdx + 1 < book.totalChunks) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            OutlinedButton(onClick = { vm.loadMoreChunksAfter() }, enabled = !isLoading) {
                                Text(if (isLoading) "లోడ్ అవుతోంది..." else "తర్వాతి భాగాలు లోడ్ చేయి")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showToc) {
        TocDialog(
            toc = toc,
            onDismiss = { showToc = false },
            onSelect = { entry ->
                showToc = false
                vm.loadChunksFrom(entry.startChunk)
            }
        )
    }
}

@Composable
private fun ChunkCard(
    chunk: BookChunk,
    fontSp: Int,
    isHighlighted: Boolean,
    onPlayFromHere: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isHighlighted) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            width = if (isHighlighted) 2.dp else 1.dp,
            color = if (isHighlighted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val label = listOfNotNull(
                    "భాగం ${chunk.chunkIndex + 1}",
                    chunk.heading.takeIf { it.isNotBlank() },
                    chunk.pageLabel.takeIf { it.isNotBlank() }
                ).joinToString(" • ")
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onPlayFromHere, modifier = Modifier.size(30.dp)) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "ఇక్కడి నుండి చదువు",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = chunk.content,
                fontSize = fontSp.sp,
                lineHeight = (fontSp + 9).sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun StickyAudioBar(
    state: PlaybackState,
    onTogglePause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    onRateChange: (Float) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.bookTitle.ifBlank { "తెలుగు ఆడియో" },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val info = if (state.isBookMode) {
                        "భాగం ${state.currentChunkIndex + 1} / ${state.totalChunks}"
                    } else {
                        "AI సమాధానం వినిపిస్తోంది"
                    }
                    Text(text = info, style = MaterialTheme.typography.labelSmall)
                }

                if (state.isBookMode) {
                    IconButton(onClick = onPrev) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "మునుపటి")
                    }
                }
                IconButton(onClick = onTogglePause) {
                    Icon(
                        if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (state.isPlaying) "పాజ్" else "ప్లే"
                    )
                }
                if (state.isBookMode) {
                    IconButton(onClick = onNext) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "తర్వాతి")
                    }
                }
                IconButton(onClick = onStop) {
                    Icon(Icons.Filled.Stop, contentDescription = "ఆపు")
                }
            }

            if (state.isBookMode) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.85f, 1.0f, 1.25f, 1.5f).forEach { rate ->
                        FilterChip(
                            selected = kotlin.math.abs(state.speechRate - rate) < 0.05f,
                            onClick = { onRateChange(rate) },
                            label = { Text("${rate}x", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            if (state.statusNote.isNotBlank()) {
                Text(
                    text = state.statusNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun TocDialog(
    toc: List<TocEntry>,
    onDismiss: () -> Unit,
    onSelect: (TocEntry) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("విషయ సూచిక") },
        text = {
            LazyColumn(modifier = Modifier.height(340.dp)) {
                items(toc) { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(item) }
                            .padding(vertical = 8.dp)
                    ) {
                        Text(
                            text = item.heading.ifBlank { "భాగం ${item.startChunk + 1}" },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "భాగం ${item.startChunk + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("మూసివేయి") }
        }
    )
}

@Composable
private fun ServerSettingsDialog(
    currentRunMode: String,
    currentApiKey: String,
    currentUrl: String,
    currentVoiceEngine: String,
    currentGeminiVoice: String,
    appPackageName: String,
    appSha1: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var draftMode by remember { mutableStateOf(currentRunMode) }
    var draftKey by remember { mutableStateOf(currentApiKey) }
    var draftUrl by remember { mutableStateOf(currentUrl) }
    var draftEngine by remember { mutableStateOf(currentVoiceEngine) }
    var draftVoice by remember { mutableStateOf(currentGeminiVoice) }
    var shaCopied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("యాప్, భద్రత & వాయిస్ సెట్టింగ్‌లు") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("యాప్ విధానం (Mode):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = draftMode == "standalone",
                        onClick = { draftMode = "standalone" },
                        label = { Text("Standalone (ఫోన్)") }
                    )
                    FilterChip(
                        selected = draftMode == "server",
                        onClick = { draftMode = "server" },
                        label = { Text("Custom Server") }
                    )
                }

                if (draftMode == "standalone") {
                    OutlinedTextField(
                        value = draftKey,
                        onValueChange = { draftKey = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text("Gemini API Key") },
                        placeholder = { Text("AIza... లేదా AQ....") }
                    )
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "Google Cloud Android App Restriction:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text("Package: $appPackageName", style = MaterialTheme.typography.bodySmall)
                            Text("SHA-1: $appSha1", style = MaterialTheme.typography.bodySmall)
                            TextButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(appSha1))
                                    shaCopied = true
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) {
                                Text(if (shaCopied) "SHA-1 కాపీ అయింది ✓" else "SHA-1 కాపీ చేయి")
                            }
                        }
                    }
                } else {
                    Text(
                        "Android Emulator: http://10.0.2.2:8000\nPC Wi-Fi IP: http://<PC_IP>:8000",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = draftUrl,
                        onValueChange = { draftUrl = it },
                        singleLine = true,
                        label = { Text("Server URL") }
                    )
                }

                Text("తెలుగు వాయిస్ ఇంజిన్:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = draftEngine == "server",
                        onClick = { draftEngine = "server" },
                        label = { Text("Gemini AI వాయిస్") }
                    )
                    FilterChip(
                        selected = draftEngine == "device",
                        onClick = { draftEngine = "device" },
                        label = { Text("ఫోన్ TTS") }
                    )
                }

                if (draftEngine == "server") {
                    Text("స్వరం (Voice):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Kore", "Aoede", "Puck", "Charon", "Zephyr").forEach { v ->
                            FilterChip(
                                selected = draftVoice == v,
                                onClick = { draftVoice = v },
                                label = { Text(v) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(draftMode, draftKey, draftUrl, draftEngine, draftVoice) }) {
                Text("సేవ్ చేయి")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("రద్దు") }
        }
    )
}
