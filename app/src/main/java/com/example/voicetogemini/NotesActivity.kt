package com.example.voicetogemini

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject

class NotesActivity : AppCompatActivity() {

    private val prefsName = "savelenh_notes_prefs"
    private val prefsKey = "notes_json"

    private lateinit var etTitle: EditText
    private lateinit var etTags: EditText
    private lateinit var etContent: EditText
    private lateinit var etSearch: EditText
    private lateinit var tvCountChip: TextView
    private lateinit var llContainer: LinearLayout

    private val notes = mutableListOf<JSONObject>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { setContentView(R.layout.activity_notes) } catch (e: Exception) { android.widget.Toast.makeText(this, "Lỗi mở Ghi chú: ${e.message}", android.widget.Toast.LENGTH_LONG).show(); finish(); return }

        etTitle = findViewById(R.id.etNoteTitle)
        etTags = findViewById(R.id.etNoteTags)
        etContent = findViewById(R.id.etNoteContent)
        etSearch = findViewById(R.id.etSearchNote)
        tvCountChip = findViewById(R.id.tvCountChip)
        llContainer = findViewById(R.id.llNotesContainer)

        findViewById<Button>(R.id.btnBackMain).setOnClickListener { finish() }

        findViewById<Button>(R.id.btnSaveNote).setOnClickListener {
            val title = etTitle.text.toString().trim()
            val tags = etTags.text.toString().trim()
            val content = etContent.text.toString().trim()
            if (title.isEmpty() && content.isEmpty()) {
                Toast.makeText(this, "Nhập tên hoặc nội dung trước khi lưu", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val item = JSONObject().apply {
                put("id", System.currentTimeMillis().toString())
                put("title", if (title.isEmpty()) "Ghi chú không tên" else title)
                put("tags", tags)
                put("content", content)
                put("pinned", false)
            }
            notes.add(0, item)
            saveNotes()
            etTitle.setText("")
            etTags.setText("")
            etContent.setText("")
            renderNotes()
            Toast.makeText(this, "Đã lưu vào máy", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnExportJson).setOnClickListener {
            val arr = JSONArray()
            notes.forEach { arr.put(it) }
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("savelenh_backup", arr.toString(2)))
            Toast.makeText(this, "Đã sao lưu JSON vào clipboard", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnImportJson).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val raw = cm.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
            if (raw.isEmpty()) {
                Toast.makeText(this, "Clipboard chưa có dữ liệu JSON", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                val arr = JSONArray(raw)
                notes.clear()
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { notes.add(it) }
                }
                saveNotes()
                renderNotes()
                Toast.makeText(this, "Đã khôi phục ${notes.size} mục", Toast.LENGTH_SHORT).show()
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

    private fun loadNotes() {
        notes.clear()
        val raw = getSharedPreferences(prefsName, Context.MODE_PRIVATE).getString(prefsKey, "[]") ?: "[]"
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { notes.add(it) }
            }
        } catch (_: Exception) {}
    }

    private fun saveNotes() {
        val arr = JSONArray()
        notes.forEach { arr.put(it) }
        getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().putString(prefsKey, arr.toString()).apply()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun renderNotes() {
        val q = etSearch.text.toString().trim().lowercase()
        val filtered = notes
            .filter {
                if (q.isEmpty()) true
                else it.optString("title").lowercase().contains(q) ||
                    it.optString("tags").lowercase().contains(q) ||
                    it.optString("content").lowercase().contains(q)
            }
            .sortedByDescending { it.optBoolean("pinned", false) }

        tvCountChip.text = "Tất cả (${filtered.size})"
        llContainer.removeAllViews()

        for (item in filtered) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.WHITE)
                    setStroke(dp(1), Color.parseColor(if (item.optBoolean("pinned", false)) "#DB2777" else "#FBCFE8"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }

            card.addView(TextView(this).apply {
                text = (if (item.optBoolean("pinned", false)) "📌 " else "") + item.optString("title")
                setTextColor(Color.parseColor("#9D174D"))
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            })

            val tags = item.optString("tags")
            if (tags.isNotEmpty()) {
                card.addView(TextView(this).apply {
                    text = tags
                    setTextColor(Color.parseColor("#6B7280"))
                    textSize = 11f
                })
            }

            card.addView(TextView(this).apply {
                text = item.optString("content")
                setTextColor(Color.parseColor("#1F2937"))
                textSize = 13f
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setTypeface(Typeface.MONOSPACE)
                background = GradientDrawable().apply {
                    cornerRadius = dp(8).toFloat()
                    setColor(Color.parseColor("#FFF5F7"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6); bottomMargin = dp(8) }
            })

            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val lp = LinearLayout.LayoutParams(0, dp(38), 1f)

            row.addView(Button(this).apply {
                text = "Chép nhanh"
                isAllCaps = false
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#2563EB"))
                layoutParams = LinearLayout.LayoutParams(lp).apply { marginEnd = dp(4) }
                setOnClickListener {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("savelenh", item.optString("content")))
                    Toast.makeText(this@NotesActivity, "Đã chép nhanh", Toast.LENGTH_SHORT).show()
                }
            })

            row.addView(Button(this).apply {
                text = if (item.optBoolean("pinned", false)) "Bỏ ghim" else "Ghim"
                isAllCaps = false
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#F59E0B"))
                layoutParams = LinearLayout.LayoutParams(lp).apply { marginStart = dp(4); marginEnd = dp(4) }
                setOnClickListener {
                    item.put("pinned", !item.optBoolean("pinned", false))
                    saveNotes()
                    renderNotes()
                }
            })

            row.addView(Button(this).apply {
                text = "Xóa"
                isAllCaps = false
                setTextColor(Color.WHITE)
                backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E11D48"))
                layoutParams = LinearLayout.LayoutParams(lp).apply { marginStart = dp(4) }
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
}
