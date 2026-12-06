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
    private var isListening = false
    private var baseTextBeforeUtterance = ""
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
            if (isListening) stopListening() else startListening()
        }
    }

    private fun initSpeechRecognizer() {
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                baseTextBeforeUtterance = etContent.text.toString().trim()
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (isListening) {
                    mainHandler.postDelayed({
                        if (isListening) startListening()
                    }, 100)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val partialText = matches[0].trim()
                    if (partialText.isNotEmpty() && !isCommand(partialText.lowercase())) {
                        val preview = if (baseTextBeforeUtterance.isEmpty()) {
                            partialText
                        } else {
                            "$baseTextBeforeUtterance $partialText"
                        }
                        etContent.setText(preview)
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    handleVoiceCommand(matches[0])
                }
                if (isListening) {
                    mainHandler.postDelayed({
                        if (isListening) startListening()
                    }, 80)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun isCommand(lowerText: String): Boolean {
        return lowerText == "xóa" ||
            lowerText == "xoá" ||
            lowerText == "xóa tất cả" ||
            lowerText == "xoá tất cả" ||
            lowerText == "đưa lên"
    }

    private fun handleVoiceCommand(spokenText: String) {
        val cleanText = spokenText.trim()
        val lowerText = cleanText.lowercase()

        when {
            lowerText == "xóa tất cả" || lowerText == "xoá tất cả" -> {
                etContent.setText("")
            }
            lowerText == "xóa" || lowerText == "xoá" -> {
                val currentText = baseTextBeforeUtterance
                if (currentText.isNotEmpty()) {
                    val lastSpace = currentText.lastIndexOf(' ')
                    val updated = if (lastSpace > 0) currentText.substring(0, lastSpace) else ""
                    etContent.setText(updated)
                    etContent.setSelection(updated.length)
                } else {
                    etContent.setText("")
                }
            }
            lowerText == "đưa lên" -> {
                etContent.setText(baseTextBeforeUtterance)
                etContent.setSelection(baseTextBeforeUtterance.length)
                copyAndOpenGemini(baseTextBeforeUtterance)
            }
            else -> {
                val updated = if (baseTextBeforeUtterance.isEmpty()) {
                    cleanText
                } else {
                    "$baseTextBeforeUtterance $cleanText"
                }
                etContent.setText(updated)
                etContent.setSelection(updated.length)
            }
        }
    }

    private fun copyAndOpenGemini(text: String) {
        if (text.isEmpty()) {
            Toast.makeText(this, "Chưa có nội dung để sao chép", Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("VoiceText", text))
        Toast.makeText(this, "Đã sao chép!", Toast.LENGTH_SHORT).show()

        stopListening()
        val geminiIntent = packageManager.getLaunchIntentForPackage("com.google.android.apps.bard")
        if (geminiIntent != null) {
            startActivity(geminiIntent)
        } else {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://gemini.google.com")))
        }
    }

    private fun startListening() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 400L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 300L)
        }
        isListening = true
        btnToggleMic.text = "Đang nghe (Nhấn để tạm dừng)"
        try {
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            initSpeechRecognizer()
            speechRecognizer?.startListening(intent)
        }
    }

    private fun stopListening() {
        isListening = false
        mainHandler.removeCallbacksAndMessages(null)
        btnToggleMic.text = "Đã dừng (Nhấn để tiếp tục nói)"
        speechRecognizer?.stopListening()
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
        speechRecognizer?.destroy()
    }
}
