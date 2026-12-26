package com.ez.zalopatch;

import android.app.Activity;
import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.IntStream;

public final class TranslationApiDialog {
    public static final int PROMPT_MAX_CHARS = 1000;
    /** Order matches {@code zp_translate_api_providers}; the last entry is Custom. */
    static final String[] PROVIDER_ENDPOINTS = {
            TranslationApiConfig.DEFAULT_ENDPOINT,
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            "https://openrouter.ai/api/v1/chat/completions",
            "https://api.deepseek.com/chat/completions",
            "https://api.groq.com/openai/v1/chat/completions",
            "http://localhost:11434/v1/chat/completions"};
    static final int PROVIDER_CUSTOM = PROVIDER_ENDPOINTS.length;
    private static final Map<String, Integer> ENDPOINT_ERRORS = Map.of(
            "empty", R.string.zp_translate_api_endpoint_empty,
            "has_query_or_fragment", R.string.zp_translate_api_endpoint_query_fragment,
            "has_credentials", R.string.zp_translate_api_endpoint_credentials,
            "insecure", R.string.zp_translate_api_endpoint_insecure);
    private static final Map<TranslationEngine.FailureKind, Integer> FAILURE_LABELS = Map.of(
            TranslationEngine.FailureKind.NOT_CONFIGURED, R.string.zp_tr_err_setup,
            TranslationEngine.FailureKind.AUTH, R.string.zp_tr_err_auth,
            TranslationEngine.FailureKind.RATE_LIMITED, R.string.zp_tr_err_rate,
            TranslationEngine.FailureKind.QUOTA, R.string.zp_tr_err_quota,
            TranslationEngine.FailureKind.MODEL_UNAVAILABLE, R.string.zp_tr_err_model,
            TranslationEngine.FailureKind.TIMEOUT, R.string.zp_tr_err_timeout,
            TranslationEngine.FailureKind.NETWORK, R.string.zp_tr_err_network,
            TranslationEngine.FailureKind.SERVER, R.string.zp_tr_err_server);

    private TranslationApiDialog() {}

    static int endpointErrorRes(String problem) {
        return ENDPOINT_ERRORS.getOrDefault(problem, R.string.zp_translate_api_endpoint_malformed);
    }

    /** Short localized label for a translation failure, shared by the chat bar, compose strip, and this dialog. */
    public static int failureLabel(TranslationEngine.FailureKind kind) {
        return FAILURE_LABELS.getOrDefault(kind, R.string.zp_tr_err_failed);
    }

    /** Provider index for an endpoint's host, or {@link #PROVIDER_CUSTOM}. */
    static int inferProvider(String endpoint) {
        String host = hostOf(endpoint);
        return IntStream.range(0, PROVIDER_ENDPOINTS.length).filter(i -> !host.isEmpty() && host.equals(hostOf(PROVIDER_ENDPOINTS[i])))
                .findFirst().orElse(PROVIDER_CUSTOM);
    }

    private static String hostOf(String endpoint) {
        try { return Objects.requireNonNullElse(new URI(endpoint.trim()).getHost(), "").toLowerCase(Locale.ROOT); }
        catch (Exception malformed) { return ""; }
    }

    public static String summary(Context storageContext, Context uiContext) {
        TranslationApiConfig cfg = TranslationApiStore.load(storageContext);
        return cfg.isConfigured() ? cfg.model
                : uiContext.getString(R.string.zp_translate_api_not_configured);
    }

