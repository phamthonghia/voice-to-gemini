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
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    private lateinit var etContent: EditText
    private lateinit var btnToggleMic: Button
    private var speechRecognizer: SpeechRecognizer? = null
    private var shouldListen = false
    private var isEngineActive = false
    private var isFinalizing = false
    private var baseTextBeforeUtterance = ""
    private var lastPartialText = ""
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etContent = findViewById(R.id.etContent)
        btnToggleMic = findViewById(R.id.btnToggleMic)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        } else {
            initSpeechRecognizer()
            startListening()
        }

        btnToggleMic.setOnClickListener {
            if (shouldListen) {
                stopListening()
            } else {
                startListening()
            }
        }
    }

    private fun initSpeechRecognizer() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                runOnUiThread {
                    isEngineActive = true
                    isFinalizing = false
                    lastPartialText = ""
                    baseTextBeforeUtterance = etContent.text.toString().trim()
                    btnToggleMic.text = "🎤 Đang nghe... (Nhấn để dừng)"
                }
            }

            override fun onBeginningOfSpeech() {
                runOnUiThread {
                    btnToggleMic.text = "🗣️ Đang nói..."
                }
            }

            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                runOnUiThread {
                    isFinalizing = true
                    btnToggleMic.text = "⏳ Đang hiện chữ..."
                }
            }

            override fun onError(error: Int) {
                runOnUiThread {
                    isEngineActive = false
                    isFinalizing = false
                    if (lastPartialText.isNotEmpty() && detectCommand(normalizeCommandText(lastPartialText)) == null) {
                        val committed = if (baseTextBeforeUtterance.isEmpty()) {
                            lastPartialText
                        } else {
                            "$baseTextBeforeUtterance $lastPartialText"
                        }
                        etContent.setText(committed)
                        etContent.setSelection(committed.length)
                        baseTextBeforeUtterance = committed
                        lastPartialText = ""
                    }

                    if (shouldListen) {
                        val delay = when (error) {
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 600L
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 250L
                            else -> 450L
                        }
                        if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) {
                            initSpeechRecognizer()
                        }
                        scheduleRestart(delay)
                    }
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (isFinalizing) return
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val partialText = matches[0].trim()
                    if (partialText.isNotEmpty() && partialText != lastPartialText) {
                        lastPartialText = partialText
                        runOnUiThread {
                            val normalizedPartial = normalizeCommandText(partialText)
                            if (detectCommand(normalizedPartial) == null) {
                                val preview = if (baseTextBeforeUtterance.isEmpty()) {
                                    partialText
                                } else {
                                    "$baseTextBeforeUtterance $partialText"
                                }
                                etContent.setText(preview)
                                etContent.setSelection(preview.length)
                            }
                        }
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                runOnUiThread {
                    isEngineActive = false
                    isFinalizing = false
                    lastPartialText = ""
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        handleVoiceCommand(matches[0])
                    }
                    if (shouldListen) {
                        scheduleRestart(300L)
                    }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (shouldListen && !isEngineActive) {
                startListening()
            }
        }, delayMs)
    }

    private fun normalizeCommandText(input: String): String {
        return input.lowercase()
            .replace(Regex("[.,!?;:\"'()\\[\\]{}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun detectCommand(normalized: String): String? {
        if (normalized.isEmpty()) return null
        return when {
            normalized == "xóa tất cả" || normalized == "xoá tất cả" ||
                normalized.endsWith(" xóa tất cả") || normalized.endsWith(" xoá tất cả") -> "CLEAR_ALL"

            normalized == "đưa lên" || normalized.endsWith(" đưa lên") -> "SEND_GEMINI"

            normalized == "xóa" || normalized == "xoá" ||
                normalized.endsWith(" xóa") || normalized.endsWith(" xoá") -> "DELETE_WORD"

            else -> null
        }
    }

    private fun handleVoiceCommand(spokenText: String) {
        val cleanText = spokenText.trim()
        val normalized = normalizeCommandText(cleanText)
        val command = detectCommand(normalized)

        when (command) {
            "CLEAR_ALL" -> {
                etContent.setText("")
                baseTextBeforeUtterance = ""
                Toast.makeText(this, "Đã xóa tất cả", Toast.LENGTH_SHORT).show()
            }

            "DELETE_WORD" -> {
                val currentText = baseTextBeforeUtterance
                val updated = if (currentText.isNotEmpty()) {
                    val lastSpace = currentText.lastIndexOf(' ')
                    if (lastSpace > 0) currentText.substring(0, lastSpace) else ""
                } else {
                    ""
                }
                etContent.setText(updated)
                etContent.setSelection(updated.length)
                baseTextBeforeUtterance = updated
                Toast.makeText(this, "Đã xóa 1 từ", Toast.LENGTH_SHORT).show()
            }

            "SEND_GEMINI" -> {
                val textToCopy = if (baseTextBeforeUtterance.isNotEmpty()) {
                    baseTextBeforeUtterance
                } else {
                    etContent.text.toString().trim()
                }
                etContent.setText(textToCopy)
                etContent.setSelection(textToCopy.length)
                copyAndOpenGemini(textToCopy)
            }

            else -> {
                if (cleanText.isNotEmpty()) {
                    val updated = if (baseTextBeforeUtterance.isEmpty()) {
                        cleanText
                    } else {
                        "$baseTextBeforeUtterance $cleanText"
                    }
                    etContent.setText(updated)
                    etContent.setSelection(updated.length)
                    baseTextBeforeUtterance = updated
                }
            }
        }
    }

    private fun copyAndOpenGemini(text: String) {
        if (text.isNotEmpty()) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("VoiceText", text))
            Toast.makeText(this, "Đã sao chép & mở Gemini", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Mở Gemini (chưa có chữ để chép)", Toast.LENGTH_SHORT).show()
        }

        stopListening()
        val geminiIntent = packageManager.getLaunchIntentForPackage("com.google.android.apps.bard")
        if (geminiIntent != null) {
            startActivity(geminiIntent)
        } else {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://gemini.google.com")))
        }
    }

    private fun startListening() {
        shouldListen = true
        if (isEngineActive) return

        if (speechRecognizer == null) {
            initSpeechRecognizer()
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        btnToggleMic.text = "Đang bật micro..."
        try {
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            isEngineActive = false
            initSpeechRecognizer()
            try {
                speechRecognizer?.startListening(intent)
            } catch (_: Exception) {
                btnToggleMic.text = "Lỗi micro (Nhấn để thử lại)"
            }
        }
    }

    private fun stopListening() {
        shouldListen = false
        isEngineActive = false
        isFinalizing = false
        mainHandler.removeCallbacksAndMessages(null)
        btnToggleMic.text = "Đã dừng (Nhấn để nói tiếp)"
        try {
            speechRecognizer?.cancel()
        } catch (_: Exception) {
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            initSpeechRecognizer()
            startListening()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopListening()
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
    }
}
