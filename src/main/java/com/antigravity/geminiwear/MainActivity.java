package com.antigravity.geminiwear;

import android.app.Activity;
import android.database.SQLException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String USER_BUBBLE = "user_bubble";
    private static final String TAG = "GeminiWearMain";
    private static final int REQ_SPEECH_INPUT = 1002;
    private static final int REQ_PICK_IMAGE = 1003;

    private ScrollView scrollChat;
    private LinearLayout llChatMessages;
    private TextView tvEmptyPrompt;

    // Model & Thinking header badge
    private LinearLayout btnHeaderModelBadge;
    private TextView tvHeaderModel;
    private TextView tvHeaderThinking;

    // Multimodal & Input elements
    private LinearLayout layoutAttachedImage;
    private ImageView ivAttachedPreview;
    private ImageView btnRemoveImage;
    private LinearLayout layoutTextInput;
    private EditText etPromptInput;
    private ImageView btnSendText;

    // Action buttons
    private ImageView btnActionMic;
    private ImageView btnActionKeyboard;
    private ImageView btnActionPhoto;
    private ImageView btnHistory;

    private TextToSpeech tts;
    private Vibrator vibrator;

    private final List<ChatMessage> chatList = new ArrayList<>();
    private String currentBase64Image = null;
    private Bitmap currentImageBitmap = null;
    private int photoRequest;
    private boolean loadingPhoto;
    private View currentThinkingView = null;
    private AiProvider chatProvider;
    private String chatEndpoint = "";
    private String geminiDiscoveryKey = "";
    private int chatGeneration;
    private long chatId;
    private boolean readOnlyChat;
    private ChatHistory history;
    private WatchTheme theme;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);

        history = new ChatHistory(this);
        initViews();
        setupTouchFeedback();
        setupTts();
        setupClickListeners();

        handleIntent(getIntent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyTheme();
        updateProvider();
        updateEmptyPrompt();
        updateHeaderModelBadge();
        if (chatProvider == AiProvider.GEMINI) {
            String key = ApiKeyStore.getApiKey(this, chatProvider);
            if (!key.equals(geminiDiscoveryKey)) {
                geminiDiscoveryKey = key;
                GeminiApiClient.checkForModelUpdates(getApplicationContext(), key, (newestModel, isNewer) -> {
                    if (!isFinishing() && !isDestroyed() && chatProvider == AiProvider.GEMINI) {
                        updateHeaderModelBadge();
                    }
                });
            }
        }
    }

    private void applyTheme() {
        WatchTheme next = WatchTheme.load(this);
        if (theme == next) return;
        theme = next;
        WatchTheme.setSurface(findViewById(R.id.rootView), theme.backdrop(this));
        theme.stylePrimary(btnActionMic);
        theme.stylePrimary(btnSendText);
        for (int i = 0; i < llChatMessages.getChildCount(); i++) {
            View bubble = llChatMessages.getChildAt(i).findViewWithTag(USER_BUBBLE);
            if (bubble != null) theme.styleUserBubble(bubble);
        }
    }

    private void updateProvider() {
        AiProvider selected = ApiKeyStore.getProvider(this);
        String endpoint = selected == AiProvider.CUSTOM ? ApiKeyStore.getCustomEndpoint(this) : "";
        if (chatProvider != null && (chatProvider != selected || !chatEndpoint.equals(endpoint))) {
            startNewChat();
            Toast.makeText(this, "Nowy czat • " + selected.label, Toast.LENGTH_SHORT).show();
        }
        chatProvider = selected;
        chatEndpoint = endpoint;
    }

    private void updateHeaderModelBadge() {
        if (chatProvider != AiProvider.GEMINI) {
            String model = ApiKeyStore.getModel(this, chatProvider);
            String providerLabel = switch (chatProvider) {
                case ANTHROPIC -> "Claude";
                case CUSTOM -> "Własny";
                default -> chatProvider.label;
            };
            if (chatProvider == AiProvider.OPENROUTER) {
                model = model.substring(model.indexOf('/') + 1);
            }
            tvHeaderModel.setText(model);
            tvHeaderThinking.setText(providerLabel);
        } else {
            String name = ModelConfig.getModelDisplayName(ModelConfig.getEffectiveModel(this)).replace("Gemini ", "");
            boolean auto = ModelConfig.MODEL_AUTO.equals(ModelConfig.getSelectedModel(this));
            tvHeaderModel.setText(auto ? "Auto (" + name + ")" : name);
            tvHeaderThinking.setText("Gemini · " + ModelConfig.getThinkingLevelName(this));
        }
        btnHeaderModelBadge.setContentDescription(getString(R.string.open_chat_settings,
                tvHeaderModel.getText(), tvHeaderThinking.getText()));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_ASSIST.equals(action) || Intent.ACTION_VOICE_COMMAND.equals(action)) {
            startVoiceInput();
        }
    }

    private void initViews() {
        scrollChat = findViewById(R.id.scrollChat);
        llChatMessages = findViewById(R.id.llChatMessages);
        tvEmptyPrompt = findViewById(R.id.tvEmptyPrompt);

        btnHeaderModelBadge = findViewById(R.id.btnHeaderModelBadge);
        tvHeaderModel = findViewById(R.id.tvHeaderModel);
        tvHeaderThinking = findViewById(R.id.tvHeaderThinking);

        layoutAttachedImage = findViewById(R.id.layoutAttachedImage);
        ivAttachedPreview = findViewById(R.id.ivAttachedPreview);
        btnRemoveImage = findViewById(R.id.btnRemoveImage);

        layoutTextInput = findViewById(R.id.layoutTextInput);
        etPromptInput = findViewById(R.id.etPromptInput);
        btnSendText = findViewById(R.id.btnSendText);

        btnActionMic = findViewById(R.id.btnActionMic);
        btnActionKeyboard = findViewById(R.id.btnActionKeyboard);
        btnActionPhoto = findViewById(R.id.btnActionPhoto);
        btnHistory = findViewById(R.id.btnHistory);
    }

    private void setupTouchFeedback() {
        ViewMotionHelper.applyTouchFeedback(btnHeaderModelBadge);
        ViewMotionHelper.applyTouchFeedback(btnHistory);
        ViewMotionHelper.applyTouchFeedback(btnActionMic);
        ViewMotionHelper.applyTouchFeedback(btnActionKeyboard);
        ViewMotionHelper.applyTouchFeedback(btnActionPhoto);
        ViewMotionHelper.applyTouchFeedback(btnSendText);
        ViewMotionHelper.applyTouchFeedback(btnRemoveImage);
    }

    private void setupTts() {
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS) {
                    int res = tts.setLanguage(new Locale("pl", "PL"));
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts.setLanguage(Locale.getDefault());
                    }
                }
            }
        });
    }

    private void setupClickListeners() {
        btnHeaderModelBadge.setOnClickListener(v -> openSettings());
        btnHistory.setOnClickListener(v -> showHistory());
        btnActionMic.setOnClickListener(v -> startVoiceInput());
        btnActionKeyboard.setOnClickListener(v -> openComposer());
        btnActionPhoto.setOnClickListener(v -> {
            stopTts();
            openImagePicker();
        });
        btnRemoveImage.setOnClickListener(v -> clearAttachedImage());
        btnSendText.setOnClickListener(v -> submitTextInput());
        findViewById(R.id.btnCancelText).setOnClickListener(v -> closeComposer());

        etPromptInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                    submitTextInput();
                    return true;
                }
                return false;
            }
        });
    }

    private void openSettings() {
        stopTts();
        startActivity(new Intent(this, SettingsActivity.class));
    }

    private boolean needsApiKey() {
        AiProvider selected = ApiKeyStore.getProvider(this);
        return selected != AiProvider.CUSTOM && ApiKeyStore.getApiKey(this, selected).isEmpty();
    }

    private void updateEmptyPrompt() {
        boolean needsKey = needsApiKey();
        tvEmptyPrompt.setText(needsKey ? R.string.configure_key : R.string.empty_chat);
        tvEmptyPrompt.setBackgroundResource(needsKey ? R.drawable.bg_badge_model : 0);
        tvEmptyPrompt.setOnClickListener(needsKey ? v -> openSettings() : null);
        tvEmptyPrompt.setClickable(needsKey);
        tvEmptyPrompt.setFocusable(needsKey);
    }

    private void startVoiceInput() {
        if (readOnlyChat || isWaitingForAnswer()) return;
        if (needsApiKey()) {
            openSettings();
            return;
        }
        stopTts();
        vibrateHaptic(30);

        try {
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL");
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pl-PL");
            intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Zadaj pytanie...");
            startActivityForResult(intent, REQ_SPEECH_INPUT);
        } catch (Exception e) {
            Log.e(TAG, "Speech intent failed", e);
            Toast.makeText(this, "Wpisz pytanie na klawiaturze", Toast.LENGTH_SHORT).show();
            openComposer();
        }
    }

    private void openComposer() {
        stopTts();
        setComposerVisible(true);
        etPromptInput.requestFocus();
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.showSoftInput(etPromptInput, InputMethodManager.SHOW_IMPLICIT);
    }

    private void setComposerVisible(boolean visible) {
        layoutTextInput.setVisibility(visible ? View.VISIBLE : View.GONE);
        findViewById(R.id.chatHeader).setVisibility(visible ? View.GONE : View.VISIBLE);
        findViewById(R.id.chatActions).setVisibility(visible || readOnlyChat ? View.GONE : View.VISIBLE);
    }

    private void closeComposer() {
        hideKeyboard();
        setComposerVisible(false);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        return ViewMotionHelper.scrollWithCrown(scrollChat, event)
                || super.dispatchGenericMotionEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (layoutTextInput.getVisibility() == View.VISIBLE) closeComposer();
        else super.onBackPressed();
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(etPromptInput.getWindowToken(), 0);
        }
    }

    private void submitTextInput() {
        if (isWaitingForAnswer()) return;
        String text = etPromptInput.getText().toString().trim();
        if (text.isEmpty() && currentBase64Image == null) {
            Toast.makeText(this, "Wpisz pytanie", Toast.LENGTH_SHORT).show();
            return;
        }

        if (needsApiKey()) {
            openSettings();
            return;
        }
        closeComposer();
        etPromptInput.setText("");

        onUserQuerySubmitted(text);
    }

    private void openImagePicker() {
        Intent intent = new Intent(this, ImagePickerActivity.class);
        startActivityForResult(intent, REQ_PICK_IMAGE);
    }

    private void clearAttachedImage() {
        photoRequest++;
        loadingPhoto = false;
        currentBase64Image = null;
        currentImageBitmap = null;
        layoutAttachedImage.setVisibility(View.GONE);
        ivAttachedPreview.setImageDrawable(null);
    }

    private void showHistory() {
        try {
            new ChatHistoryDialog(this, history, () -> {
                startNewChat();
                etPromptInput.setText("");
            }, this::openConversation, id -> {
                if (id == 0 || id == chatId) startNewChat();
            }).show();
        } catch (SQLException e) {
            Toast.makeText(this, "Nie udało się otworzyć historii.", Toast.LENGTH_SHORT).show();
        }
    }

    private void openConversation(ChatHistory.Conversation conversation) {
        List<ChatMessage> messages;
        try {
            messages = history.messages(conversation.id());
        } catch (SQLException e) {
            Toast.makeText(this, "Nie udało się wczytać rozmowy.", Toast.LENGTH_SHORT).show();
            return;
        }
        startNewChat();
        chatId = conversation.id();
        etPromptInput.setText("");
        chatList.addAll(messages);
        readOnlyChat = conversation.provider() != chatProvider || !conversation.endpoint().equals(chatEndpoint);
        setComposerVisible(false);
        tvEmptyPrompt.setVisibility(View.GONE);
        llChatMessages.setGravity(Gravity.TOP);
        if (readOnlyChat) {
            renderErrorMessage("Podgląd · " + conversation.provider().label);
        }
        for (ChatMessage message : messages) {
            if (message.isUser()) {
                Bitmap photo = null;
                if (message.hasImage()) {
                    byte[] image = Base64.decode(message.getBase64Image(), Base64.DEFAULT);
                    photo = BitmapFactory.decodeByteArray(image, 0, image.length);
                }
                renderUserMessage(message.getText(), photo);
            } else {
                renderModelMessage(message.getText(), null, false);
            }
        }
        scrollChat.scrollTo(0, 0);
    }

    private void startNewChat() {
        chatGeneration++;
        hideThinkingIndicator();
        chatList.clear();
        llChatMessages.removeAllViews();
        llChatMessages.setGravity(Gravity.CENTER);
        readOnlyChat = false;
        chatId = 0;
        setComposerVisible(false);
        tvEmptyPrompt.setVisibility(View.VISIBLE);
        llChatMessages.addView(tvEmptyPrompt);
        clearAttachedImage();
        stopTts();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQ_SPEECH_INPUT && resultCode == RESULT_OK && data != null) {
            ArrayList<String> matches = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (matches != null && !matches.isEmpty()) {
                onUserQuerySubmitted(matches.get(0));
            }
        } else if (requestCode == REQ_PICK_IMAGE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            loadAttachment(data.getData());
        }
    }

    private void loadAttachment(android.net.Uri uri) {
        int request = ++photoRequest;
        loadingPhoto = true;
        new Thread(() -> {
            try {
                Bitmap bitmap = PhotoImages.decode(getContentResolver(), uri, 640);
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)) {
                    throw new IOException("Could not encode photo");
                }
                String encoded = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP);
                runOnUiThread(() -> {
                    if (request != photoRequest || isFinishing() || isDestroyed()) return;
                    loadingPhoto = false;
                    attachBitmapToQuery(bitmap, encoded);
                });
            } catch (IOException | RuntimeException e) {
                runOnUiThread(() -> {
                    if (request != photoRequest || isFinishing() || isDestroyed()) return;
                    loadingPhoto = false;
                    Toast.makeText(this, R.string.gallery_read_failed, Toast.LENGTH_SHORT).show();
                });
            }
        }, "load-chat-photo").start();
    }

    private void attachBitmapToQuery(Bitmap bm, String encoded) {
        currentBase64Image = encoded;
        currentImageBitmap = bm;

        ivAttachedPreview.setImageBitmap(bm);
        layoutAttachedImage.setVisibility(View.VISIBLE);
        ViewMotionHelper.animateEntrance(layoutAttachedImage);
        vibrateHaptic(30);
        Toast.makeText(this, "Zdjęcie dołączone! Zadaj pytanie.", Toast.LENGTH_SHORT).show();
    }

    private boolean isWaitingForAnswer() {
        if (loadingPhoto) {
            Toast.makeText(this, R.string.gallery_loading, Toast.LENGTH_SHORT).show();
            return true;
        }
        if (currentThinkingView == null) return false;
        Toast.makeText(this, "Poczekaj na odpowiedź.", Toast.LENGTH_SHORT).show();
        return true;
    }

    private void onUserQuerySubmitted(String query) {
        updateProvider();
        if (isWaitingForAnswer()) return;
        if (readOnlyChat) return;
        llChatMessages.setGravity(Gravity.TOP);
        tvEmptyPrompt.setVisibility(View.GONE);

        // Add user message to history
        ChatMessage userMsg = new ChatMessage(ChatMessage.ROLE_USER, query, currentBase64Image);
        chatList.add(userMsg);

        // Render user message in chat with entrance animation
        renderUserMessage(query, currentImageBitmap);

        // Reset attachment after sending
        clearAttachedImage();

        // Show thinking indicator
        showThinkingIndicator();
        scrollToBottom();

        int generation = chatGeneration;
        ChatApiClient.ask(this, chatProvider, chatList, new ChatApiClient.Callback() {
            @Override
            public void onSuccess(String reply, String usedModel, boolean wasFallback) {
                if (generation != chatGeneration || isFinishing() || isDestroyed()) return;
                hideThinkingIndicator();
                ChatMessage modelMsg = new ChatMessage(ChatMessage.ROLE_MODEL, reply);
                chatList.add(modelMsg);
                try {
                    chatId = history.saveTurn(chatId, chatProvider, chatEndpoint, userMsg, modelMsg);
                } catch (SQLException e) {
                    Toast.makeText(MainActivity.this, "Nie udało się zapisać rozmowy.", Toast.LENGTH_SHORT).show();
                }
                renderModelMessage(reply, wasFallback ? usedModel : null, true);
                if (hasWindowFocus()) speakAnswer(reply);
                vibrateHaptic(35);
            }

            @Override
            public void onError(String errorMessage) {
                showFailure(errorMessage, false);
            }

            @Override
            public void onAuthenticationError(String errorMessage) {
                showFailure(errorMessage, true);
            }

            private void showFailure(String errorMessage, boolean authenticationError) {
                if (generation != chatGeneration || isFinishing() || isDestroyed()) return;
                hideThinkingIndicator();
                chatList.remove(userMsg);
                renderErrorMessage(errorMessage);
                if (authenticationError) addKeySettingsAction();
                vibrateHaptic(75);
                scrollToBottom();
            }
        });
    }

    private void renderUserMessage(String text, Bitmap image) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, 5, 0, 5);
        row.setLayoutParams(lp);

        if (image != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(image);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(100, 100);
            ivLp.gravity = Gravity.END;
            ivLp.setMargins(0, 0, 0, 4);
            iv.setLayoutParams(ivLp);
            row.addView(iv);
        }

        if (text != null && !text.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText(text);
            tv.setTextColor(0xFFFFFFFF);
            tv.setTextSize(14);
            tv.setMaxLines(Integer.MAX_VALUE);
            tv.setSingleLine(false);
            tv.setHorizontallyScrolling(false);
            tv.setBackgroundResource(R.drawable.bg_bubble_user);
            tv.setTag(USER_BUBBLE);
            theme.styleUserBubble(tv);
            LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            tvLp.gravity = Gravity.END;
            tv.setLayoutParams(tvLp);
            row.addView(tv);
        }

        llChatMessages.addView(row);
        ViewMotionHelper.animateEntrance(row);
    }

    private void renderModelMessage(final String text, String fallbackModelId, boolean scrollToReply) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.START);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, 5, 0, 5);
        row.setLayoutParams(lp);

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(14);
        tv.setMaxLines(Integer.MAX_VALUE);
        tv.setSingleLine(false);
        tv.setHorizontallyScrolling(false);
        tv.setLineSpacing(0f, 1.12f);
        tv.setBackgroundResource(R.drawable.bg_bubble_gemini);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        tvLp.gravity = Gravity.START;
        tv.setLayoutParams(tvLp);

        // Tapping speech bubble re-reads it
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                speakAnswer(text);
            }
        });

        row.addView(tv);

        if (fallbackModelId != null && !fallbackModelId.isEmpty()) {
            TextView tvUsed = new TextView(this);
            tvUsed.setText("⚡ " + ModelConfig.getModelDisplayName(fallbackModelId));
            tvUsed.setTextColor(0xFF8E92BC);
            tvUsed.setTextSize(11);
            LinearLayout.LayoutParams usedLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            usedLp.setMargins(8, 2, 0, 0);
            tvUsed.setLayoutParams(usedLp);
            row.addView(tvUsed);
        }

        if (scrollToReply) row.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                view.removeOnLayoutChangeListener(this);
                scrollChat.post(() -> {
                    if (view.getParent() == llChatMessages) scrollChat.scrollTo(0, view.getTop());
                });
            }
        });
        llChatMessages.addView(row);
        ViewMotionHelper.animateEntrance(row);
    }

    private void renderErrorMessage(String error) {
        TextView tv = new TextView(this);
        tv.setText("⚠️ " + error);
        tv.setTextColor(0xFFFF6B6B);
        tv.setTextSize(13);
        tv.setMaxLines(Integer.MAX_VALUE);
        tv.setSingleLine(false);
        tv.setBackgroundResource(R.drawable.bg_bubble_gemini);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, 5, 0, 5);
        tv.setLayoutParams(lp);
        llChatMessages.addView(tv);
        ViewMotionHelper.animateEntrance(tv);
    }

    private void addKeySettingsAction() {
        View action = getLayoutInflater().inflate(R.layout.item_key_settings_action, llChatMessages, false);
        action.setOnClickListener(v -> openSettings());
        llChatMessages.addView(action);
    }

    private void showThinkingIndicator() {
        if (currentThinkingView != null) {
            llChatMessages.removeView(currentThinkingView);
        }

        String status = chatProvider.label + " odpowiada…";
        if (chatProvider == AiProvider.GEMINI) {
            String model = ModelConfig.getModelDisplayName(ModelConfig.getEffectiveModel(this)).replace("Gemini ", "");
            status = model + " analizuje (" + ModelConfig.getThinkingLevelName(this) + ")…";
        }

        TextView tv = new TextView(this);
        tv.setText("⏳ " + status);
        tv.setTextColor(theme.accent);
        tv.setTextSize(12);
        tv.setBackgroundResource(R.drawable.bg_bubble_gemini);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, 5, 0, 5);
        tv.setLayoutParams(lp);

        currentThinkingView = tv;
        llChatMessages.addView(tv);
        ViewMotionHelper.animateEntrance(tv);
    }

    private void hideThinkingIndicator() {
        if (currentThinkingView != null) {
            llChatMessages.removeView(currentThinkingView);
            currentThinkingView = null;
        }
    }

    private void scrollToBottom() {
        scrollChat.post(new Runnable() {
            @Override
            public void run() {
                scrollChat.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private void speakAnswer(String text) {
        if (tts != null && text != null) {
            String clean = text.replaceAll("\\*\\*|__|`|#{1,6}\\s*", "")
                    .replaceAll("(?m)^\\s*[\\*-]\\s+", "")
                    .replaceAll("\\s+", " ")
                    .trim();
            tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "gemini_tts_" + System.currentTimeMillis());
        }
    }

    private void stopTts() {
        if (tts != null && tts.isSpeaking()) {
            tts.stop();
        }
    }

    private void vibrateHaptic(int durationMs) {
        try {
            if (vibrator != null && vibrator.hasVibrator()) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE));
            }
        } catch (Exception ignored) {}
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopTts();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        history.close();
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
    }
}