    public static void show(Activity activity, Context storageContext, Context c, Runnable onSaved) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        TranslationApiConfig current = TranslationApiStore.load(storageContext);
        String[] providers = c.getResources().getStringArray(R.array.zp_translate_api_providers);
        TextInputLayout providerBox = new TextInputLayout(c, null, com.google.android.material.R.attr.textInputOutlinedExposedDropdownMenuStyle);
        MaterialAutoCompleteTextView provider = new MaterialAutoCompleteTextView(providerBox.getContext());
        provider.setInputType(InputType.TYPE_NULL); providerBox.addView(provider); providerBox.setHint(R.string.zp_translate_api_provider);
        provider.setSimpleItems(providers); provider.setText(providers[inferProvider(current.endpoint)], false);
        TextInputLayout endpointBox = box(c, R.string.zp_translate_api_endpoint_hint, current.endpoint, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        TextInputLayout keyBox = box(c, R.string.zp_translate_api_key_hint, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        TextInputLayout modelBox = box(c, R.string.zp_translate_api_model_hint, current.model, InputType.TYPE_CLASS_TEXT);
        TextInputLayout promptBox = box(c, R.string.zp_translate_api_prompt_hint, current.customPrompt, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        promptBox.setHelperText(c.getString(R.string.zp_translate_api_prompt_helper));
        promptBox.setCounterEnabled(true); promptBox.setCounterMaxLength(PROMPT_MAX_CHARS);
        promptBox.getEditText().setFilters(new InputFilter[]{new InputFilter.LengthFilter(PROMPT_MAX_CHARS)}); promptBox.getEditText().setMaxLines(4);
        boolean[] clearKey = {false};
        if (!current.apiKey.isEmpty()) {
            keyBox.setHint(c.getString(R.string.zp_translate_api_key_saved_hint, current.maskedApiKey()));
            keyBox.setEndIconMode(TextInputLayout.END_ICON_CUSTOM); keyBox.setEndIconContentDescription(R.string.zp_clear);
            keyBox.setEndIconDrawable(com.google.android.material.R.drawable.mtrl_ic_cancel);
            keyBox.setEndIconOnClickListener(v -> { clearKey[0] = true; keyBox.setHint(R.string.zp_translate_api_key_hint); keyBox.setEndIconVisible(false); });
        }
        MaterialButton modelsBtn = new MaterialButton(c, null, com.google.android.material.R.attr.borderlessButtonStyle);
        modelsBtn.setText(R.string.zp_translate_api_models);
        MaterialButton advBtn = new MaterialButton(c, null, com.google.android.material.R.attr.borderlessButtonStyle);
        advBtn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        advBtn.setPadding(0, 0, 0, 0);
        boolean[] advOpen = {inferProvider(current.endpoint) == PROVIDER_CUSTOM || !current.customPrompt.isEmpty()};
        Runnable syncAdv = () -> {
            int vis = advOpen[0] ? View.VISIBLE : View.GONE;
            endpointBox.setVisibility(vis);
            promptBox.setVisibility(vis);
            advBtn.setText((advOpen[0] ? "▾ " : "▸ ") + c.getString(R.string.zp_translate_api_advanced));
        };
        advBtn.setOnClickListener(v -> { advOpen[0] = !advOpen[0]; syncAdv.run(); });
        LinearLayout modelRow = new LinearLayout(c), statusRow = new LinearLayout(c);
        modelRow.setGravity(Gravity.CENTER_VERTICAL); statusRow.setGravity(Gravity.CENTER_VERTICAL); statusRow.setVisibility(View.GONE);
        modelRow.addView(modelBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)); modelRow.addView(modelsBtn);
        TextView status = new TextView(c);
        status.setTextIsSelectable(true); status.setPadding(dp(c, 8), 0, 0, 0);
        statusRow.addView(new ProgressBar(c, null, android.R.attr.progressBarStyleSmall), new LinearLayout.LayoutParams(dp(c, 16), dp(c, 16))); statusRow.addView(status);
        LinearLayout form = new LinearLayout(c);
        form.setOrientation(LinearLayout.VERTICAL); form.setPadding(dp(c, 20), 0, dp(c, 20), 0);
        for (View v : new View[]{providerBox, keyBox, modelRow, advBtn, endpointBox, promptBox, statusRow}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(c, 8); form.addView(v, lp);
        }
        syncAdv.run();
        ScrollView scroll = new ScrollView(c);
        scroll.addView(form);
        AlertDialog dialog = new MaterialAlertDialogBuilder(c).setTitle(R.string.zp_translate_api_title).setView(scroll)
                .setPositiveButton(R.string.zp_save, null).setNeutralButton(R.string.zp_translate_api_test, null).setNegativeButton(R.string.zp_cancel, null).create();
        // Test and Models results stay visible until any field changes.
        for (TextInputLayout b : new TextInputLayout[]{endpointBox, keyBox, modelBox, promptBox}) {
            b.getEditText().addTextChangedListener(afterChange(() -> { statusRow.setVisibility(View.GONE); endpointBox.setError(null); }));
        }
        provider.setOnItemClickListener((parent, view, which, id) -> {
            if (which < PROVIDER_ENDPOINTS.length) endpointBox.getEditText().setText(PROVIDER_ENDPOINTS[which]);
            if (which == 0) modelBox.getEditText().setText(TranslationApiConfig.DEFAULT_MODEL);
            if (which == PROVIDER_CUSTOM) { advOpen[0] = true; syncAdv.run(); }
        });
        Supplier<TranslationApiConfig> read = () -> current.withEdited(text(endpointBox), text(keyBox), text(modelBox), text(promptBox), clearKey[0] && text(keyBox).isBlank());
        BooleanSupplier endpointOk = () -> {
            String raw = text(endpointBox).trim(), problem = raw.isEmpty() ? "" : TranslationApiConfig.validateEndpoint(raw);
            if (!problem.isEmpty() && !advOpen[0]) { advOpen[0] = true; syncAdv.run(); }
            endpointBox.setError(problem.isEmpty() ? null : c.getString(R.string.zp_translate_api_invalid_endpoint, c.getString(endpointErrorRes(problem))));
            return problem.isEmpty();
        };
        BiConsumer<View, Function<TranslationApiConfig, TranslationEngine.Outcome>> run = (button, call) -> {
            if (!endpointOk.getAsBoolean()) return;
            int busyRes = button == modelsBtn ? R.string.zp_translate_api_loading_models : R.string.zp_translate_api_testing;
            TranslationApiConfig candidate = read.get();
            button.setEnabled(false); showStatus(statusRow, null, busyRes);
            new Thread(() -> {
                TranslationEngine.Outcome out = call.apply(candidate);
                activity.runOnUiThread(() -> { if (dialog.isShowing()) { button.setEnabled(true); showStatus(statusRow, out, busyRes); } });
            }, "zp-api-check").start();
        };
        modelsBtn.setOnClickListener(v -> run.accept(v, cfg -> {
            TranslationEngine.ModelListOutcome res = TranslationEngine.listModels(cfg);
            CharSequence[] items = res.models().toArray(new CharSequence[0]);
            activity.runOnUiThread(() -> Optional.of(items).filter(i -> res.ok() && dialog.isShowing()).ifPresent(i -> new MaterialAlertDialogBuilder(c)
                    .setTitle(R.string.zp_translate_api_model_hint).setItems(i, (d2, which) -> modelBox.getEditText().setText(i[which])).show()));
            return new TranslationEngine.Outcome("", "", TranslationEngine.Route.AI, res.error(), res.failureKind(), 0L, TranslationEngine.FailureKind.NONE, "");
        }));
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (!endpointOk.getAsBoolean()) return;
                if (!TranslationApiStore.save(storageContext, read.get())) { Toast.makeText(c, R.string.zp_settings_save_failed, Toast.LENGTH_SHORT).show(); return; }
                onSaved.run(); dialog.dismiss();
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> run.accept(v, TranslationEngine::testCustomApi));
        });
        dialog.show();
    }

    /** Null outcome shows the spinner; a model-list success arrives with an empty error and hides the row. */
    private static void showStatus(LinearLayout row, TranslationEngine.Outcome out, int busyLabelRes) {
        Context c = row.getContext();
        TextView text = (TextView) row.getChildAt(1);
        boolean busy = out == null, ok = !busy && out.ok(), listed = !busy && !ok && out.failureKind == TranslationEngine.FailureKind.NONE;
        row.setVisibility(listed ? View.GONE : View.VISIBLE); row.getChildAt(0).setVisibility(busy ? View.VISIBLE : View.GONE);
        text.setTextColor(ContextCompat.getColor(c, busy || ok ? R.color.zp_on_surface : R.color.zp_status_error));
        text.setText(busy ? c.getString(busyLabelRes) : ok ? c.getString(R.string.zp_translate_api_test_ok, out.translatedText)
                : c.getString(failureLabel(out.failureKind)) + (out.error.isEmpty() ? "" : "\n" + out.error));
    }

    private static String text(TextInputLayout box) { return String.valueOf(box.getEditText().getText()); }

    private static TextInputLayout box(Context c, int hintRes, String value, int inputType) {
        TextInputLayout box = new TextInputLayout(c, null, com.google.android.material.R.attr.textInputOutlinedStyle);
        TextInputEditText edit = new TextInputEditText(box.getContext());
        edit.setInputType(inputType);
        edit.setText(value);
        box.addView(edit);
        box.setHint(hintRes);
        return box;
    }

    public static TextWatcher afterChange(Runnable action) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int n) {}
            @Override public void afterTextChanged(Editable s) { action.run(); }
        };
    }

    private static int dp(Context context, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }
}
