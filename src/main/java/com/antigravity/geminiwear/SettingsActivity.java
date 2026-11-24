package com.antigravity.geminiwear;

import android.app.Activity;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class SettingsActivity extends Activity {
    private LinearLayout llModelsContainer;
    private final List<ModelChipHolder> modelChipHolders = new ArrayList<>();

    private LinearLayout btnThinkingOff, btnThinkingLow, btnThinkingMedium, btnThinkingHigh, btnThinkingExtended;
    private TextView tvThinkingOffCheck, tvThinkingLowCheck, tvThinkingMediumCheck, tvThinkingHighCheck, tvThinkingExtendedCheck;

    private LinearLayout btnAutoUpdateToggle;
    private TextView tvAutoUpdateStatus;

    private EditText etApiKey;
    private TextView tvCurrentKeyStatus;
    private Button btnSave;

    private String currentSelectedModel;
    private int currentThinkingBudget;
    private boolean currentAutoUpdate;

    private static class ModelChipHolder {
        final String modelId;
        final LinearLayout container;
        final TextView titleView;
        final TextView checkView;

        ModelChipHolder(String modelId, LinearLayout container, TextView titleView, TextView checkView) {
            this.modelId = modelId;
            this.container = container;
            this.titleView = titleView;
            this.checkView = checkView;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        currentSelectedModel = ModelConfig.getSelectedModel(this);
        currentThinkingBudget = ModelConfig.getThinkingBudget(this);
        currentAutoUpdate = ModelConfig.isAutoUpdateEnabled(this);

        initViews();
        populateModelOptions();
        setupTouchFeedback();
        updateUI();

        // Check for model updates in background on settings open
        GeminiApiClient.checkForModelUpdates(this, ApiKeyStore.getApiKey(this), new GeminiApiClient.ModelsDiscoveryCallback() {
            @Override
            public void onDiscovered(String newestModel, boolean isNewer) {
                if (!isFinishing()) {
                    if (isNewer) {
                        Toast.makeText(SettingsActivity.this, "Wykryto nowy model: " + ModelConfig.getModelDisplayName(newestModel), Toast.LENGTH_SHORT).show();
                    }
                    populateModelOptions();
                    updateUI();
                }
            }
        });
    }

    private void initViews() {
        llModelsContainer = findViewById(R.id.llModelsContainer);

        btnThinkingOff = findViewById(R.id.btnThinkingOff);
        btnThinkingLow = findViewById(R.id.btnThinkingLow);
        btnThinkingMedium = findViewById(R.id.btnThinkingMedium);
        btnThinkingHigh = findViewById(R.id.btnThinkingHigh);
        btnThinkingExtended = findViewById(R.id.btnThinkingExtended);

        tvThinkingOffCheck = findViewById(R.id.tvThinkingOffCheck);
        tvThinkingLowCheck = findViewById(R.id.tvThinkingLowCheck);
        tvThinkingMediumCheck = findViewById(R.id.tvThinkingMediumCheck);
        tvThinkingHighCheck = findViewById(R.id.tvThinkingHighCheck);
        tvThinkingExtendedCheck = findViewById(R.id.tvThinkingExtendedCheck);

        btnAutoUpdateToggle = findViewById(R.id.btnAutoUpdateToggle);
        tvAutoUpdateStatus = findViewById(R.id.tvAutoUpdateStatus);

        etApiKey = findViewById(R.id.etApiKey);
        tvCurrentKeyStatus = findViewById(R.id.tvCurrentKeyStatus);
        btnSave = findViewById(R.id.btnSave);

        // Thinking budget listeners
        btnThinkingOff.setOnClickListener(v -> selectThinking(ModelConfig.THINKING_OFF));
        btnThinkingLow.setOnClickListener(v -> selectThinking(ModelConfig.THINKING_LOW));
        btnThinkingMedium.setOnClickListener(v -> selectThinking(ModelConfig.THINKING_MEDIUM));
        btnThinkingHigh.setOnClickListener(v -> selectThinking(ModelConfig.THINKING_HIGH));
        btnThinkingExtended.setOnClickListener(v -> selectThinking(ModelConfig.THINKING_EXTENDED));

        // Auto update toggle
        btnAutoUpdateToggle.setOnClickListener(v -> {
            currentAutoUpdate = !currentAutoUpdate;
            ModelConfig.setAutoUpdateEnabled(this, currentAutoUpdate);
            updateAutoUpdateUI();
            Toast.makeText(this, currentAutoUpdate ? "Auto-aktualizacja włączona" : "Auto-aktualizacja wyłączona", Toast.LENGTH_SHORT).show();
        });

        // Save button
        btnSave.setOnClickListener(v -> {
            String key = etApiKey.getText().toString().trim();
            if (!key.isEmpty()) {
                ApiKeyStore.setApiKey(this, key);
            }
            Toast.makeText(this, "Zapisano ustawienia!", Toast.LENGTH_SHORT).show();
            finish();
        });
    }

    private void populateModelOptions() {
        llModelsContainer.removeAllViews();
        modelChipHolders.clear();

        LayoutInflater inflater = LayoutInflater.from(this);
        List<ModelConfig.ModelOption> options = ModelConfig.getSelectableModels(this);

        for (final ModelConfig.ModelOption opt : options) {
            LinearLayout chip = (LinearLayout) inflater.inflate(R.layout.item_model_option, llModelsContainer, false);
            TextView tvTitle = chip.findViewById(R.id.tvModelTitle);
            TextView tvSubtitle = chip.findViewById(R.id.tvModelSubtitle);
            TextView tvCheck = chip.findViewById(R.id.tvModelCheck);

            tvTitle.setText(opt.displayName);
            tvSubtitle.setText(opt.description);

            ViewMotionHelper.applyTouchFeedback(chip);
            chip.setOnClickListener(v -> selectModel(opt.id));

            llModelsContainer.addView(chip);
            modelChipHolders.add(new ModelChipHolder(opt.id, chip, tvTitle, tvCheck));
        }
    }

    private void setupTouchFeedback() {
        ViewMotionHelper.applyTouchFeedback(btnThinkingOff);
        ViewMotionHelper.applyTouchFeedback(btnThinkingLow);
        ViewMotionHelper.applyTouchFeedback(btnThinkingMedium);
        ViewMotionHelper.applyTouchFeedback(btnThinkingHigh);
        ViewMotionHelper.applyTouchFeedback(btnThinkingExtended);

        ViewMotionHelper.applyTouchFeedback(btnAutoUpdateToggle);
        ViewMotionHelper.applyTouchFeedback(btnSave);
    }

    private void selectModel(String model) {
        currentSelectedModel = model;
        ModelConfig.setSelectedModel(this, model);
        updateModelUI();
    }

    private void selectThinking(int budget) {
        currentThinkingBudget = budget;
        ModelConfig.setThinkingBudget(this, budget);
        updateThinkingUI();
    }

    private void updateUI() {
        updateModelUI();
        updateThinkingUI();
        updateAutoUpdateUI();
        updateKeyStatus();
    }

    private void updateModelUI() {
        for (ModelChipHolder holder : modelChipHolders) {
            boolean selected = holder.modelId.equals(currentSelectedModel);
            setChipState(holder.container, holder.checkView, selected);
            holder.titleView.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
    }

    private void updateThinkingUI() {
        setChipState(btnThinkingOff, tvThinkingOffCheck, currentThinkingBudget == ModelConfig.THINKING_OFF);
        setChipState(btnThinkingLow, tvThinkingLowCheck, currentThinkingBudget == ModelConfig.THINKING_LOW);
        setChipState(btnThinkingMedium, tvThinkingMediumCheck, currentThinkingBudget == ModelConfig.THINKING_MEDIUM);
        setChipState(btnThinkingHigh, tvThinkingHighCheck, currentThinkingBudget == ModelConfig.THINKING_HIGH);
        setChipState(btnThinkingExtended, tvThinkingExtendedCheck, currentThinkingBudget == ModelConfig.THINKING_EXTENDED);
    }

    private void setChipState(LinearLayout container, TextView checkView, boolean selected) {
        container.setBackgroundResource(selected ? R.drawable.bg_chip_selected : R.drawable.bg_chip_unselected);
        checkView.setText(selected ? "✓" : "");
    }

    private void updateAutoUpdateUI() {
        tvAutoUpdateStatus.setText(currentAutoUpdate ? "WŁ" : "WYŁ");
        tvAutoUpdateStatus.setTextColor(currentAutoUpdate ? 0xFF4E88FF : 0xFF888888);
    }

    private void updateKeyStatus() {
        String key = ApiKeyStore.getApiKey(this);
        if (key != null && !key.isEmpty()) {
            String masked = (key.length() > 8) ? (key.substring(0, 4) + "..." + key.substring(key.length() - 4)) : "Aktywny";
            tvCurrentKeyStatus.setText("Klucz: " + masked);
            tvCurrentKeyStatus.setTextColor(0xFF4E88FF);
        } else {
            tvCurrentKeyStatus.setText("Status: Brak klucza");
            tvCurrentKeyStatus.setTextColor(0xFFFF5252);
        }
    }
}
