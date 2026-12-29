package com.example.voicetogemini

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NotesActivity : Activity(), TextToSpeech.OnInitListener {
    private var bgmPlayer: android.media.MediaPlayer? = null
    private var bgmEnabled = false
    private var bgmVolume = 20
    private var bgmUriStr: String? = null
    private val bgmPrefs by lazy { getSharedPreferences("notes_bgm_prefs", MODE_PRIVATE) }
    private val pickBgmRequestCode = 9401

    private fun applyPreviewStyle() {
        etContent.setTextColor(Color.parseColor(selectedColor)); etContent.textSize = selectedFontSp.toFloat()
        applyTypeface(etContent, selectedFontIndex)
        etContent.setShadowLayer(if (cbGlow.isChecked) 8f else 0f, 0f, 0f, if (cbGlow.isChecked) Color.parseColor("#F9A8D4") else Color.TRANSPARENT)
    }

    private fun speakNote(text: String) {
        if (!ttsReady) return
        lastSpokenText = text
        uiHandler.removeCallbacksAndMessages("tts_loop")
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                if (utteranceId == "note_speak" && loopTts && lastSpokenText.isNotEmpty()) {
                    uiHandler.postAtTime({
                        if (loopTts && ttsReady) {
                            tts?.setSpeechRate(ttsSpeed)
                            tts?.speak(lastSpokenText, TextToSpeech.QUEUE_FLUSH, null, "note_speak")
                        }
                    }, "tts_loop", android.os.SystemClock.uptimeMillis() + 600L)
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {}
        })
        tts?.setSpeechRate(ttsSpeed)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "note_speak")
    }

    private fun exportAudioWav(id: String, text: String) {
        if (!ttsReady) return
        tts?.setSpeechRate(ttsSpeed)
        val tmpFile = File(cacheDir, "note_$id.wav")
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                runOnUiThread { Toast.makeText(this@NotesActivity, "Đã tải về: ${saveWavToDownloads(tmpFile, "voicetogemini_$id.wav") ?: tmpFile.absolutePath}", Toast.LENGTH_LONG).show() }
            }
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) {}
        })
        tts?.synthesizeToFile(text, null, tmpFile, "tts_$id")
    }

    private fun saveWavToDownloads(src: File, fileName: String): String? {
        if (!src.exists()) return null
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName); put(MediaStore.Downloads.MIME_TYPE, "audio/wav")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/VoiceToGemini")
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                contentResolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } }
                "Download/VoiceToGemini/$fileName"
            } else {
                val dst = File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VoiceToGemini").apply { mkdirs() }, fileName)
                src.copyTo(dst, overwrite = true); dst.absolutePath
            }
        } catch (_: Exception) { null }
    }

    private fun loadNotes() {
        notes.clear()
        try {
            val arr = JSONArray(getSharedPreferences(prefsName, Context.MODE_PRIVATE).getString(prefsKey, "[]") ?: "[]")
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { notes.add(it) }
        } catch (_: Exception) {}
    }

    private fun saveNotes() {
        val arr = JSONArray(); notes.forEach { arr.put(it) }
        getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().putString(prefsKey, arr.toString()).apply()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun renderNotes() {
        val q = etSearch.text.toString().trim().lowercase()
        val filtered = notes.filter {
            (selectedFilter == "Tất cả" || it.optString("topic", "Ghi chú") == selectedFilter) &&
                (q.isEmpty() || it.optString("content").lowercase().contains(q) || it.optString("topic").lowercase().contains(q))
        }.sortedByDescending { it.optBoolean("pinned", false) }
        llContainer.removeAllViews()
        for (item in filtered) {
            val pinned = item.optBoolean("pinned", false)
            val content = item.optString("content")
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(14))
                background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Color.WHITE); setStroke(dp(if (pinned) 2 else 1), Color.parseColor(if (pinned) "#EC4899" else "#FBCFE8")) }
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
                setOnClickListener { startEditNote(item) }
            }
            val headerRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = (if (pinned) "📌 " else "") + item.optString("topic", "Ghi chú")
                    setTextColor(Color.parseColor("#DB2777"))
                    textSize = 12f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(Button(context).apply {
                    tag = "btnHeartRead"
                    text = "🔊 Đọc"
                    isAllCaps = false
                    textSize = 11f
                    setTextColor(Color.WHITE)
                    backgroundTintList = ColorStateList.valueOf(Color.parseColor("#EC4899"))
                    minimumWidth = 0
                    minWidth = 0
                    setPadding(dp(10), 0, dp(10), 0)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(30)).apply { marginEnd = dp(6) }
                    setOnClickListener { speakNote(content) }
                })
                addView(TextView(context).apply {
                    text = item.optString("time", "")
                    setTextColor(Color.parseColor("#6B7280"))
                    textSize = 12f
                })
            }
            card.addView(headerRow)
            if (false) card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(TextView(context).apply { text = (if (pinned) "📌 " else "") + item.optString("topic", "Ghi chú"); setTextColor(Color.parseColor("#DB2777")); textSize = 12f; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) })
                addView(TextView(context).apply { text = item.optString("time", ""); setTextColor(Color.parseColor("#6B7280")); textSize = 12f })
            })
            card.addView(TextView(this).apply {
                val baseColor = runCatching { Color.parseColor(item.optString("color", "#EC4899")) }.getOrDefault(Color.parseColor("#EC4899"))
                val spSize = item.optInt("fontSp", 20)
                text = formatStudySpannable(content, spSize, baseColor)
                textSize = spSize.toFloat()
                applyTypeface(this, item.optInt("fontIndex", 0))
                if (item.optBoolean("glow", true)) setShadowLayer(6f, 0f, 0f, Color.parseColor("#F9A8D4"))
                setPadding(0, dp(8), 0, dp(10))
            })
            val lp = LinearLayout.LayoutParams(0, dp(36), 1f)
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(Button(context).apply { text = "Đọc"; isAllCaps = false; textSize = 11f; setTextColor(Color.WHITE); backgroundTintList = ColorStateList.valueOf(Color.parseColor("#EC4899")); layoutParams = LinearLayout.LayoutParams(lp).apply { marginEnd = dp(2) }; setOnClickListener { speakNote(content) } })
                addView(Button(context).apply { text = "Tải WAV"; isAllCaps = false; textSize = 11f; setTextColor(Color.parseColor("#9D174D")); backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FCE7F3")); layoutParams = LinearLayout.LayoutParams(lp).apply { marginStart = dp(2); marginEnd = dp(2) }; setOnClickListener { exportAudioWav(item.optString("id", "note"), content) } })
                addView(Button(context).apply { text = if (pinned) "Bỏ ghim" else "Ghim"; isAllCaps = false; textSize = 11f; setTextColor(Color.parseColor("#9D174D")); backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FDF2F8")); layoutParams = LinearLayout.LayoutParams(lp).apply { marginStart = dp(2); marginEnd = dp(2) }; setOnClickListener { item.put("pinned", !pinned); saveNotes(); renderNotes() } })
                addView(Button(context).apply { text = "Chép"; isAllCaps = false; textSize = 11f; setTextColor(Color.parseColor("#BE185D")); backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FDF2F8")); layoutParams = LinearLayout.LayoutParams(lp).apply { marginStart = dp(2); marginEnd = dp(2) }; setOnClickListener { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("note", content)); Toast.makeText(this@NotesActivity, "Đã sao chép", Toast.LENGTH_SHORT).show() } })
                addView(Button(context).apply { text = "Xóa"; isAllCaps = false; textSize = 11f; setTextColor(Color.parseColor("#BE185D")); backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FDF2F8")); layoutParams = LinearLayout.LayoutParams(lp).apply { marginStart = dp(2) }; setOnClickListener { lastDeletedIndex = notes.indexOf(item); lastDeleted = item; notes.remove(item); saveNotes(); renderNotes(); llUndoBar.visibility = View.VISIBLE; uiHandler.removeCallbacks(hideUndoRunnable); uiHandler.postDelayed(hideUndoRunnable, 5000) } })
            })
            llContainer.addView(card)
        }
    }

    override fun onDestroy() { uiHandler.removeCallbacks(hideUndoRunnable); tts?.stop(); tts?.shutdown(); super.onDestroy() }

    private fun popupPrefs() = getSharedPreferences("popup_prefs", android.content.Context.MODE_PRIVATE)
    private fun isPopupEnabled(): Boolean = popupPrefs().getBoolean("popup_enabled", true)
    private fun setPopupEnabled(enabled: Boolean) {
        popupPrefs().edit().putBoolean("popup_enabled", enabled).apply()
    }

private fun parseNoteAlarmMillis(text: String): Long? {
        val regex = Regex("""\b([01]?\\d|2[0-3])\\s*(?:h|g|:)\\s*([0-5]\\d)?\b""", RegexOption.IGNORE_CASE)
        val m = regex.find(text) ?: return null
        val hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].ifEmpty { "0" }.toInt()
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, minute)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(java.util.Calendar.DAY_OF_YEAR, 1)
            }
        }
        return cal.timeInMillis
    }

