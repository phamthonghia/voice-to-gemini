package com.example.voicetogemini

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    private val clearOverlayReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            if (intent?.action == FloatingOverlayService.ACTION_CLEAR_TEXT) {
                try { stopListeningManual() } catch (_: Exception) {}
                try { clearAllText() } catch (_: Exception) {
                    etContent?.setText("")
                }
            }
        }
    }


    private lateinit var etContent: EditText
    private lateinit var btnToggleMic: Button
    private lateinit var btnCopy: Button
    private lateinit var btnClearAll: Button
    private lateinit var btnFontDown: Button
    private lateinit var btnFontUp: Button
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvNotice: TextView
    private lateinit var tvWordCount: TextView
    private lateinit var tvLastAction: TextView

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var manualStop = false
    private var isSyncingEditor = false

    private var tokens = mutableListOf<String>()
    private val undoStack = ArrayDeque<String>()
    private var committedInterimWords = listOf<String>()
    private var clearGeneration = 0
    private var activeSessionGen = 0
    private var fontSizeSp = 22f

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val filter = android.content.IntentFilter(FloatingOverlayService.ACTION_CLEAR_TEXT)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(clearOverlayReceiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(clearOverlayReceiver, filter)
        }
        setContentView(R.layout.activity_main)
        findViewById<android.widget.Button>(R.id.btnOpenNotesPage)?.setOnClickListener { startActivity(android.content.Intent(this, NotesActivity::class.java)) }
        findViewById<android.widget.Button>(R.id.btnQuickAddNote)?.setOnClickListener {
            val content = etContent.text?.toString()?.trim().orEmpty()
            if (content.isEmpty()) {
                android.widget.Toast.makeText(this, "Chưa có nội dung để lưu", android.widget.Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val sp = getSharedPreferences("savelenh_notes_prefs", android.content.Context.MODE_PRIVATE)
            val arr = try { org.json.JSONArray(sp.getString("notes_json", "[]") ?: "[]") } catch (_: Exception) { org.json.JSONArray() }
            val sdf = java.text.SimpleDateFormat("HH:mm dd/MM/yyyy", java.util.Locale.getDefault())
            val item = org.json.JSONObject().apply {
                put("id", System.currentTimeMillis().toString())
                put("title", "Ghi chú " + sdf.format(java.util.Date()))
                put("tags", "voice")
                put("content", content)
                put("pinned", false)
            }
            val next = org.json.JSONArray()
            next.put(item)
            for (i in 0 until arr.length()) {
                next.put(arr.get(i))
            }
            sp.edit().putString("notes_json", next.toString()).apply()
            android.widget.Toast.makeText(this, "Đã thêm vào Ghi chú", android.widget.Toast.LENGTH_SHORT).show()
        }



        ensureOverlayAndStart()
        consumeStartMicIntent(intent)
        handleClearFromOverlay(intent)
        etContent = findViewById(R.id.etContent)
        btnToggleMic = findViewById(R.id.btnToggleMic)
        btnCopy = findViewById(R.id.btnCopy)
        btnClearAll = findViewById(R.id.btnClearAll)
        btnFontDown = findViewById(R.id.btnFontDown)
        btnFontUp = findViewById(R.id.btnFontUp)
        tvStatusBadge = findViewById(R.id.tvStatusBadge)
        tvNotice = findViewById(R.id.tvNotice)
        tvWordCount = findViewById(R.id.tvWordCount)
        tvLastAction = findViewById(R.id.tvLastAction)

        etContent.textSize = fontSizeSp
        updateListeningUI(false)
        updateStats()

        etContent.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isSyncingEditor) return
                syncTokensFromEditor()
            }
        })

        btnToggleMic.setOnClickListener {
            if (isListening) {
                stopListeningManual()
            } else {
                ensurePermissionAndStart()
            }
        }

        btnCopy.setOnClickListener {
            val text = (etContent.text?.toString() ?: getFullText()).trim()
            if (text.isEmpty()) {
                setActionFeedback("Chưa có nội dung để sao chép")
                return@setOnClickListener
            }
            val ok = copyTextToClipboard(text)
            setActionFeedback(if (ok) "Đã sao chép văn bản" else "Không thể sao chép tự động")
        }

        btnClearAll.setOnClickListener {
            clearAllText()
        }

        btnFontDown.setOnClickListener {
            fontSizeSp = (fontSizeSp - 3f).coerceIn(16f, 42f)
            etContent.textSize = fontSizeSp
        }

        btnFontUp.setOnClickListener {
            fontSizeSp = (fontSizeSp + 3f).coerceIn(16f, 42f)
            etContent.textSize = fontSizeSp
        }
    }

    private fun ensurePermissionAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        } else {
            startListening()
        }
    }

    private fun showNotice(msg: String?) {
        runOnUiThread {
            if (msg.isNullOrBlank()) {
                tvNotice.text = ""
                tvNotice.visibility = View.GONE
            } else {
                tvNotice.text = msg
                tvNotice.visibility = View.VISIBLE
            }
        }
    }

    private fun setActionFeedback(msg: String) {
        runOnUiThread {
            tvLastAction.text = msg
        }
    }

    private fun updateListeningUI(listening: Boolean) {
        isListening = listening
        runOnUiThread {
            if (listening) {
                tvStatusBadge.text = "● Đang nghe..."
                tvStatusBadge.setTextColor(0xFF34D399.toInt())
                btnToggleMic.text = "Dừng đọc"
                btnToggleMic.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFFF43F5E.toInt())
                btnToggleMic.setTextColor(0xFFFFFFFF.toInt())
            } else {
                tvStatusBadge.text = "Chờ kích hoạt"
                tvStatusBadge.setTextColor(0xFFCBD5E1.toInt())
                btnToggleMic.text = "Bắt đầu đọc"
                btnToggleMic.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF10B981.toInt())
                btnToggleMic.setTextColor(0xFF020617.toInt())
            }
        }
    }

    private fun getFullText(): String {
        val sb = StringBuilder()
        for (t in tokens) {
            when (t) {
                "\n" -> sb.append('\n')
                ".", "," -> sb.append(t)
                else -> {
                    if (sb.isNotEmpty() && sb.last() != '\n' && sb.last() != ' ') {
                        sb.append(' ')
                    }
                    sb.append(t)
                }
            }
        }
        return sb.toString()
    }

    private fun syncTokensFromEditor() {
        val raw = (etContent.text?.toString() ?: "").replace("\r\n", "\n")
        if (raw.isBlank() && !raw.contains('\n')) {
            tokens = mutableListOf()
            updateStats()
            return
        }
        val next = mutableListOf<String>()
        val lines = raw.split('\n')
        for (l in lines.indices) {
            if (l > 0) next.add("\n")
            val words = lines[l].trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            next.addAll(words)
        }
        tokens = next
        updateStats()
    }

    private fun updateStats() {
        val currentText = (etContent.text?.toString() ?: "").trim()
        val count = if (currentText.isEmpty()) 0 else currentText.split(Regex("\\s+")).filter { it.isNotEmpty() }.size
        tvWordCount.text = "Số từ: $count"
    }

    private fun renderEditor(moveCaret: Boolean) {
        val committed = getFullText()
        isSyncingEditor = true
        pushTextToOverlay(etContent.text?.toString() ?: ""); etContent.setText(committed)
        if (moveCaret) {
            etContent.setSelection(committed.length)
        }
        isSyncingEditor = false
        updateStats()
    }

    private fun deleteLastWord(silentIfEmpty: Boolean): Boolean {
        while (tokens.isNotEmpty() && tokens.last() == "\n") {
            tokens.removeAt(tokens.lastIndex)
        }
        if (tokens.isNotEmpty()) {
            val removed = tokens.removeAt(tokens.lastIndex)
            undoStack.addLast(removed)
            setActionFeedback("Đã xóa 1 từ cuối")
            renderEditor(true)
            return true
        }
        if (!silentIfEmpty) {
            setActionFeedback("Không còn từ nào để xóa")
        }
        renderEditor(true)
        return false
    }

    private fun undoLastDelete(): Boolean {
        if (undoStack.isNotEmpty()) {
            val restored = undoStack.removeLast()
            tokens.add(restored)
            setActionFeedback("Đã hoàn tác từ \"$restored\"")
            renderEditor(true)
            return true
        }
        setActionFeedback("Không có thao tác xóa nào để hoàn tác")
        renderEditor(true)
        return false
    }

    private fun clearAllText() {
        clearGeneration += 1
        tokens = mutableListOf()
        undoStack.clear()
        committedInterimWords = emptyList()
        renderEditor(false)
        setActionFeedback("Đã xóa tất cả")

        if (isListening && !manualStop) {
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
        }
    }

    private fun copyTextToClipboard(text: String): Boolean {
        if (text.isEmpty()) return false
        return try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("VoiceText", text))
            clearAllText()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun openGeminiFlow() {
        manualStop = true
        committedInterimWords = emptyList()
        mainHandler.removeCallbacksAndMessages(null)
        try {
            speechRecognizer?.stopListening()
        } catch (_: Exception) {
        }
        updateListeningUI(false)
        renderEditor(false)

        val content = (etContent.text?.toString() ?: getFullText()).trim()
        val copied = copyTextToClipboard(content)
        setActionFeedback(if (copied) "Đã sao chép & mở Gemini" else "Mở Gemini")
        if (copied) {
            Toast.makeText(this, "Đã sao chép nội dung", Toast.LENGTH_SHORT).show()
        }

        val geminiIntent = packageManager.getLaunchIntentForPackage("com.google.android.apps.bard")
        if (geminiIntent != null) {
            startActivity(geminiIntent)
        } else {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://gemini.google.com/app")))
        }
    }

    private fun appendNormalWords(wordsArray: List<String>) {
        if (wordsArray.isEmpty()) return

        var i = 0
        while (i < wordsArray.size) {
            val word = wordsArray[i]
            val norm = word.lowercase().replace(Regex("[.,!?;:]+$"), "")
            val nextWord = if (i + 1 < wordsArray.size) wordsArray[i + 1] else ""
            val nextNorm = nextWord.lowercase().replace(Regex("[.,!?;:]+$"), "")

            if ((norm == "hoàn" && nextNorm == "tác") || (norm == "khôi" && nextNorm == "phục")) {
                i += 1
                undoLastDelete()
                i += 1
                continue
            }

            if (norm == "xóa" || norm == "xoá" || (norm == "quần" && nextNorm == "đùi")) {
                if (norm == "quần" && nextNorm == "đùi") {
                    i += 1
                }
                deleteLastWord(true)
                i += 1
                continue
            }

            if (norm == "chấm") {
                tokens.add(".")
                i += 1
                continue
            }
            if (norm == "phẩy") {
                tokens.add(",")
                i += 1
                continue
            }
            if (norm == "xuống" && nextNorm == "dòng") {
                i += 1
                tokens.add("\n")
                i += 1
                continue
            }

            tokens.add(word)
            i += 1
        }

        renderEditor(true)
    }

    private fun processTranscriptStream(rawText: String, isFinalResult: Boolean) {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return

        // 1) Lệnh mở Gemini ("đưa lên" hoặc "quần què") ở cuối
        val geminiMatch = Regex("^(.*?)(?:\\s|^)(?:đưa\\s+lên|quần\\s+què)[.,!?;:\\s]*$", RegexOption.IGNORE_CASE).find(cleaned)
        if (geminiMatch != null) {
            val beforeGemini = (geminiMatch.groups[1]?.value ?: "").trim()
            if (beforeGemini.isNotEmpty()) {
                processTranscriptStream(beforeGemini, true)
            }
            committedInterimWords = emptyList()
            openGeminiFlow()
            return
        }

        // 2) Lệnh xóa tất cả
        val clearAllRegex = Regex("^(?:.*?)(?:\\s|^)(?:xóa|xoá)\\s+(?:tất\\s+cả|hết)[.,!?;:\\s]*$", RegexOption.IGNORE_CASE)
        if (clearAllRegex.containsMatchIn(cleaned)) {
            clearAllText()
            return
        }

        val words = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        var commonPrefixLen = 0
        while (
            commonPrefixLen < committedInterimWords.size &&
            commonPrefixLen < words.size &&
            committedInterimWords[commonPrefixLen].equals(words[commonPrefixLen], ignoreCase = true)
        ) {
            commonPrefixLen++
        }

        val outdatedCount = committedInterimWords.size - commonPrefixLen
        if (outdatedCount > 0) {
            var removedNormal = 0
            while (tokens.isNotEmpty() && removedNormal < outdatedCount) {
                val popped = tokens.removeAt(tokens.lastIndex)
                if (popped != "\n") {
                    removedNormal++
                }
            }
        }

        var wordsToCommitNow = words.subList(commonPrefixLen, words.size)
        var heldCount = 0
        if (!isFinalResult && wordsToCommitNow.isNotEmpty()) {
            val tailNorm = wordsToCommitNow.last().lowercase().replace(Regex("[.,!?;:]+$"), "")
            if (tailNorm == "quần" || tailNorm == "hoàn" || tailNorm == "khôi" || tailNorm == "xuống" || tailNorm == "đưa") {
                heldCount = 1
                wordsToCommitNow = wordsToCommitNow.subList(0, wordsToCommitNow.size - 1)
            }
        }

        val effectiveCount = (words.size - heldCount).coerceAtLeast(0)
        committedInterimWords = if (isFinalResult) {
            emptyList()
        } else {
            words.subList(0, effectiveCount)
        }

        if (wordsToCommitNow.isNotEmpty()) {
            appendNormalWords(wordsToCommitNow)
        } else if (outdatedCount > 0) {
            renderEditor(true)
        }
    }

    private fun createRecognizer(): SpeechRecognizer {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        val rec = SpeechRecognizer.createSpeechRecognizer(this)
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                activeSessionGen = clearGeneration
                committedInterimWords = emptyList()
                showNotice(null)
                updateListeningUI(true)
            }

            override fun onBeginningOfSpeech() {
                committedInterimWords = emptyList()
            }

            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                committedInterimWords = emptyList()
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    manualStop = true
                    updateListeningUI(false)
                    showNotice("Ứng dụng chưa có quyền Micro. Hãy cấp quyền Micro trong Cài đặt.")
                    return
                }
                if (!manualStop) {
                    mainHandler.postDelayed({
                        if (!manualStop) startListening()
                    }, 250L)
                } else {
                    updateListeningUI(false)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (activeSessionGen != clearGeneration) return
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (matches.isNullOrEmpty()) return
                val text = matches[0].trim()
                if (text.isNotEmpty()) {
                    processTranscriptStream(text, false)
                }
            }

            override fun onResults(results: Bundle?) {
                if (activeSessionGen != clearGeneration) return
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val text = matches[0].trim()
                    if (text.isNotEmpty()) {
                        processTranscriptStream(text, true)
                    }
                }
                committedInterimWords = emptyList()
                if (!manualStop) {
                    mainHandler.postDelayed({
                        if (!manualStop) startListening()
                    }, 180L)
                } else {
                    updateListeningUI(false)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        speechRecognizer = rec
        return rec
    }

    private fun startListening() {
        manualStop = false
        committedInterimWords = emptyList()
        mainHandler.removeCallbacksAndMessages(null)

        val rec = createRecognizer()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            rec.startListening(intent)
        } catch (e: Exception) {
            showNotice("Không thể khởi động micro: ${e.message}")
            updateListeningUI(false)
        }
    }

    private fun stopListeningManual() {
        manualStop = true
        committedInterimWords = emptyList()
        mainHandler.removeCallbacksAndMessages(null)
        try {
            speechRecognizer?.cancel()
        } catch (_: Exception) {
        }
        updateListeningUI(false)
        renderEditor(false)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else {
            showNotice("Bạn cần cấp quyền Micro để đọc giọng nói.")
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(clearOverlayReceiver) } catch (_: Exception) {}

        super.onDestroy()
        stopListeningManual()
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
    }

    private val reqOverlayPermission = 1001
    private var pendingOverlayText = ""

    fun ensureOverlayAndStart(textToShow: String = "") {
        pendingOverlayText = textToShow
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
            !android.provider.Settings.canDrawOverlays(this)
        ) {
            val intent = android.content.Intent(
                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:$packageName")
            )
            startActivityForResult(intent, reqOverlayPermission)
            return
        }
        startOverlayService(pendingOverlayText)
    }

    private fun startOverlayService(textToShow: String) {
        val svc = android.content.Intent(this, FloatingOverlayService::class.java).apply {
            putExtra(FloatingOverlayService.EXTRA_TEXT, textToShow)
        }
        startService(svc)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqOverlayPermission) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
                android.provider.Settings.canDrawOverlays(this)
            ) {
                startOverlayService(pendingOverlayText)
            } else {
                android.widget.Toast.makeText(
                    this,
                    "Chưa cấp quyền hiển thị trên ứng dụng khác",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun consumeStartMicIntent(srcIntent: android.content.Intent?) {
        if (srcIntent?.getBooleanExtra("extra_start_mic", false) == true) {
            srcIntent.removeExtra("extra_start_mic")
            if (!isListening) {
                ensurePermissionAndStart()
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent?) {
        handleClearFromOverlay(intent)
        super.onNewIntent(intent)
        setIntent(intent)
        consumeStartMicIntent(intent)
    }

    private fun pushTextToOverlay(text: String) {
        if (!android.provider.Settings.canDrawOverlays(this)) return
        val i = android.content.Intent(this, FloatingOverlayService::class.java).apply {
            action = FloatingOverlayService.ACTION_UPDATE_TEXT
            putExtra(FloatingOverlayService.EXTRA_TEXT, text)
        }
        startService(i)
    }

    private fun handleClearFromOverlay(srcIntent: android.content.Intent?) {
        if (srcIntent?.action == FloatingOverlayService.ACTION_CLEAR_TEXT) {
            try { stopListeningManual() } catch (_: Exception) {}
            try { clearAllText() } catch (_: Exception) {
                etContent?.setText("")
            }
            srcIntent.action = null
        }
    }
}
