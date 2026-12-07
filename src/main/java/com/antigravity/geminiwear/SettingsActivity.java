package com.antigravity.geminiwear;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.inputmethod.InputMethodManager;
import android.view.View;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ScrollView;
import android.widget.Switch;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Set;
import java.util.TreeSet;

public class SettingsActivity extends Activity {
    private static final int[] THINKING_BUDGETS = {
            ModelConfig.THINKING_OFF, ModelConfig.THINKING_LOW, ModelConfig.THINKING_MEDIUM,
            ModelConfig.THINKING_HIGH, ModelConfig.THINKING_EXTENDED
    };
    private ScrollView mainSettings, choicesScroll;
    private View settingsPanel, modelOptions;
    private Button btnModelOptions, btnCheckKey, btnTheme;
    private WatchTheme theme;
    private int keyCheckGeneration;
    private LinearLayout choicesList;
    private Button btnChooseModel, btnChooseThinking;
    private Switch autoUpdateSwitch;
    private View choicesTrigger;
    private LinearLayout geminiSettings, externalSettings, customSettings;
    private Button btnProvider, btnSave, btnRemoveApiKey, btnEnterApiKey;
    private EditText etApiKey, etModelId, etCustomEndpoint;
    private TextView tvCurrentKeyStatus;

    private AiProvider provider;
    private final EnumMap<AiProvider, Draft> drafts = new EnumMap<>(AiProvider.class);
    private boolean checkedForGeminiModels;
    private boolean hasSavedKey;
    private String geminiModelDraft = "";
    private Set<String> favoriteDraft;
    private String favoriteEndpoint = "";
    private KeySetupDialog keySetup;
    private Button btnRouting;
    private EditText etRoutingEndpoint;
    private OpenRouterRouting.Mode routingMode;
    private ThinkingEffort thinkingEffort;


