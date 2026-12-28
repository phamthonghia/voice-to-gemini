package com.example.voicetogemini

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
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

    private val prefsName = "savelenh_notes_prefs"
    private val prefsKey = "notes_json"

    private lateinit var etContent: EditText
    private lateinit var etSearch: EditText
    private lateinit var spFont: Spinner
    private lateinit var spTopic: Spinner
    private lateinit var sbFontSize: SeekBar
    private lateinit var tvFontSizeLabel: TextView
    private lateinit var cbGlow: CheckBox
    private lateinit var llColors: LinearLayout
    private lateinit var llContainer: LinearLayout

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val palette = listOf("#EC4899", "#7E22CE", "#D97706", "#0F766E", "#2563EB", "#271B24")
    private var selectedColor = "#EC4899"
    private var selectedFontIndex = 0
    private var selectedFontSp = 22

    private val notes = mutableListOf<JSONObject>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_notes)
        } catch (e: Exception) {
            Toast.makeText(this, "Lỗi mở Ghi chú: ${e.message}", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        tts = TextToSpeech(this, this)

        etContent = findViewById(R.id.etNoteContent)
        etSearch = findViewById(R.id.etSearchNote)
        spFont = findViewById(R.id.spFont)
        spTopic = findViewById(R.id.spTopic)
        sbFontSize = findViewById(R.id.sbFontSize)
        tvFontSizeLabel = findViewById(R.id.tvFontSizeLabel)
        cbGlow = findViewById(R.id.cbGlow)
        llColors = findViewById(R.id.llColors)
        llContainer = findViewById(R.id.llNotesContainer)

        findViewById<Button>(R.id.btnBackMain).setOnClickListener { finish() }

        val fonts = listOf("Mặc định", "Thư pháp (Serif Italic)", "Code (Monospace)")
        spFont.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, fonts)
        spFont.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                selectedFontIndex = position
                applyPreviewStyle()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val topics = listOf("Kỷ Niệm", "Ghi chú", "Lệnh")
        spTopic.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, topics)

        sbFontSize.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                selectedFontSp = 16 + progress
                tvFontSizeLabel.text = "${selectedFontSp}sp"
                applyPreviewStyle()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        cbGlow.setOnCheckedChangeListener { _, _ -> applyPreviewStyle() }
        buildColorPicker()
        applyPreviewStyle()

        findViewById<Button>(R.id.btnSaveNote).setOnClickListener {
            val content = etContent.text.toString().trim()
            if (content.isEmpty()) {
                Toast.makeText(this, "Nhập nội dung trước khi lưu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val now = SimpleDateFormat("HH:mm:ss d/M/yyyy", Locale.getDefault()).format(Date())
            val item = JSONObject().apply {
                put("id", System.currentTimeMillis().toString())
                put("topic", spTopic.selectedItem?.toString() ?: "Kỷ Niệm")
                put("time", now)
                put("content", content)
                put("color", selectedColor)
                put("fontIndex", selectedFontIndex)
                put("fontSp", selectedFontSp)
                put("glow", cbGlow.isChecked)
            }
            notes.add(0, item)
            saveNotes()
            etContent.setText("")
            renderNotes()
            Toast.makeText(this, "Đã lưu ghi chú", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnExportJson).setOnClickListener {
            val arr = JSONArray()
            notes.forEach { arr.put(it) }
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("notes_backup", arr.toString(2)))
            Toast.makeText(this, "Đã sao lưu JSON vào clipboard", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnImportJson).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val raw = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
            if (raw.isEmpty()) {
                Toast.makeText(this, "Clipboard chưa có JSON", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                val arr = JSONArray(raw)
                notes.clear()
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { notes.add(it) }
                saveNotes()
                renderNotes()
                Toast.makeText(this, "Đã khôi phục ${notes.size} ghi chú", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, "JSON không hợp lệ", Toast.LENGTH_SHORT).show()
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { renderNotes() }
        })

        loadNotes()
        renderNotes()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale("vi", "VN"))
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.getDefault()
            }
            ttsReady = true
        }
    }

    private fun buildColorPicker() {
        llColors.removeAllViews()
        for (hex in palette) {
            val dot = View(this).apply {
                val size = dp(30)
                layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(8) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor(hex))
                    setStroke(dp(if (hex == selectedColor) 3 else 0), Color.parseColor("#111827"))
                }
                setOnClickListener {
                    selectedColor = hex
                    buildColorPicker()
                    applyPreviewStyle()
                }
            }
            llColors.addView(dot)
        }
    }

    private fun applyTypeface(tv: TextView, idx: Int) {
        when (idx) {
            1 -> tv.setTypeface(Typeface.SERIF, Typeface.ITALIC)
            2 -> tv.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL)
            else -> tv.setTypeface(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
    }

    private fun applyPreviewStyle() {
        etContent.setTextColor(Color.parseColor(selectedColor))
        etContent.textSize = selectedFontSp.toFloat()
        applyTypeface(etContent, selectedFontIndex)
        if (cbGlow.isChecked) {
            etContent.setShadowLayer(8f, 0f, 0f, Color.parseColor("#F9A8D4"))
        } else {
            etContent.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
    }

    private fun speakNote(text: String) {
        if (!ttsReady) {
            Toast.makeText(this, "TTS chưa sẵn sàng", Toast.LENGTH_SHORT).show()
            return
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "note_speak")
    }

    private fun exportAudioWav(id: String, text: String) {
        if (!ttsReady) {
            Toast.makeText(this, "TTS chưa sẵn sàng để xuất âm thanh", Toast.LENGTH_SHORT).show()
            return
        }
        val tmpFile = File(cacheDir, "note_$id.wav")
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                runOnUiThread {
                    val savedPath = saveWavToDownloads(tmpFile, "voicetogemini_$id.wav")
                    val msg = if (savedPath != null) "Đã tải về: $savedPath" else "Đã lưu tạm: ${tmpFile.absolutePath}"
                    Toast.makeText(this@NotesActivity, msg, Toast.LENGTH_LONG).show()
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                runOnUiThread {
                    Toast.makeText(this@NotesActivity, "Lỗi xuất file âm thanh", Toast.LENGTH_SHORT).show()
                }
            }
        })
        tts?.synthesizeToFile(text, null, tmpFile, "tts_$id")
    }

    private fun loadNotes() {
        notes.clear()
        val raw = getSharedPreferences(prefsName, Context.MODE_PRIVATE).getString(prefsKey, "[]") ?: "[]"
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { notes.add(it) }
        } catch (_: Exception) {}
    }

    private fun saveNotes() {
        val arr = JSONArray()
        notes.forEach { arr.put(it) }
        getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().putString(prefsKey, arr.toString()).apply()
    }

    private fun saveWavToDownloads(src: File, fileName: String): String? {
        if (!src.exists()) return null
        return try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, "audio/wav")
                    put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/VoiceToGemini")
                }
                val resolver = contentResolver
                val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    src.inputStream().use { it.copyTo(out) }
                }
                "Download/VoiceToGemini/$fileName"
            } else {
                val dir = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "VoiceToGemini").apply { mkdirs() }
                val dst = File(dir, fileName)
                src.copyTo(dst, overwrite = true)
                dst.absolutePath
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun renderNotes() {
        val q = etSearch.text.toString().trim().lowercase()
        val filtered = notes.filter {
            if (q.isEmpty()) true
            else it.optString("content").lowercase().contains(q) || it.optString("topic").lowercase().contains(q)
        }
        llContainer.removeAllViews()

        for (item in filtered) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.WHITE)
                    setStroke(dp(1), Color.parseColor("#FBCFE8"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }

            val meta = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            meta.addView(TextView(this).apply {
                text = item.optString("topic", "Ghi chú")
                setTextColor(Color.parseColor("#DB2777"))
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            meta.addView(TextView(this).apply {
                text = item.optString("time", "")
                setTextColor(Color.parseColor("#6B7280"))
                textSize = 12f
            })
            card.addView(meta)

            val content = item.optString("content")
            card.addView(TextView(this).apply {
                text = content
                val c = try { Color.parseColor(item.optString("color", "#EC4899")) } catch (_: Exception) { Color.parseColor("#EC4899") }
                setTextColor(c)
                textSize = item.optInt("fontSp", 22).toFloat()
                applyTypeface(this, item.optInt("fontIndex", 0))
                if (item.optBoolean("glow", true)) setShadowLayer(8f, 0f, 0f, Color.parseColor("#F9A8D4"))
                setPadding(0, dp(8), 0, dp(10))
            })

            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val lp = LinearLayout.LayoutParams(0, dp(36), 1f)

            row.addView(Button(this).apply {
                text = "Đọc"
                isAllCaps = false
                textSize = 12f
                setTextColor(Color.WHITE)
                backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#EC4899"))
                layoutParams = LinearLayout.LayoutParams(lp).apply { marginEnd = dp(3) }
                setOnClickListener { speakNote(content) }
            })
            row.addView(Button(this).apply {
                text = "Tải WAV"
                isAllCaps = false
                textSize = 12f
                setTextColor(Color.parseColor("#9D174D"))
                backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FCE7F3"))
                layoutParams = LinearLayout.LayoutParams(lp).apply { marginStart = dp(3); marginEnd = dp(3) }
                setOnClickListener { exportAudioWav(item.optString("id", "note"), content) }
            })
            row.addView(Button(this).apply {
                text = "Sao chép"
                isAllCaps = false
                textSize = 12f
                setTextColor(Color.parseColor("#BE185D"))
                backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FDF2F8"))
                layoutParams = LinearLayout.LayoutParams(lp).apply { marginStart = dp(3); marginEnd = dp(3) }
                setOnClickListener {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("note", content))
                    Toast.makeText(this@NotesActivity, "Đã sao chép", Toast.LENGTH_SHORT).show()
                }
            })
            row.addView(Button(this).apply {
                text = "Xóa"
                isAllCaps = false
                textSize = 12f
                setTextColor(Color.parseColor("#BE185D"))
                backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FDF2F8"))
                layoutParams = LinearLayout.LayoutParams(lp).apply { marginStart = dp(3) }
                setOnClickListener {
                    notes.remove(item)
                    saveNotes()
                    renderNotes()
                }
            })
            card.addView(row)
            llContainer.addView(card)
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
