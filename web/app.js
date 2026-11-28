(() => {
  const state = {
    apiBase: (localStorage.getItem("thraitha_api_base") || "").trim().replace(/\/+$/, ""),
    books: [],
    activeBook: null,
    readerChunks: [],
    readerToc: [],
    highlightedChunk: null,
    fontSizePx: 18,
    isAsking: false,
    isListening: false,
    // Audio playback state
    playback: {
      isActive: false,
      isPlaying: false,
      isBookMode: false,
      bookId: null,
      bookTitle: "",
      chunkIndex: 0,
      totalChunks: 0,
      rate: 1.0,
      sentences: [],
      sentenceCursor: 0,
      loadedMap: new Map(),
      sessionId: 0,
    },
    selectedVoiceUri: localStorage.getItem("thraitha_voice_uri") || "",
  };

  // DOM helpers
  const $ = (id) => document.getElementById(id);

  function apiUrl(path) {
    return `${state.apiBase}${path}`;
  }

  function showBanner(msg) {
    $("banner-text").textContent = msg;
    $("banner").classList.remove("hidden");
  }

  function hideBanner() {
    $("banner").classList.add("hidden");
  }

  function switchMobileTab(target) {
    document.querySelectorAll(".panel").forEach((el) => {
      el.classList.toggle("active-mobile", el.dataset.tab === target);
    });
    document.querySelectorAll(".nav-btn").forEach((btn) => {
      btn.classList.toggle("active", btn.dataset.target === target);
    });
  }

  async function apiJson(path, options = {}) {
    const res = await fetch(apiUrl(path), options);
    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      throw new Error(data.detail || `HTTP ${res.status}`);
    }
    return data;
  }

  // Health & Library loading
  async function loadHealthAndBooks() {
    try {
      const [health, booksRes] = await Promise.all([
        apiJson("/api/health"),
        apiJson(`/api/books?q=${encodeURIComponent($("library-search").value.trim())}`),
      ]);
      const aiMode = health.gemini_configured ? "Gemini AI సిద్ధం" : "కీవర్డ్ సెర్చ్ మోడ్";
      $("status-subtitle").textContent = `${health.books_count} గ్రంథాలు • ${aiMode}`;
      state.books = booksRes.books || [];
      renderBooksList();
      hideBanner();
    } catch (err) {
      $("status-subtitle").textContent = "సర్వర్‌కు కనెక్ట్ కాలేదు";
      showBanner(`సర్వర్ కనెక్షన్ సమస్య: ${err.message}`);
    }
  }

  async function searchBooks(query) {
    try {
      const res = await apiJson(`/api/books?q=${encodeURIComponent(query.trim())}`);
      state.books = res.books || [];
      renderBooksList();
    } catch (err) {
      showBanner(`పుస్తకాల శోధన విఫలమైంది: ${err.message}`);
    }
  }

  function renderBooksList() {
    const container = $("books-list");
    container.replaceChildren();
    if (!state.books.length) {
      const empty = document.createElement("p");
      empty.className = "helper-text";
      empty.textContent = "పుస్తకాలు ఏవీ దొరకలేదు.";
      container.appendChild(empty);
      return;
    }

    const frag = document.createDocumentFragment();
    for (const book of state.books) {
      const card = document.createElement("div");
      card.className = "book-card" + (state.activeBook?.id === book.id ? " selected" : "");
      card.addEventListener("click", () => openBook(book, 0, false));

      const left = document.createElement("div");
      const title = document.createElement("div");
      title.className = "book-card-title";
      const prefix = book.book_number != null ? `${book.book_number}) ` : "";
      title.textContent = `${prefix}${book.title_te}`;

      const meta = document.createElement("div");
      meta.className = "book-card-meta";
      meta.textContent = `${book.total_chunks} భాగాలు • ${(book.source_type || "txt").toUpperCase()}`;

      left.append(title, meta);

      const listenBtn = document.createElement("button");
      listenBtn.type = "button";
      listenBtn.className = "book-listen-btn";
      listenBtn.title = "బిగ్గరగా చదువు";
      listenBtn.textContent = "🔊";
      listenBtn.addEventListener("click", (e) => {
        e.stopPropagation();
        openBook(book, 0, true);
      });

      card.append(left, listenBtn);
      frag.appendChild(card);
    }
    container.appendChild(frag);
  }

  // Chat UI
  function appendMessage({ isUser, text, spokenReply = "", references = [] }) {
    const list = $("chat-messages");
    const wrap = document.createElement("div");
    wrap.className = `msg-wrap ${isUser ? "user" : "ai"}`;

    const bubble = document.createElement("div");
    bubble.className = "bubble";
    const body = document.createElement("div");
    body.textContent = text;
    bubble.appendChild(body);

    if (!isUser) {
      const actions = document.createElement("div");
      actions.className = "bubble-actions";
      const speakBtn = document.createElement("button");
      speakBtn.type = "button";
      speakBtn.className = "speak-inline-btn";
      speakBtn.textContent = "🔊 వినండి";
      speakBtn.addEventListener("click", () => speakReply(spokenReply || text));
      actions.appendChild(speakBtn);
      bubble.appendChild(actions);
    }

    wrap.appendChild(bubble);

    if (references && references.length > 0) {
      const hdr = document.createElement("div");
      hdr.className = "refs-header";
      hdr.textContent = `గ్రంథ రిఫరెన్సులు (${references.length}):`;
      wrap.appendChild(hdr);

      for (const ref of references) {
        const refCard = document.createElement("button");
        refCard.type = "button";
        refCard.className = "ref-card";
        refCard.addEventListener("click", () => {
          openBookById(ref.book_id, ref.chunk_index, false);
        });

        const t = document.createElement("div");
        t.className = "ref-title";
        const num = ref.book_number != null ? `${ref.book_number}) ` : "";
        t.textContent = `${num}${ref.book_title}`;

        const locParts = [ref.heading, ref.page_label].filter(Boolean);
        if (locParts.length) {
          const loc = document.createElement("div");
          loc.className = "ref-loc";
          loc.textContent = locParts.join(" • ");
          refCard.appendChild(t);
          refCard.appendChild(loc);
        } else {
          refCard.appendChild(t);
        }

        const exc = document.createElement("div");
        exc.className = "ref-excerpt";
        exc.textContent = ref.excerpt;
        refCard.appendChild(exc);

        wrap.appendChild(refCard);
      }
    }

    list.appendChild(wrap);
    list.scrollTop = list.scrollHeight;
  }

  async function askQuestion(rawQ) {
    const q = (rawQ ?? $("question-input").value).trim();
    if (!q || state.isAsking) return;

    $("question-input").value = "";
    state.isAsking = true;
    $("send-btn").disabled = true;
    appendMessage({ isUser: true, text: q });

    const typing = document.createElement("div");
    typing.className = "helper-text";
    typing.textContent = "99 గ్రంథాలలో వెతుకుతున్నాను...";
    $("chat-messages").appendChild(typing);
    $("chat-messages").scrollTop = $("chat-messages").scrollHeight;

    try {
      const res = await apiJson("/api/ask", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ question: q, top_k: 12 }),
      });
      typing.remove();

      appendMessage({
        isUser: false,
        text: res.answer_telugu,
        spokenReply: res.spoken_reply,
        references: res.references || [],
      });

      if (res.intent === "read_book" && res.read_book_id != null) {
        await openBookById(res.read_book_id, res.read_start_chunk || 0, true);
      } else if ($("auto-speak-toggle").checked && res.spoken_reply) {
        speakReply(res.spoken_reply);
      }
    } catch (err) {
      typing.remove();
      appendMessage({
        isUser: false,
        text: `సమాధానం పొందడంలో సమస్య వచ్చింది: ${err.message}`,
      });
    } finally {
      state.isAsking = false;
      $("send-btn").disabled = false;
    }
  }

  // Reader logic
  async function openBookById(bookId, targetChunk = 0, autoPlay = false) {
    let book = state.books.find((b) => b.id === bookId);
    if (!book) {
      try {
        const detail = await apiJson(`/api/books/${bookId}`);
        book = detail.book;
      } catch (err) {
        showBanner(`పుస్తకం లోడ్ కాలేదు: ${err.message}`);
        return;
      }
    }
    await openBook(book, targetChunk, autoPlay);
  }

  async function openBook(book, targetChunk = 0, autoPlay = false) {
    state.activeBook = book;
    state.highlightedChunk = targetChunk;
    switchMobileTab("reader");
    renderBooksList();

    $("reader-title").textContent = book.title_te;
    $("reader-meta").textContent = `మొత్తం ${book.total_chunks} భాగాలు`;
    $("listen-book-btn").classList.remove("hidden");

    const offset = Math.max(0, targetChunk - 2);
    try {
      const [bookRes, chunksRes] = await Promise.all([
        apiJson(`/api/books/${book.id}`),
        apiJson(`/api/books/${book.id}/chunks?offset=${offset}&limit=30`),
      ]);
      state.readerToc = bookRes.toc || [];
      state.readerChunks = chunksRes.chunks || [];
      $("toc-btn").classList.toggle("hidden", state.readerToc.length === 0);
      renderReaderChunks();

      if (autoPlay) {
        startBookAudio(book, targetChunk);
      }
    } catch (err) {
      showBanner(`పుస్తక భాగాలు లోడ్ కాలేదు: ${err.message}`);
    }
  }

  async function loadMoreChunks() {
    if (!state.activeBook || !state.readerChunks.length) return;
    const nextOffset = state.readerChunks[state.readerChunks.length - 1].chunk_index + 1;
    if (nextOffset >= state.activeBook.total_chunks) return;

    try {
      const res = await apiJson(`/api/books/${state.activeBook.id}/chunks?offset=${nextOffset}&limit=30`);
      const seen = new Set(state.readerChunks.map((c) => c.chunk_index));
      for (const ch of res.chunks || []) {
        if (!seen.has(ch.chunk_index)) state.readerChunks.push(ch);
      }
      renderReaderChunks();
    } catch (err) {
      showBanner(`తర్వాతి భాగాలు లోడ్ కాలేదు: ${err.message}`);
    }
  }

  function renderReaderChunks() {
    const container = $("reader-content");
    container.replaceChildren();
    if (!state.activeBook) return;

    const focusIdx =
      state.playback.isBookMode && state.playback.bookId === state.activeBook.id
        ? state.playback.chunkIndex
        : state.highlightedChunk;

    let focusNode = null;
    const frag = document.createDocumentFragment();
    for (const ch of state.readerChunks) {
      const card = document.createElement("article");
      const isHi = focusIdx === ch.chunk_index;
      card.className = "chunk-card" + (isHi ? " highlighted" : "");
      card.dataset.chunkIndex = String(ch.chunk_index);

      const top = document.createElement("div");
      top.className = "chunk-top";

      const label = document.createElement("div");
      label.className = "chunk-label";
      const parts = [`భాగం ${ch.chunk_index + 1}`, ch.heading, ch.page_label].filter(Boolean);
      label.textContent = parts.join(" • ");

      const playBtn = document.createElement("button");
      playBtn.type = "button";
      playBtn.className = "chunk-play-btn";
      playBtn.textContent = "▶ ఇక్కడి నుండి";
      playBtn.addEventListener("click", () => startBookAudio(state.activeBook, ch.chunk_index));

      top.append(label, playBtn);

      const body = document.createElement("div");
      body.className = "chunk-body";
      body.style.fontSize = `${state.fontSizePx}px`;
      body.textContent = ch.content;

      card.append(top, body);
      frag.appendChild(card);
      if (isHi) focusNode = card;
    }

    const lastIdx = state.readerChunks.length
      ? state.readerChunks[state.readerChunks.length - 1].chunk_index
      : -1;
    if (lastIdx + 1 < state.activeBook.total_chunks) {
      const moreBtn = document.createElement("button");
      moreBtn.type = "button";
      moreBtn.className = "load-more-btn";
      moreBtn.textContent = "తర్వాతి భాగాలు లోడ్ చేయి";
      moreBtn.addEventListener("click", loadMoreChunks);
      frag.appendChild(moreBtn);
    }

    container.appendChild(frag);
    if (focusNode) {
      focusNode.scrollIntoView({ behavior: "smooth", block: "nearest" });
    }
  }

  // Voice Input (Web Speech API te-IN)
  let recognition = null;
  function toggleVoiceInput() {
    const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechRec) {
      showBanner("ఈ బ్రౌజర్‌లో వాయిస్ ఇన్‌పుట్ సపోర్ట్ లేదు. Chrome లేదా Microsoft Edge వాడండి.");
      return;
    }

    if (state.isListening && recognition) {
      recognition.stop();
      return;
    }

    recognition = new SpeechRec();
    recognition.lang = "te-IN";
    recognition.interimResults = true;
    recognition.maxAlternatives = 1;

    recognition.onstart = () => {
      state.isListening = true;
      $("mic-btn").classList.add("listening");
    };
    recognition.onend = () => {
      state.isListening = false;
      $("mic-btn").classList.remove("listening");
    };
    recognition.onerror = (ev) => {
      state.isListening = false;
      $("mic-btn").classList.remove("listening");
      showBanner(`తెలుగు వాయిస్ గుర్తింపులో సమస్య: ${ev.error}`);
    };
    recognition.onresult = (ev) => {
      let transcript = "";
      let isFinal = false;
      for (let i = ev.resultIndex; i < ev.results.length; i++) {
        transcript += ev.results[i][0].transcript;
        if (ev.results[i].isFinal) isFinal = true;
      }
      $("question-input").value = transcript.trim();
      if (isFinal && transcript.trim()) {
        askQuestion(transcript.trim());
      }
    };
    recognition.start();
  }

  // Web Speech Synthesis (Telugu TTS & Book Read-Aloud)
  function populateVoices() {
    if (!("speechSynthesis" in window)) {
      $("tts-note").textContent = "ఈ బ్రౌజర్‌లో Text-to-Speech సపోర్ట్ లేదు.";
      return;
    }
    const voices = window.speechSynthesis.getVoices();
    const select = $("tts-voice-select");
    select.replaceChildren();

    const telVoices = voices.filter((v) => v.lang.toLowerCase().startsWith("te"));
    const ordered = [...telVoices, ...voices.filter((v) => !v.lang.toLowerCase().startsWith("te"))];
    if (!ordered.length) {
      const opt = document.createElement("option");
      opt.value = "";
      opt.textContent = "బ్రౌజర్ డిఫాల్ట్ వాయిస్";
      select.appendChild(opt);
      $("tts-note").textContent = "వాయిస్‌లు లోడ్ అవుతున్నాయి లేదా OS లో Telugu TTS ప్యాక్ లేదు.";
      return;
    }

    if (!state.selectedVoiceUri && telVoices.length) {
      state.selectedVoiceUri = telVoices[0].voiceURI;
    }

    for (const v of ordered) {
      const opt = document.createElement("option");
      opt.value = v.voiceURI;
      opt.textContent = `${v.name} (${v.lang})`;
      if (v.voiceURI === state.selectedVoiceUri) opt.selected = true;
      select.appendChild(opt);
    }

    $("tts-note").textContent = telVoices.length
      ? `తెలుగు వాయిస్ అందుబాటులో ఉంది (${telVoices[0].name}).`
      : "ఈ పరికరంలో తెలుగు వాయిస్ ప్యాక్ (te-IN) కనబడలేదు; Chrome/Edge లేదా Windows/Android తెలుగు వాయిస్ ఇన్‌స్టాల్ చేస్తే స్పష్టంగా వినిపిస్తుంది.";
  }

  function resolveTtsVoice() {
    if (!("speechSynthesis" in window)) return null;
    const voices = window.speechSynthesis.getVoices();
    if (state.selectedVoiceUri) {
      const picked = voices.find((v) => v.voiceURI === state.selectedVoiceUri);
      if (picked) return picked;
    }
    return voices.find((v) => v.lang.toLowerCase().startsWith("te")) || null;
  }

  function splitSentences(raw) {
    const clean = (raw || "").replace(/[*#_`]+/g, " ").trim();
    if (!clean) return [];
    const parts = clean.split(/(?<=[.?!।\n])\s+/);
    const out = [];
    for (const p of parts) {
      const s = p.trim();
      if (!s) continue;
      if (s.length <= 320) {
        out.push(s);
      } else {
        for (let i = 0; i < s.length; i += 280) {
          out.push(s.slice(i, i + 280));
        }
      }
    }
    return out;
  }

  function updateAudioBar() {
    const p = state.playback;
    $("audio-bar").classList.toggle("hidden", !p.isActive);
    if (!p.isActive) return;

    $("audio-title").textContent = p.bookTitle || "తెలుగు ఆడియో";
    $("audio-sub").textContent = p.isBookMode
      ? `భాగం ${p.chunkIndex + 1} / ${p.totalChunks}`
      : "AI సమాధానం వినిపిస్తోంది";
    $("audio-toggle-btn").textContent = p.isPlaying ? "⏸" : "▶";
    $("audio-prev-btn").classList.toggle("hidden", !p.isBookMode);
    $("audio-next-btn").classList.toggle("hidden", !p.isBookMode);
    $("speed-pills").classList.toggle("hidden", !p.isBookMode);

    document.querySelectorAll(".speed-pill").forEach((el) => {
      el.classList.toggle("active", Math.abs(parseFloat(el.dataset.rate) - p.rate) < 0.05);
    });
  }

  function stopAudio() {
    state.playback.sessionId += 1;
    state.playback.isActive = false;
    state.playback.isPlaying = false;
    state.playback.isBookMode = false;
    if ("speechSynthesis" in window) {
      window.speechSynthesis.cancel();
    }
    updateAudioBar();
    renderReaderChunks();
  }

  function speakReply(text) {
    if (!("speechSynthesis" in window)) {
      showBanner("ఈ బ్రౌజర్‌లో వాయిస్ ప్లేబ్యాక్ (speechSynthesis) అందుబాటులో లేదు.");
      return;
    }
    const sentences = splitSentences(text);
    if (!sentences.length) return;

    state.playback.sessionId += 1;
    const sid = state.playback.sessionId;
    window.speechSynthesis.cancel();

    Object.assign(state.playback, {
      isActive: true,
      isPlaying: true,
      isBookMode: false,
      bookId: null,
      bookTitle: "AI సమాధానం",
      chunkIndex: 0,
      totalChunks: 1,
      sentences,
      sentenceCursor: 0,
    });
    updateAudioBar();
    speakNextSentence(sid);
  }

  async function startBookAudio(book, startChunk = 0) {
    if (!("speechSynthesis" in window)) {
      showBanner("ఈ బ్రౌజర్‌లో వాయిస్ ప్లేబ్యాక్ (speechSynthesis) అందుబాటులో లేదు.");
      return;
    }
    state.playback.sessionId += 1;
    const sid = state.playback.sessionId;
    window.speechSynthesis.cancel();

    if (state.playback.bookId !== book.id) {
      state.playback.loadedMap.clear();
    }
    for (const ch of state.readerChunks) {
      if (ch.book_id === book.id) state.playback.loadedMap.set(ch.chunk_index, ch);
    }

    Object.assign(state.playback, {
      isActive: true,
      isPlaying: true,
      isBookMode: true,
      bookId: book.id,
      bookTitle: book.title_te,
      chunkIndex: Math.max(0, startChunk),
      totalChunks: book.total_chunks,
      sentences: [],
      sentenceCursor: 0,
    });
    updateAudioBar();
    await loadAndPlayChunk(sid, state.playback.chunkIndex);
  }

  async function loadAndPlayChunk(sid, chunkIdx) {
    const p = state.playback;
    if (sid !== p.sessionId || !p.isPlaying) return;

    if (!p.loadedMap.has(chunkIdx)) {
      try {
        const res = await apiJson(`/api/books/${p.bookId}/chunks?offset=${chunkIdx}&limit=20`);
        if (sid !== p.sessionId) return;
        p.totalChunks = res.total_chunks;
        for (const ch of res.chunks || []) {
          p.loadedMap.set(ch.chunk_index, ch);
        }
      } catch (err) {
        showBanner(`ఆడియో భాగం లోడ్ కాలేదు: ${err.message}`);
        stopAudio();
        return;
      }
    }

    const target = p.loadedMap.get(chunkIdx);
    if (!target) {
      stopAudio();
      return;
    }

    p.chunkIndex = chunkIdx;
    p.sentences = splitSentences(target.content);
    p.sentenceCursor = 0;

    if (state.activeBook?.id === p.bookId) {
      const hasInView = state.readerChunks.some((c) => c.chunk_index === chunkIdx);
      if (!hasInView) {
        await openBookById(p.bookId, chunkIdx, false);
      } else {
        renderReaderChunks();
      }
    }

    updateAudioBar();
    speakNextSentence(sid);

    // Prefetch ahead cleanly
    if (!p.loadedMap.has(chunkIdx + 3) && chunkIdx + 3 < p.totalChunks) {
      apiJson(`/api/books/${p.bookId}/chunks?offset=${chunkIdx + 1}&limit=20`)
        .then((res) => {
          for (const ch of res.chunks || []) p.loadedMap.set(ch.chunk_index, ch);
        })
        .catch(() => {});
    }
  }

  function speakNextSentence(sid) {
    const p = state.playback;
    if (sid !== p.sessionId || !p.isPlaying) return;

    if (p.sentenceCursor >= p.sentences.length) {
      if (p.isBookMode && p.chunkIndex + 1 < p.totalChunks) {
        loadAndPlayChunk(sid, p.chunkIndex + 1);
      } else {
        stopAudio();
      }
      return;
    }

    const utt = new SpeechSynthesisUtterance(p.sentences[p.sentenceCursor]);
    utt.lang = "te-IN";
    utt.rate = p.rate;
    const voice = resolveTtsVoice();
    if (voice) utt.voice = voice;

    utt.onend = () => {
      if (sid !== p.sessionId || !p.isPlaying) return;
      p.sentenceCursor += 1;
      speakNextSentence(sid);
    };
    utt.onerror = () => {
      if (sid !== p.sessionId || !p.isPlaying) return;
      p.sentenceCursor += 1;
      speakNextSentence(sid);
    };
    window.speechSynthesis.speak(utt);
  }

  function togglePlayPause() {
    const p = state.playback;
    if (!p.isActive) return;
    if (p.isPlaying) {
      p.sessionId += 1;
      p.isPlaying = false;
      window.speechSynthesis.cancel();
      updateAudioBar();
    } else {
      p.isPlaying = true;
      const sid = ++p.sessionId;
      updateAudioBar();
      if (p.sentenceCursor < p.sentences.length) {
        speakNextSentence(sid);
      } else if (p.isBookMode) {
        loadAndPlayChunk(sid, p.chunkIndex);
      }
    }
  }

  async function jumpAudioChunk(delta) {
    const p = state.playback;
    if (!p.isBookMode) return;
    const nextIdx = p.chunkIndex + delta;
    if (nextIdx < 0 || nextIdx >= p.totalChunks) return;
    p.sessionId += 1;
    const sid = p.sessionId;
    p.isPlaying = true;
    window.speechSynthesis.cancel();
    await loadAndPlayChunk(sid, nextIdx);
  }

  // Upload PDF / TXT
  async function handleFileUpload(file) {
    if (!file) return;
    $("upload-progress").classList.remove("hidden");
    showBanner(`'${file.name}' అప్‌లోడ్ మరియు ఇండెక్సింగ్ జరుగుతోంది...`);
    const form = new FormData();
    form.append("file", file);

    try {
      const res = await apiJson("/api/books/upload", { method: "POST", body: form });
      showBanner(`'${res.title_te}' విజయవంతంగా ఇండెక్స్ చేయబడింది!`);
      await loadHealthAndBooks();
      await openBookById(res.book_id, 0, false);
    } catch (err) {
      showBanner(`అప్‌లోడ్ విఫలమైంది: ${err.message}`);
    } finally {
      $("upload-progress").classList.add("hidden");
      $("file-upload-input").value = "";
    }
  }

  // Event wiring
  function init() {
    appendMessage({
      isUser: false,
      text: "నమస్కారం! మీ 99 తెలుగు ఆధ్యాత్మిక గ్రంథాలపై ఏ ప్రశ్నైనా టెక్స్ట్ లేదా వాయిస్ ద్వారా అడగండి. సమాధానంతో పాటు ఏ పుస్తకంలో ఉందో రిఫరెన్సులు చూపిస్తాను. ఏదైనా పుస్తకం పేరు చెప్పి 'బిగ్గరగా చదువు' అంటే చదివి వినిపిస్తాను.",
    });

    $("banner-close").addEventListener("click", hideBanner);

    let searchTimer = null;
    $("library-search").addEventListener("input", (e) => {
      clearTimeout(searchTimer);
      searchTimer = setTimeout(() => searchBooks(e.target.value), 220);
    });

    $("file-upload-input").addEventListener("change", (e) => {
      handleFileUpload(e.target.files?.[0]);
    });

    $("ask-form").addEventListener("submit", (e) => {
      e.preventDefault();
      askQuestion();
    });

    $("question-input").addEventListener("keydown", (e) => {
      if (e.key === "Enter" && !e.shiftKey) {
        e.preventDefault();
        askQuestion();
      }
    });

    document.querySelectorAll("#sample-chips .chip").forEach((chip) => {
      chip.addEventListener("click", () => askQuestion(chip.dataset.q));
    });

    $("mic-btn").addEventListener("click", toggleVoiceInput);

    $("font-dec-btn").addEventListener("click", () => {
      state.fontSizePx = Math.max(14, state.fontSizePx - 2);
      renderReaderChunks();
    });
    $("font-inc-btn").addEventListener("click", () => {
      state.fontSizePx = Math.min(28, state.fontSizePx + 2);
      renderReaderChunks();
    });
    $("listen-book-btn").addEventListener("click", () => {
      if (!state.activeBook) return;
      const start = state.highlightedChunk ?? state.readerChunks[0]?.chunk_index ?? 0;
      startBookAudio(state.activeBook, start);
    });

    // TOC Modal
    $("toc-btn").addEventListener("click", () => {
      const list = $("toc-list");
      list.replaceChildren();
      for (const entry of state.readerToc) {
        const btn = document.createElement("button");
        btn.type = "button";
        btn.className = "toc-item";
        btn.textContent = `${entry.heading || "భాగం"} (భాగం ${entry.start_chunk + 1})`;
        btn.addEventListener("click", () => {
          $("toc-modal").classList.add("hidden");
          openBook(state.activeBook, entry.start_chunk, false);
        });
        list.appendChild(btn);
      }
      $("toc-modal").classList.remove("hidden");
    });
    $("toc-close-btn").addEventListener("click", () => $("toc-modal").classList.add("hidden"));

    // Audio Controls
    $("audio-toggle-btn").addEventListener("click", togglePlayPause);
    $("audio-prev-btn").addEventListener("click", () => jumpAudioChunk(-1));
    $("audio-next-btn").addEventListener("click", () => jumpAudioChunk(1));
    $("audio-stop-btn").addEventListener("click", stopAudio);
    document.querySelectorAll(".speed-pill").forEach((btn) => {
      btn.addEventListener("click", () => {
        const rate = parseFloat(btn.dataset.rate);
        state.playback.rate = rate;
        updateAudioBar();
        if (state.playback.isPlaying) {
          const sid = ++state.playback.sessionId;
          window.speechSynthesis.cancel();
          speakNextSentence(sid);
        }
      });
    });

    // Mobile Tabs
    document.querySelectorAll(".nav-btn").forEach((btn) => {
      btn.addEventListener("click", () => switchMobileTab(btn.dataset.target));
    });

    // Settings Modal
    $("open-settings-btn").addEventListener("click", () => {
      $("api-url-input").value = state.apiBase;
      populateVoices();
      $("settings-modal").classList.remove("hidden");
    });
    $("settings-close-btn").addEventListener("click", () => $("settings-modal").classList.add("hidden"));
    $("settings-save-btn").addEventListener("click", () => {
      state.apiBase = $("api-url-input").value.trim().replace(/\/+$/, "");
      localStorage.setItem("thraitha_api_base", state.apiBase);
      state.selectedVoiceUri = $("tts-voice-select").value || "";
      localStorage.setItem("thraitha_voice_uri", state.selectedVoiceUri);
      $("settings-modal").classList.add("hidden");
      loadHealthAndBooks();
    });

    if ("speechSynthesis" in window) {
      populateVoices();
      window.speechSynthesis.onvoiceschanged = populateVoices;
    }

    loadHealthAndBooks();
  }

  document.addEventListener("DOMContentLoaded", init);
})();
