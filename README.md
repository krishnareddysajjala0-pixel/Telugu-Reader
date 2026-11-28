# త్రైత గ్రంథాలయ AI (Thraitha Granthalu AI)

`D:\granthalu` లో ఉన్న 99 తెలుగు ఆధ్యాత్మిక గ్రంథాలపై తెలుగు టెక్స్ట్ & వాయిస్ ద్వారా ప్రశ్నలు అడిగి, ఖచ్చితమైన పుస్తక రిఫరెన్సులు పొందే మరియు పుస్తకాలను బిగ్గరగా చదివి వినిపించే **Python FastAPI Backend + Android Jetpack Compose App**.

---

## 1. Backend సెటప్ & అమలు (Python)

1. `backend\.env.example` ఫైల్‌ను `backend\.env` గా కాపీ చేసి మీ **Gemini API Key** ఇవ్వండి:
   ```powershell
   cd C:\Users\KRISH\.gemini\antigravity\scratch\thraitha-ai-app\backend
   Copy-Item .env.example .env
   notepad .env
   ```
   (`GEMINI_API_KEY=...` మరియు `GRANTHALU_DIR=D:\granthalu`)

2. 99 పుస్తకాల టెక్స్ట్ ఇండెక్సింగ్ (ఇప్పటికే `backend\data\granthalu.db` లో ఇండెక్స్ చేయబడింది; మళ్ళీ రన్ చేయాలంటే):
   ```powershell
   python -m app.ingest --source D:\granthalu
   ```
   *(ఐచ్ఛికం — ఇంకా లోతైన అర్థాధారిత సెర్చ్ కోసం Gemini Vector Embeddings కూడా జతచేయాలంటే `GEMINI_API_KEY` సెట్ చేసిన తర్వాత `python -m app.ingest --source D:\granthalu --embed` రన్ చేయండి.)*

3. Backend సర్వర్ ప్రారంభించండి:
   ```powershell
   uvicorn app.main:app --host 0.0.0.0 --port 8000
   ```
   - వెబ్ యాప్‌ను బ్రాజర్‌లో `http://127.0.0.1:8000/` వద్ద నేరుగా ఉపయోగించవచ్చు (Health Check: `http://127.0.0.1:8000/api/health`).

---

## 2. Web యాప్ (`web/`) ఉపయోగించడం

* సర్వర్ రన్ అవుతున్నప్పుడు మీ కంప్యూటర్ బ్రాజర్‌లో `http://127.0.0.1:8000/` ఓపెన్ చేయండి (Chrome లేదా Edge లో తెలుగు వాయిస్ STT/TTS చాలా బాగా పనిచేస్తుంది).
* మొబైల్ బ్రాజర్‌లోనూ అదే Wi-Fi పై `http://<మీ_PC_IP>:8000/` ద్వారా వాడుకోవచ్చు.

---

## 3. Standalone Android యాప్ (`android/`) రన్ చేయడం (PC సర్వర్ అవసరం లేదు!)

1. **99 గ్రంథాలు యాప్ లోపలే (`android/app/src/main/assets/granthalu.db.gz`, ~10 MB) ఉన్నాయి.** పుస్తకాలు చదవడం, శోధించడం, ఫోన్ TTS తో వినడం ఆఫ్‌లైన్‌లోనూ పనిచేస్తాయి.
2. AI సమాధానాలు & Gemini Neural వాయిస్ కోసం:
   - యాప్ ఇన్‌స్టాల్ చేసిన తర్వాత పై-కుడి **⚙ సెట్టింగ్‌లు** ఓపెన్ చేసి మీ **Gemini API Key** ఇవ్వండి.
   - **API Key భద్రత (Android App Restriction):** Google Cloud Console -> APIs & Services -> Credentials -> మీ API Key -> **Application restrictions -> Android apps** ఎంచుకుని యాప్ సెట్టింగ్స్‌లో కనిపించే Package (`com.thraitha.granthalu`) మరియు `SHA-1` ను జతచేయండి (`X-Android-Package` మరియు `X-Android-Cert` హెడర్లను యాప్ స్వయంచాలకంగా పంపుతుంది).
3. Android Studio లో `C:\Users\KRISH\.gemini\antigravity\scratch\thraitha-ai-app\android` ఓపెన్ చేసి బిల్డ్ చేయవచ్చు (లేదా ఇష్టమైతే సెట్టింగ్స్‌లో **Custom Server** మోడ్ ఎంచుకుని PC/Cloud సర్వర్‌కు కనెక్ట్ చేయవచ్చు).