    private record Draft(String model, String endpoint, String key, String geminiModel,
                         Set<String> favorites, String favoriteEndpoint, OpenRouterRouting routing,
                         ThinkingEffort thinkingEffort) {}

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        initViews();
        applyTheme(WatchTheme.load(this));
        showProvider(ApiKeyStore.getProvider(this));
    }

    private void showProvider(AiProvider selected) {
        if (provider != null) {
            drafts.put(provider, new Draft(etModelId.getText().toString(),
                    etCustomEndpoint.getText().toString(), etApiKey.getText().toString(), geminiModelDraft, favoriteDraft,
                    favoriteEndpoint, currentRouting(), thinkingEffort));
        }
        provider = selected;
        boolean isGemini = provider == AiProvider.GEMINI;
        boolean isCustom = provider == AiProvider.CUSTOM;

        btnProvider.setText(provider.label + " ▾");
        geminiSettings.setVisibility(isGemini ? View.VISIBLE : View.GONE);
        externalSettings.setVisibility(isGemini ? View.GONE : View.VISIBLE);
        customSettings.setVisibility(isCustom ? View.VISIBLE : View.GONE);
        etApiKey.setHint(isCustom ? R.string.api_key_optional_hint : R.string.api_key_hint);
        if (!isGemini) {
            etModelId.setHint(isCustom ? getString(R.string.model_id_hint) : provider.defaultModel);
        }

        Draft draft = drafts.get(provider);
        etModelId.setText(draft != null ? draft.model() : isGemini ? "" : ApiKeyStore.getModel(this, provider));
        etCustomEndpoint.setText(draft != null ? draft.endpoint() : isCustom ? ApiKeyStore.getCustomEndpoint(this) : "");
        OpenRouterRouting routing = provider != AiProvider.OPENROUTER
                ? OpenRouterRouting.AUTO : draft == null ? ApiKeyStore.getOpenRouterRouting(this) : draft.routing();
        routingMode = routing.mode();
        thinkingEffort = draft == null ? ApiKeyStore.getThinkingEffort(this, provider) : draft.thinkingEffort();
        if (!isGemini) setThinkingLabel(thinkingEffort.label);
        etRoutingEndpoint.setText(routing.endpoint());
        updateRoutingUI();
        geminiModelDraft = draft == null ? "" : draft.geminiModel();
        favoriteDraft = draft == null ? null : draft.favorites();
        favoriteEndpoint = draft == null ? "" : draft.favoriteEndpoint();
        hasSavedKey = !ApiKeyStore.getApiKey(this, provider).isEmpty();
        etApiKey.setText(draft != null ? draft.key() : "");
        etApiKey.setVisibility(View.GONE);
        updateKeyStatus();
        updateFavoriteButton();
        if (isGemini) {
            updateGeminiUI();
            discoverGeminiModels();
        }
    }

    private void discoverGeminiModels() {
        if (checkedForGeminiModels) return;
        String key = ApiKeyStore.getApiKey(this, AiProvider.GEMINI);
        if (key.isEmpty()) return;
        checkedForGeminiModels = true;
        GeminiApiClient.checkForModelUpdates(getApplicationContext(), key, (newestModel, isNewer) -> {
            if (isFinishing() || isDestroyed() || provider != AiProvider.GEMINI) return;
            if (isNewer) {
                Toast.makeText(this, "Wykryto nowy model: " + ModelConfig.getModelDisplayName(newestModel),
                        Toast.LENGTH_SHORT).show();
            }
            updateGeminiUI();
        });
    }

    private void chooseProvider() {
        openChoices(R.string.provider_label, btnProvider);
        for (AiProvider option : AiProvider.values()) {
            addChoice(option.label, "", provider == option, () -> {
                if (provider != option) showProvider(option);
            });
        }
    }

    private void chooseModel() {
        openChoices(R.string.gemini_model, btnChooseModel);
        String selected = selectedModel();
        Set<String> favorites = favoritesFor("");
        for (String id : new TreeSet<>(favorites)) {
            addChoice(ModelConfig.getModelDisplayName(id), "Ulubiony", id.equals(selected), () -> selectGeminiModel(id));
        }
        for (ModelConfig.ModelOption option : ModelConfig.getSelectableModels(this)) {
            if (!favorites.contains(option.id)) {
                addChoice(option.displayName, option.description, option.id.equals(selected), () -> selectGeminiModel(option.id));
            }
        }
    }

    private void selectGeminiModel(String id) {
        geminiModelDraft = "";
        ModelConfig.setSelectedModel(this, id);
        updateGeminiUI();
    }

    private void chooseFavorite() {
        openChoices(R.string.favorite_models, findViewById(R.id.btnFavoriteModels));
        for (String id : new TreeSet<>(favoritesFor(currentEndpoint()))) {
            addChoice(id, "", id.equals(selectedModel()), () -> etModelId.setText(id));
        }
    }

    private OpenRouterRouting currentRouting() {
        return new OpenRouterRouting(routingMode,
                etRoutingEndpoint.getText().toString().trim().toLowerCase(java.util.Locale.ROOT));
    }

    private void updateRoutingUI() {
        boolean isOpenRouter = provider == AiProvider.OPENROUTER;
        findViewById(R.id.routingSettings).setVisibility(isOpenRouter ? View.VISIBLE : View.GONE);
        btnRouting.setText(routingMode.label);
        etRoutingEndpoint.setVisibility(isOpenRouter && routingMode == OpenRouterRouting.Mode.ENDPOINT
                ? View.VISIBLE : View.GONE);
    }

    private void chooseRouting() {
        openChoices(R.string.routing_title, btnRouting);
        for (OpenRouterRouting.Mode option : OpenRouterRouting.Mode.values()) {
            addChoice(option.label, "", option == routingMode, () -> {
                routingMode = option;
                updateRoutingUI();
            });
        }
    }

    private void setThinkingLabel(String label) {
        btnChooseThinking.setText(getString(R.string.thinking_button, label));
    }

    private void chooseTheme() {
        openChoices(R.string.theme_title, btnTheme);
        for (WatchTheme option : WatchTheme.values()) {
            View row = addChoice(option.label, "", theme == option, () -> {
                option.save(this);
                applyTheme(option);
            });
            TextView title = row.findViewById(R.id.tvModelTitle);
            title.setCompoundDrawablesRelative(option.swatch(this), null, null, null);
            title.setCompoundDrawablePadding((int) (8 * getResources().getDisplayMetrics().density));
        }
    }

    private void applyTheme(WatchTheme selected) {
        theme = selected;
        getWindow().getDecorView().setBackground(theme.backdrop(this));
        theme.stylePrimary(btnSave);
        btnTheme.setText(getString(R.string.theme_button, theme.label));
        updateKeyStatus();
    }

    private void chooseThinking() {
        openChoices(R.string.thinking_level, btnChooseThinking);
        if (provider != AiProvider.GEMINI) {
            for (ThinkingEffort option : ThinkingEffort.values()) {
                String description = option == ThinkingEffort.AUTO ? "Ustawienie modelu" : "";
                addChoice(option.label, description, option == thinkingEffort, () -> {
                    thinkingEffort = option;
                    setThinkingLabel(option.label);
                });
            }
            return;
        }
        int selected = ModelConfig.getThinkingBudget(this);
        for (int budget : THINKING_BUDGETS) {
            addChoice(ModelConfig.getThinkingLevelName(budget), budget + " tok.", budget == selected, () -> {
                ModelConfig.setThinkingBudget(this, budget);
                updateGeminiUI();
            });
        }
    }

    private void openChoices(int title, View trigger) {
        choicesTrigger = trigger;
        choicesList.removeViews(1, choicesList.getChildCount() - 1);
        ((TextView) findViewById(R.id.choicesTitle)).setText(title);
        choicesScroll.setAccessibilityPaneTitle(getString(title));
        settingsPanel.setVisibility(View.GONE);
        choicesScroll.setVisibility(View.VISIBLE);
        choicesScroll.scrollTo(0, 0);
    }

    private View addChoice(String name, String detail, boolean selected, Runnable choose) {
        View row = getLayoutInflater().inflate(R.layout.item_model_option, choicesList, false);
        ((TextView) row.findViewById(R.id.tvModelTitle)).setText(name);
        TextView subtitle = row.findViewById(R.id.tvModelSubtitle);
        subtitle.setText(detail);
        subtitle.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        row.setContentDescription(detail.isEmpty() ? name : name + ". " + detail);
        row.setSelected(selected);
        if (selected) {
            WatchTheme.setSurface(row, theme.selection(this));
            TextView check = row.findViewById(R.id.tvModelCheck);
            check.setText("✓");
            check.setTextColor(theme.accent);
        }
        row.setOnClickListener(v -> {
            choose.run();
            closeChoices();
        });
        choicesList.addView(row);
        return row;
    }

    private void closeChoices() {
        choicesScroll.setVisibility(View.GONE);
        settingsPanel.setVisibility(View.VISIBLE);
        choicesTrigger.requestFocus();
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        return ViewMotionHelper.scrollWithCrown(choicesScroll.getVisibility() == View.VISIBLE ? choicesScroll : mainSettings, event)
                || super.dispatchGenericMotionEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (choicesScroll.getVisibility() == View.VISIBLE) closeChoices();
        else super.onBackPressed();
    }

    private String currentEndpoint() {
        if (provider != AiProvider.CUSTOM) return "";
        try {
            return AiProvider.normalizeCustomEndpoint(etCustomEndpoint.getText().toString());
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private String selectedModel() {
        if (provider != AiProvider.GEMINI) return etModelId.getText().toString().trim();
        return geminiModelDraft.isEmpty() ? ModelConfig.getSelectedModel(this) : geminiModelDraft;
    }

    private Set<String> favoritesFor(String endpoint) {
        if (favoriteDraft != null && favoriteEndpoint.equals(endpoint)) return favoriteDraft;
        return ApiKeyStore.getFavorites(this, provider, endpoint);
    }

    private void updateFavoriteButton() {
        findViewById(R.id.btnFavoriteModels).setVisibility(
                provider != AiProvider.GEMINI && !favoritesFor(currentEndpoint()).isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void editInstructions() {
        if (keySetup != null) keySetup.dismiss();
        InstructionStore store = new InstructionStore(this);
        keySetup = new KeySetupDialog(this, getString(R.string.instructions_on_phone),
                new KeySetupServer.InstructionEditor(store::readDocument, store::saveDocument));
        keySetup.show();
    }

    private void enterApiKey() {
        if (keySetup != null) keySetup.dismiss();
        AiProvider targetProvider = provider;
        String endpoint = currentEndpoint();
        String selected = selectedModel();
        Set<String> favorites = favoritesFor(endpoint);
        String draftKey = etApiKey.getText().toString().trim();
        boolean canReuseKey = targetProvider != AiProvider.CUSTOM || endpoint.equals(ApiKeyStore.getCustomEndpoint(this));
        String existingKey = !draftKey.isEmpty() ? draftKey : canReuseKey ? ApiKeyStore.getApiKey(this, targetProvider) : "";
        keySetup = new KeySetupDialog(this, targetProvider.label, result -> {
            if (!result.key().isEmpty()) {
                etApiKey.setText(result.key());
                etApiKey.setVisibility(View.GONE);
            }
            if (result.favorites() != null) {
                favoriteDraft = result.favorites().isEmpty() ? Set.of()
                        : new TreeSet<>(Arrays.asList(result.favorites().split("\n")));
                favoriteEndpoint = endpoint;
                updateFavoriteButton();
            }
            if (!result.model().isEmpty()) {
                if (targetProvider == AiProvider.GEMINI) {
                    geminiModelDraft = result.model();
                    updateGeminiUI();
                } else {
                    etModelId.setText(result.model());
                }
            }
            if (result.apply()) {
                saveProvider();
            } else {
                Toast.makeText(this, "Odebrano ustawienia. Wybierz Zapisz i użyj.", Toast.LENGTH_SHORT).show();
            }
        }, this::showKeyKeyboard, key -> ModelCatalog.load(this, targetProvider, endpoint,
                key.isEmpty() ? existingKey : key, selected, favorites));
        keySetup.show();
    }

    private void showKeyKeyboard() {
        etApiKey.setVisibility(View.VISIBLE);
        etApiKey.requestFocus();
        etApiKey.post(() -> {
            InputMethodManager keyboard = getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.showSoftInput(etApiKey, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    @Override
    protected void onStop() {
        if (keySetup != null) {
            keySetup.dismiss();
            keySetup = null;
        }
        super.onStop();
    }

    private void saveProvider() {
        String key = etApiKey.getText().toString().trim();
        if (!key.isEmpty() && !ApiKeyStore.isValidKey(key)) {
            showFieldError(etApiKey, "Sprawdź, czy klucz API nie zawiera spacji.");
            return;
        }

        if (provider == AiProvider.OPENROUTER && routingMode == OpenRouterRouting.Mode.ENDPOINT
                && !OpenRouterRouting.validEndpoint(currentRouting().endpoint())) {
            showFieldError(etRoutingEndpoint, "Wpisz identyfikator endpointu, np. cohere/fp8.");
            return;
        }

        String model = etModelId.getText().toString().trim();
        if (model.isEmpty()) model = provider.defaultModel;
        String endpoint = "";
        if (provider == AiProvider.CUSTOM) {
            if (model.isEmpty()) {
                showFieldError(etModelId, "Wpisz ID modelu.");
                return;
            }
            try {
                endpoint = AiProvider.normalizeCustomEndpoint(etCustomEndpoint.getText().toString());
            } catch (IllegalArgumentException e) {
                showFieldError(etCustomEndpoint, e.getMessage());
                return;
            }
            if (key.isEmpty() && !endpoint.equals(ApiKeyStore.getCustomEndpoint(this))
                    && !ApiKeyStore.getApiKey(this, provider).isEmpty()) {
                String newEndpoint = endpoint;
                String newModel = model;
                new AlertDialog.Builder(this)
                        .setMessage("Zmiana adresu usunie zapisany klucz. Zapisać nowy adres?")
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.save_provider, (dialog, which) -> persistProvider(newModel, newEndpoint, ""))
                        .show();
                return;
            }
        }
        persistProvider(model, endpoint, key);
    }

    private void persistProvider(String model, String endpoint, String key) {
        Set<String> favorites = endpoint.equals(favoriteEndpoint) ? favoriteDraft : null;
        if (!ApiKeyStore.saveProvider(this, provider, model, endpoint, key, favorites, currentRouting(), thinkingEffort)) {
            Toast.makeText(this, "Nie udało się bezpiecznie zapisać ustawień.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (provider == AiProvider.GEMINI && !geminiModelDraft.isEmpty()) {
            ModelConfig.setSelectedModel(this, geminiModelDraft);
        }
        Toast.makeText(this, "Aktywny dostawca: " + provider.label, Toast.LENGTH_SHORT).show();
        finish();
    }

    private void setModelOptionsExpanded(boolean expanded) {
        modelOptions.setVisibility(expanded ? View.VISIBLE : View.GONE);
        btnModelOptions.setText(expanded ? R.string.model_options_collapse : R.string.model_options_expand);
    }

    private void checkKey() {
        String draft = etApiKey.getText().toString().trim();
        String key = draft.isEmpty() ? ApiKeyStore.getApiKey(this, AiProvider.OPENROUTER) : draft;
        if (!ApiKeyStore.isValidKey(key)) {
            tvCurrentKeyStatus.setText("Wklej klucz OpenRouter, aby go sprawdzić.");
            return;
        }
        int generation = ++keyCheckGeneration;
        btnCheckKey.setEnabled(false);
        tvCurrentKeyStatus.setText("Sprawdzam klucz w OpenRouter…");
        new Thread(() -> {
            String result;
            try {
                result = ProviderApiClient.checkOpenRouterKey(key);
            } catch (java.io.IOException | org.json.JSONException e) {
                result = "Nie udało się połączyć z OpenRouter. Sprawdź Wi-Fi.";
            }
            String status = result;
            runOnUiThread(() -> {
                if (generation != keyCheckGeneration || isFinishing() || isDestroyed()) return;
                btnCheckKey.setEnabled(true);
                tvCurrentKeyStatus.setTextColor(getColor(R.color.text_secondary));
                tvCurrentKeyStatus.setText(status);
            });
        }, "openrouter-key-check").start();
    }

    private void showFieldError(EditText field, String message) {
        if (field != etApiKey) setModelOptionsExpanded(true);
        field.setVisibility(View.VISIBLE);
        field.requestFocus();
        field.setError(message);
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void confirmRemoveApiKey() {
        new AlertDialog.Builder(this)
                .setMessage("Usunąć klucz API dla " + provider.label + "?")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.remove_key, (dialog, which) -> {
                    ApiKeyStore.removeApiKey(this, provider);
                    hasSavedKey = false;
                    etApiKey.setText("");
                    updateKeyStatus();
                })
                .show();
    }

    private void initViews() {
        mainSettings = findViewById(R.id.mainSettings);
        settingsPanel = findViewById(R.id.settingsPanel);
        modelOptions = findViewById(R.id.modelOptions);
        btnModelOptions = findViewById(R.id.btnModelOptions);
        btnCheckKey = findViewById(R.id.btnCheckKey);
        btnTheme = findViewById(R.id.btnTheme);
        btnTheme.setOnClickListener(v -> chooseTheme());
        btnModelOptions.setOnClickListener(v -> setModelOptionsExpanded(modelOptions.getVisibility() != View.VISIBLE));
        btnCheckKey.setOnClickListener(v -> checkKey());
        choicesScroll = findViewById(R.id.choicesScroll);
        choicesList = findViewById(R.id.choicesList);
        btnChooseModel = findViewById(R.id.btnChooseModel);
        btnChooseThinking = findViewById(R.id.btnChooseThinking);
        autoUpdateSwitch = findViewById(R.id.autoUpdateSwitch);

        geminiSettings = findViewById(R.id.geminiSettings);
        externalSettings = findViewById(R.id.externalSettings);
        customSettings = findViewById(R.id.customSettings);
        etApiKey = findViewById(R.id.etApiKey);
        etModelId = findViewById(R.id.etModelId);
        etCustomEndpoint = findViewById(R.id.etCustomEndpoint);
        btnProvider = findViewById(R.id.btnProvider);
        btnRouting = findViewById(R.id.btnRouting);
        etRoutingEndpoint = findViewById(R.id.etRoutingEndpoint);
        btnRouting.setOnClickListener(v -> chooseRouting());
        btnRemoveApiKey = findViewById(R.id.btnRemoveApiKey);
        btnEnterApiKey = findViewById(R.id.btnEnterApiKey);
        tvCurrentKeyStatus = findViewById(R.id.tvCurrentKeyStatus);
        btnSave = findViewById(R.id.btnSave);

        etApiKey.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updateKeyStatus(); }
        });
        btnChooseModel.setOnClickListener(v -> chooseModel());
        btnChooseThinking.setOnClickListener(v -> chooseThinking());
        autoUpdateSwitch.setOnCheckedChangeListener((button, checked) ->
                ModelConfig.setAutoUpdateEnabled(this, checked));
        findViewById(R.id.btnModelsOnPhone).setOnClickListener(v -> enterApiKey());
        findViewById(R.id.btnInstructions).setOnClickListener(v -> editInstructions());
        findViewById(R.id.btnFavoriteModels).setOnClickListener(v -> chooseFavorite());
        etCustomEndpoint.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { updateFavoriteButton(); }
        });
        btnProvider.setOnClickListener(v -> chooseProvider());
        btnEnterApiKey.setOnClickListener(v -> enterApiKey());
        btnRemoveApiKey.setOnClickListener(v -> confirmRemoveApiKey());
        btnSave.setOnClickListener(v -> saveProvider());
    }

    private void updateGeminiUI() {
        btnChooseModel.setText(ModelConfig.getModelDisplayName(selectedModel()));
        setThinkingLabel(ModelConfig.getThinkingLevelName(this));
        autoUpdateSwitch.setChecked(ModelConfig.isAutoUpdateEnabled(this));
    }

    private void updateKeyStatus() {
        keyCheckGeneration++;
        boolean hasDraft = etApiKey.length() > 0;
        btnCheckKey.setVisibility(provider == AiProvider.OPENROUTER && (hasDraft || hasSavedKey) ? View.VISIBLE : View.GONE);
        btnCheckKey.setEnabled(true);
        tvCurrentKeyStatus.setText(hasDraft ? R.string.key_pending : hasSavedKey ? R.string.key_saved : R.string.key_missing);
        tvCurrentKeyStatus.setTextColor(hasDraft || hasSavedKey ? theme.accent : getColor(R.color.text_secondary));
        btnEnterApiKey.setText(hasSavedKey ? R.string.change_api_key : R.string.enter_api_key);
        btnRemoveApiKey.setVisibility(hasSavedKey ? View.VISIBLE : View.GONE);
    }
}
