package com.example.voicetogemini;

import android.app.Service;
import java.util.ArrayList;
import android.speech.SpeechRecognizer;
import android.speech.RecognizerIntent;
import android.speech.RecognitionListener;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.Manifest;
import android.speech.tts.TextToSpeech;
import java.util.Locale;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class FloatingOverlayService extends Service {
    public static final String ACTION_UPDATE_TEXT = "action_update_text";
    public static final String ACTION_CLEAR_TEXT = "action_clear_text";

    public static final String EXTRA_TEXT = "extra_overlay_text";
    private WindowManager windowManager;
    private View bubbleView, panelView;
    private EditText tvContent;
    private WindowManager.LayoutParams bubbleParams, panelParams;
    private String latestText = "";
    private boolean isPanelVisible = false;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private SpeechRecognizer speechRecognizer;
    private boolean isListeningOverlay = false;
    private long clearedAtMs = 0L;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        boolean popupEnabled = getSharedPreferences("popup_prefs", MODE_PRIVATE).getBoolean("popup_enabled", true);
        if (!popupEnabled) {
            stopSelf();
            return;
        }

        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createBubbleView();
        createPanelView();
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(new Locale("vi", "VN"));
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.getDefault());
                }
                ttsReady = true;
            }
        });
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_UPDATE_TEXT.equals(intent.getAction())) {
            if (android.os.SystemClock.elapsedRealtime() - clearedAtMs < 1500L) {
                return START_STICKY;
            }
            String live = intent.getStringExtra(EXTRA_TEXT);
            if (live != null) {
                latestText = live;
                if (tvContent != null) {
                    tvContent.setText(live);
                    if (tvContent.getText() != null) { android.text.Selection.setSelection(tvContent.getText(), tvContent.getText().length()); }
                    applyStrongBlueInputStyle();
                    tvContent.setSelection(live.length());
                }
            }
            return START_STICKY;
        }
        if (intent != null && intent.hasExtra(EXTRA_TEXT)) {
            String incoming = intent.getStringExtra(EXTRA_TEXT);
            if (incoming != null) {
                latestText = incoming;
                if (tvContent != null) {
                    tvContent.setText(latestText.isEmpty() ? "Chưa có chữ để đọc." : latestText);
                }
            }
        }
        return START_STICKY;
    }

    private int overlayType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private void createBubbleView() {
        ImageButton bubble = new ImageButton(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.parseColor("#1F6FEB"));
        bg.setStroke(dp(2), Color.WHITE);
        bubble.setBackground(createBubbleHeartDrawable());
        bubble.setPadding(dp(4), dp(4), dp(4), dp(4));

        bubbleParams = new WindowManager.LayoutParams(
                dp(56), dp(56), overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = dp(16);
        bubbleParams.y = dp(220);

        final int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        bubble.setOnTouchListener(new View.OnTouchListener() {
            private int initialX, initialY;
            private float initialTouchX, initialTouchY;
            private boolean moved;
            @Override public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initialX = bubbleParams.x; initialY = bubbleParams.y;
                        initialTouchX = event.getRawX(); initialTouchY = event.getRawY();
                        moved = false; return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (event.getRawX() - initialTouchX);
                        int dy = (int) (event.getRawY() - initialTouchY);
                        if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop) moved = true;
                        bubbleParams.x = Math.max(0, initialX + dx);
                        bubbleParams.y = Math.max(0, initialY + dy);
                        windowManager.updateViewLayout(bubbleView, bubbleParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) togglePanel();
                        return true;
                    default: return false;
                }
            }
        });
        bubbleView = bubble;
        windowManager.addView(bubbleView, bubbleParams);
    }

    private void createPanelView() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(14), dp(14), dp(14), dp(14));
        GradientDrawable card = new GradientDrawable();
        card.setShape(GradientDrawable.RECTANGLE);
        card.setCornerRadius(dp(12));
        card.setColor(Color.parseColor("#FFF5F7"));
        card.setStroke(dp(1), Color.parseColor("#F472B6"));
        android.graphics.drawable.GradientDrawable rectPanel = new android.graphics.drawable.GradientDrawable();
        rectPanel.setColor(Color.parseColor("#FFF5F7"));
        rectPanel.setCornerRadius(dp(18));
        rectPanel.setStroke(dp(2), Color.parseColor("#EC4899"));
        container.setBackground(rectPanel);
        container.setPadding(dp(16), dp(16), dp(16), dp(16));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("Bảng đọc chữ");
        title.setTextColor(Color.parseColor("#9D174D"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button btnClip = new Button(this);
        
        android.graphics.drawable.GradientDrawable btnClipBg = new android.graphics.drawable.GradientDrawable();
        btnClipBg.setColor(Color.parseColor("#FCE7F3"));
        btnClipBg.setCornerRadius(dp(10));
        btnClip.setBackground(btnClipBg);
        btnClip.setTextColor(Color.parseColor("#9D174D"));
        btnClip.setAllCaps(false);
        btnClip.setText("Clip");
        btnClip.setOnClickListener(v -> {
            String clip = readClipboardText();
            if (!TextUtils.isEmpty(clip)) { latestText = clip; tvContent.setText(latestText); }
            else Toast.makeText(this, "Clipboard trống", Toast.LENGTH_SHORT).show();
        });
        header.addView(btnClip);

        Button btnClose = new Button(this);
        
        android.graphics.drawable.GradientDrawable btnCloseBg = new android.graphics.drawable.GradientDrawable();
        btnCloseBg.setColor(Color.parseColor("#FFFFFF"));
        btnCloseBg.setCornerRadius(dp(10));
        btnClose.setBackground(btnCloseBg);
        btnClose.setTextColor(Color.parseColor("#9D174D"));
        btnClose.setAllCaps(false);
        btnClose.setText("Đóng");
        btnClose.setOnClickListener(v -> { latestText = ""; if (tvContent != null) tvContent.setText(""); hidePanel(); });
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        closeLp.leftMargin = dp(6);
        header.addView(btnClose, closeLp);
        container.addView(header);

        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(160));
        scrollLp.topMargin = dp(10);
        tvContent = new EditText(this);
        android.graphics.drawable.GradientDrawable boxBg = new android.graphics.drawable.GradientDrawable();
        boxBg.setColor(Color.parseColor("#FFFFFF"));
        boxBg.setCornerRadius(dp(10));
        boxBg.setStroke(dp(1), Color.parseColor("#60A5FA"));
        tvContent.setBackground(boxBg);
        tvContent.setPadding(dp(12), dp(10), dp(12), dp(10));
        tvContent.setGravity(Gravity.TOP | Gravity.START);
        tvContent.setFocusable(true);
        tvContent.setFocusableInTouchMode(true);
        tvContent.setCursorVisible(true);
        tvContent.setHint("Chạm vào đây để gõ/sửa, bấm Clip để lấy chữ, hoặc bấm Đọc.");
        tvContent.setTextColor(Color.parseColor("#1F2937"));
        tvContent.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvContent.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        tvContent.setText("Chưa có chữ để đọc.");
        scroll.addView(tvContent);
        container.addView(scroll, scrollLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = dp(10);

        Button btnSpeak = new Button(this);
        
        android.graphics.drawable.GradientDrawable btnSpeakBg = new android.graphics.drawable.GradientDrawable();
        btnSpeakBg.setColor(Color.parseColor("#EC4899"));
        btnSpeakBg.setCornerRadius(dp(10));
        btnSpeak.setBackground(btnSpeakBg);
        btnSpeak.setTextColor(Color.parseColor("#FFFFFF"));
        btnSpeak.setAllCaps(false);
        btnSpeak.setText("Đọc");
        LinearLayout.LayoutParams speakLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        speakLp.rightMargin = dp(6);
        btnSpeak.setOnClickListener(v -> speakCurrentText());
        actions.addView(btnSpeak, speakLp);

        Button btnCopy = new Button(this);
        
        android.graphics.drawable.GradientDrawable btnCopyBg = new android.graphics.drawable.GradientDrawable();
        btnCopyBg.setColor(Color.parseColor("#FCE7F3"));
        btnCopyBg.setCornerRadius(dp(10));
        btnCopy.setBackground(btnCopyBg);
        btnCopy.setTextColor(Color.parseColor("#9D174D"));
        btnCopy.setAllCaps(false);
        btnCopy.setText("Sao chép");
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        copyLp.leftMargin = dp(6);
        btnCopy.setOnClickListener(v -> copyCurrentText());
        actions.addView(btnCopy, copyLp);
        android.widget.Button btnSaveAlarm = new android.widget.Button(this);
        btnSaveAlarm.setText("Lưu + Giờ");
        btnSaveAlarm.setAllCaps(false);
        btnSaveAlarm.setTextSize(12f);
        btnSaveAlarm.setTextColor(android.graphics.Color.WHITE);
        btnSaveAlarm.setBackgroundTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#D81B60")));
        btnSaveAlarm.setOnClickListener(v -> saveNoteAndScheduleAlarmFromPopup(
                tvContent != null && tvContent.getText() != null ? tvContent.getText().toString() : ""
        ));
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        saveLp.setMarginStart(6);
        actions.addView(btnSaveAlarm, saveLp);
        container.addView(actions, actionsLp);

        LinearLayout editActions = new LinearLayout(this);
        editActions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        editLp.topMargin = dp(6);

        Button btnDelOne = new Button(this);
        
        android.graphics.drawable.GradientDrawable btnDelOneBg = new android.graphics.drawable.GradientDrawable();
        btnDelOneBg.setColor(Color.parseColor("#FCE7F3"));
        btnDelOneBg.setCornerRadius(dp(10));
        btnDelOne.setBackground(btnDelOneBg);
        btnDelOne.setTextColor(Color.parseColor("#9D174D"));
        btnDelOne.setAllCaps(false);
        btnDelOne.setText("Xóa 1");
        LinearLayout.LayoutParams delOneLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        delOneLp.rightMargin = dp(6);
        btnDelOne.setOnClickListener(v -> deleteOneChar());
        editActions.addView(btnDelOne, delOneLp);

        Button btnClearAll = new Button(this);
        
        android.graphics.drawable.GradientDrawable btnClearAllBg = new android.graphics.drawable.GradientDrawable();
        btnClearAllBg.setColor(Color.parseColor("#FFE4E6"));
        btnClearAllBg.setCornerRadius(dp(10));
        btnClearAll.setBackground(btnClearAllBg);
        btnClearAll.setTextColor(Color.parseColor("#BE123C"));
        btnClearAll.setAllCaps(false);
        btnClearAll.setText("Xóa hết");
        LinearLayout.LayoutParams clearAllLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        clearAllLp.leftMargin = dp(6);
        btnClearAll.setOnClickListener(v -> clearAllOverlayText());
        editActions.addView(btnClearAll, clearAllLp);
        container.addView(editActions, editLp);
                if (tvContent != null) {
            tvContent.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus && tvContent.getText() != null && tvContent.getSelectionStart() < 0) {
                    android.text.Selection.setSelection(tvContent.getText(), tvContent.getText().length());
                }
            });
        }

        panelParams = new WindowManager.LayoutParams(
                dp(320), WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        panelParams.flags |= WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        panelParams.gravity = Gravity.CENTER;
        panelView = container;
    }

    private void togglePanel() { if (isPanelVisible) hidePanel(); else showPanel(); }

    private void showPanel() {
        if (tvContent != null) {
            tvContent.setText(latestText == null ? "" : latestText);
        }
        panelParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        panelParams.flags |= WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
        panelParams.flags &= ~WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
        try {
            if (!isPanelVisible) {
                windowManager.addView(panelView, panelParams);
        if (panelView != null) {
            panelView.setOnTouchListener((v, event) -> {
                if (event.getAction() == android.view.MotionEvent.ACTION_OUTSIDE) {
                    hidePanel();
                    return true;
                }
                return false;
            });
        }
                isPanelVisible = true;
            } else {
                windowManager.updateViewLayout(panelView, panelParams);
            }
            if (tvContent != null) {
                tvContent.requestFocus();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Lỗi mở bảng: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void hidePanel() {
        if (isPanelVisible) { panelParams.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE; windowManager.removeView(panelView); isPanelVisible = false; }
    }

    private String readClipboardText() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip() || cm.getPrimaryClip() == null || cm.getPrimaryClip().getItemCount() == 0) return "";
        CharSequence seq = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
        return seq == null ? "" : seq.toString();
    }

    private void copyCurrentText() {
        String text = tvContent.getText() == null ? "" : tvContent.getText().toString();
        if (TextUtils.isEmpty(text) || "Chưa có chữ để đọc.".equals(text)) {
            Toast.makeText(this, "Không có chữ để sao chép", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("VoiceToGemini", text));
            Toast.makeText(this, "Đã sao chép", Toast.LENGTH_SHORT).show();
                clearAllOverlayText();
        }
    }

    private void speakCurrentText() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Hãy cấp quyền Micro trong app chính trước", Toast.LENGTH_SHORT).show();
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            i.putExtra("extra_start_mic", true);
            startActivity(i);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Máy không hỗ trợ SpeechRecognizer nền", Toast.LENGTH_SHORT).show();
            return;
        }
        if (speechRecognizer == null) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
            speechRecognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) { Toast.makeText(FloatingOverlayService.this, "Đang nghe...", Toast.LENGTH_SHORT).show(); }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rmsdB) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onEndOfSpeech() { isListeningOverlay = false; }
                @Override public void onError(int error) {
                    isListeningOverlay = false;
                    Toast.makeText(FloatingOverlayService.this, "Lỗi mic nền (" + error + "), mở app chính", Toast.LENGTH_SHORT).show();
                }
                @Override public void onResults(Bundle results) {
                    isListeningOverlay = false;
                    ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (list != null && !list.isEmpty()) {
                        latestText = list.get(0);
                        tvContent.setText(latestText);
                    }
                }
                @Override public void onPartialResults(Bundle partialResults) {
                    ArrayList<String> list = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (list != null && !list.isEmpty()) {
                        tvContent.setText(list.get(0));
                    }
                }
                @Override public void onEvent(int eventType, Bundle params) {}
            });
        }
        if (isListeningOverlay) {
            speechRecognizer.stopListening();
            isListeningOverlay = false;
            return;
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN");
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        clearedAtMs = 0L;
        isListeningOverlay = true;
        speechRecognizer.startListening(intent);
    }

    private void deleteOneChar() {
        if (tvContent == null) return;
        try {
            if (panelView != null && panelParams != null) {
                panelParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                panelParams.flags &= ~WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
                if (panelView.getParent() != null) {
                    windowManager.updateViewLayout(panelView, panelParams);
                }
            }
        } catch (Exception ignored) {}

        tvContent.setEnabled(true);
        tvContent.setFocusable(true);
        tvContent.setFocusableInTouchMode(true);
        tvContent.requestFocus();

        CharSequence cur = tvContent.getText();
        String s = cur == null ? "" : cur.toString();
        if (s.isEmpty()) {
            latestText = "";
            return;
        }

        int start = tvContent.getSelectionStart();
        int end = tvContent.getSelectionEnd();
        String next;
        int newPos;

        if (start >= 0 && end >= 0 && start != end) {
            int lo = Math.min(start, end);
            int hi = Math.max(start, end);
            next = s.substring(0, lo) + s.substring(hi);
            newPos = lo;
        } else {
            int pos = (start > 0) ? start : s.length();
            next = s.substring(0, pos - 1) + s.substring(pos);
            newPos = pos - 1;
        }

        latestText = next;
        clearedAtMs = android.os.SystemClock.elapsedRealtime();
        tvContent.setText(next);
        if (tvContent instanceof android.widget.EditText) {
            ((android.widget.EditText) tvContent).setSelection(Math.max(0, Math.min(newPos, next.length())));
        }
        applyStrongBlueInputStyle();
    }

    private void clearAllOverlayText() {
        latestText = "";
        clearedAtMs = android.os.SystemClock.elapsedRealtime();
        isListeningOverlay = false;
        if (speechRecognizer != null) {
            try {
                speechRecognizer.cancel();
            } catch (Exception ignored) {}
        }
        Intent clearBroadcast = new Intent(ACTION_CLEAR_TEXT);
        clearBroadcast.setPackage(getPackageName());
        try {
            sendBroadcast(clearBroadcast);
        } catch (Exception ignored) {}

        if (tvContent != null) {
            tvContent.setText("");
            tvContent.requestFocus();
            if (tvContent instanceof android.widget.EditText) {
                ((android.widget.EditText) tvContent).setSelection(0);
            }
            applyStrongBlueInputStyle();
        }
    }

    private android.graphics.drawable.Drawable createHeartPanelBackground() {
        return new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint fillPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Paint strokePaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

            {
                fillPaint.setColor(Color.parseColor("#FFF5F7"));
                fillPaint.setStyle(android.graphics.Paint.Style.FILL);
                strokePaint.setColor(Color.parseColor("#EC4899"));
                strokePaint.setStyle(android.graphics.Paint.Style.STROKE);
                strokePaint.setStrokeWidth(dp(3));
            }

            @Override
            public void draw(android.graphics.Canvas canvas) {
                android.graphics.Rect b = getBounds();
                float w = b.width();
                float h = b.height();
                float pad = dp(3);

                android.graphics.Path path = new android.graphics.Path();
                path.moveTo(w / 2f, h - pad);
                path.cubicTo(w * 0.08f, h * 0.78f, pad, h * 0.42f, pad, h * 0.28f);
                path.cubicTo(pad, h * 0.05f, w * 0.36f, pad, w / 2f, h * 0.20f);
                path.cubicTo(w * 0.64f, pad, w - pad, h * 0.05f, w - pad, h * 0.28f);
                path.cubicTo(w - pad, h * 0.42f, w * 0.92f, h * 0.78f, w / 2f, h - pad);
                path.close();

                canvas.drawPath(path, fillPaint);
                canvas.drawPath(path, strokePaint);
            }

            @Override public void setAlpha(int alpha) { fillPaint.setAlpha(alpha); strokePaint.setAlpha(alpha); }
            @Override public void setColorFilter(android.graphics.ColorFilter cf) { fillPaint.setColorFilter(cf); strokePaint.setColorFilter(cf); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private android.graphics.drawable.Drawable createBubbleHeartDrawable() {
        return new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Paint stroke = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            {
                fill.setColor(Color.parseColor("#F472B6"));
                fill.setStyle(android.graphics.Paint.Style.FILL);
                stroke.setColor(Color.parseColor("#BE185D"));
                stroke.setStyle(android.graphics.Paint.Style.STROKE);
                stroke.setStrokeWidth(dp(2));
            }
            @Override
            public void draw(android.graphics.Canvas canvas) {
                android.graphics.Rect b = getBounds();
                float w = b.width();
                float h = b.height();
                float pad = dp(2);
                android.graphics.Path path = new android.graphics.Path();
                path.moveTo(w / 2f, h - pad);
                path.cubicTo(w * 0.06f, h * 0.74f, pad, h * 0.40f, pad, h * 0.27f);
                path.cubicTo(pad, h * 0.04f, w * 0.35f, pad, w / 2f, h * 0.22f);
                path.cubicTo(w * 0.65f, pad, w - pad, h * 0.04f, w - pad, h * 0.27f);
                path.cubicTo(w - pad, h * 0.40f, w * 0.94f, h * 0.74f, w / 2f, h - pad);
                path.close();
                canvas.drawPath(path, fill);
                canvas.drawPath(path, stroke);
            }
            @Override public void setAlpha(int a) { fill.setAlpha(a); stroke.setAlpha(a); }
            @Override public void setColorFilter(android.graphics.ColorFilter cf) { fill.setColorFilter(cf); stroke.setColorFilter(cf); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private void applyStrongBlueInputStyle() {
        if (tvContent == null) return;
        tvContent.setTextColor(Color.parseColor("#1D4ED8"));
        tvContent.setHintTextColor(Color.parseColor("#3B82F6"));
        tvContent.setHighlightColor(Color.parseColor("#BFDBFE"));
    }

    private void collapsePanelToHeart() {
        try {
            if (panelView != null && panelView.getParent() != null) {
                panelParams.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                windowManager.removeView(panelView);
            }
        } catch (Exception ignored) {}
        isPanelVisible = false;
        if (bubbleView != null) {
            bubbleView.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        collapsePanelToHeart();
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        hidePanel();
        if (bubbleView != null) { windowManager.removeView(bubbleView); bubbleView = null; }
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        if (speechRecognizer != null) { speechRecognizer.destroy(); speechRecognizer = null; }
        super.onDestroy();
    }

    private long parseNoteAlarmMillisJava(String text) {
        if (text == null) return -1L;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\b([01]?\\d|2[0-3])\\s*(?:h|:)\\s*([0-5]\\d)?\\b", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(text);
        if (!m.find()) return -1L;
        int hour = Integer.parseInt(m.group(1));
        String minStr = m.group(2);
        int minute = (minStr == null || minStr.isEmpty()) ? 0 : Integer.parseInt(minStr);
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.HOUR_OF_DAY, hour);
        cal.set(java.util.Calendar.MINUTE, minute);
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1);
        }
        return cal.getTimeInMillis();
    }

    private void saveNoteAndScheduleAlarmFromPopup(String content) {
        String trimmed = content == null ? "" : content.trim();
        if (trimmed.isEmpty()) {
            android.widget.Toast.makeText(this, "Chưa có nội dung để lưu", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            android.content.SharedPreferences prefs = getSharedPreferences("savelenh_notes_prefs", MODE_PRIVATE);
            String raw = prefs.getString("notes_json", "[]");
            org.json.JSONArray arr = new org.json.JSONArray(raw);
            String now = new java.text.SimpleDateFormat("HH:mm:ss d/M/yyyy", java.util.Locale.getDefault())
                    .format(new java.util.Date());
            org.json.JSONObject item = new org.json.JSONObject();
            item.put("id", String.valueOf(System.currentTimeMillis()));
            item.put("topic", "Kỷ Niệm");
            item.put("time", now);
            item.put("content", trimmed);
            item.put("color", "#D81B60");
            item.put("fontIndex", 0);
            item.put("fontSp", 22);
            item.put("glow", false);
            item.put("pinned", false);

            org.json.JSONArray nextArr = new org.json.JSONArray();
            nextArr.put(item);
            for (int i = 0; i < arr.length(); i++) {
                nextArr.put(arr.get(i));
            }
            prefs.edit().putString("notes_json", nextArr.toString()).apply();
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "Lỗi lưu ghi chú: " + e.getMessage(), android.widget.Toast.LENGTH_SHORT).show();
            return;
        }

        long triggerAt = parseNoteAlarmMillisJava(trimmed);
        if (triggerAt > 0L) {
            int reqCode = trimmed.hashCode() & 0x7fffffff;
            android.content.Intent alarmIntent = new android.content.Intent(this, NoteAlarmReceiver.class);
            alarmIntent.putExtra("note_text", trimmed);
            alarmIntent.putExtra("note_id", reqCode);
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(
                    this,
                    reqCode,
                    alarmIntent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE
            );
            android.app.AlarmManager am = (android.app.AlarmManager) getSystemService(ALARM_SERVICE);
            if (am != null) {
                try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, triggerAt, pi);
                    } else {
                        am.setExact(android.app.AlarmManager.RTC_WAKEUP, triggerAt, pi);
                    }
                } catch (SecurityException se) {
                    am.set(android.app.AlarmManager.RTC_WAKEUP, triggerAt, pi);
                }
            }
            String fmt = new java.text.SimpleDateFormat("HH:mm dd/MM", java.util.Locale.getDefault())
                    .format(new java.util.Date(triggerAt));
            android.widget.Toast.makeText(this, "Đã lưu & hẹn giờ lúc " + fmt, android.widget.Toast.LENGTH_SHORT).show();
        } else {
            android.widget.Toast.makeText(this, "Đã lưu ghi chú (không thấy giờ)", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

}