private fun scheduleNoteAlarm(noteText: String) {
    val triggerAt = parseNoteAlarmMillis(noteText) ?: return
    val alarmManager = getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager
    val reqCode = (noteText.hashCode() and 0x7fffffff)
    val intent = android.content.Intent(this, NoteAlarmReceiver::class.java).apply {
        putExtra("note_text", noteText)
        putExtra("note_id", reqCode)
    }
    val pi = android.app.PendingIntent.getBroadcast(
        this,
        reqCode,
        intent,
        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
    )
    try {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            alarmManager.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } else {
            alarmManager.setExact(android.app.AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
        val fmt = java.text.SimpleDateFormat("HH:mm dd/MM", java.util.Locale.getDefault())
        android.widget.Toast.makeText(this, "Đã hẹn báo thức lúc ${fmt.format(java.util.Date(triggerAt))}", android.widget.Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        alarmManager.set(android.app.AlarmManager.RTC_WAKEUP, triggerAt, pi)
    }
}


    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == pickBgmRequestCode && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {}
            bgmUriStr = uri.toString()
            bgmPrefs.edit().putString("bgm_uri", bgmUriStr).apply()
            bgmEnabled = true
            bgmPrefs.edit().putBoolean("bgm_enabled", true).apply()
            updateBgmUi()
            startBgmPlayback()
        }
    }

    private fun initBgmControls() {
        bgmEnabled = bgmPrefs.getBoolean("bgm_enabled", false)
        bgmVolume = bgmPrefs.getInt("bgm_volume", 20).coerceIn(0, 100)
        bgmUriStr = bgmPrefs.getString("bgm_uri", null)

        val btnToggle = findViewById<android.widget.Button?>(R.id.btnToggleBgm)
        val btnPick = findViewById<android.widget.Button?>(R.id.btnPickBgm)
        val seekVol = findViewById<android.widget.SeekBar?>(R.id.sbBgmVolume)

        seekVol?.max = 100
        seekVol?.progress = bgmVolume
        updateBgmUi()

        btnToggle?.setOnClickListener {
            bgmEnabled = !bgmEnabled
            bgmPrefs.edit().putBoolean("bgm_enabled", bgmEnabled).apply()
            updateBgmUi()
            if (bgmEnabled) startBgmPlayback() else pauseBgmPlayback()
        }

        btnPick?.setOnClickListener {
            val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(android.content.Intent.CATEGORY_OPENABLE)
                type = "audio/*"
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            startActivityForResult(intent, pickBgmRequestCode)
        }

        seekVol?.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                bgmVolume = progress.coerceIn(0, 100)
                bgmPrefs.edit().putInt("bgm_volume", bgmVolume).apply()
                applyBgmVolume()
                updateBgmUi()
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })

        if (bgmEnabled) startBgmPlayback()
    }

    private fun updateBgmUi() {
        findViewById<android.widget.Button?>(R.id.btnToggleBgm)?.text =
            if (bgmEnabled) "Nhạc nền: Bật" else "Nhạc nền: Tắt"
        findViewById<android.widget.TextView?>(R.id.tvBgmVolLabel)?.text = "$bgmVolume%"
    }

    private fun applyBgmVolume() {
        val v = (bgmVolume / 100f).coerceIn(0f, 1f)
        bgmPlayer?.setVolume(v, v)
    }

    private fun startBgmPlayback() {
        val rawUri = bgmUriStr
        if (rawUri.isNullOrBlank()) {
            android.widget.Toast.makeText(this, "Hãy bấm Chọn nhạc", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        try {
            releaseBgmPlayback()
            val uri = android.net.Uri.parse(rawUri)
            bgmPlayer = android.media.MediaPlayer().apply {
                setDataSource(this@NotesActivity, uri)
                isLooping = true
                prepare()
                applyBgmVolume()
                start()
            }
        } catch (_: Exception) {
            android.widget.Toast.makeText(this, "Không mở được file nhạc đã chọn", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun pauseBgmPlayback() {
        if (bgmPlayer?.isPlaying == true) bgmPlayer?.pause()
    }

    private fun releaseBgmPlayback() {
        try {
            bgmPlayer?.stop()
            bgmPlayer?.release()
        } catch (_: Exception) {}
        bgmPlayer = null
    }

}
