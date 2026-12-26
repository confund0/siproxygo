package com.siproxygo.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.siproxygo.R;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.GlueError;
import com.siproxygo.bisat.RegisterHandler;
import com.siproxygo.bisat.RegistrationForms;
import com.siproxygo.entities.Account;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import okhttp3.HttpUrl;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class RegistrationStep {

    enum Next {
        HIDDEN,
        DISABLED,
        ENABLED
    }

    record Fetched(
            JSONObject registration,
            Account.State error,
            String detail,
            Map<String, Integer> fieldErrors) {
        Fetched(final JSONObject registration, final Account.State error) {
            this(registration, error, "", Map.of());
        }

        Fetched(
                final JSONObject registration,
                final Account.State error,
                final Map<String, Integer> fieldErrors) {
            this(registration, error, "", fieldErrors);
        }
    }

    private RegistrationStep() {}

    static Fetched fetch(final Context context, final String config) {
        final String raw = RegisterHandler.calls.registrationForm(config);
        final JSONObject registration;
        try {
            final JSONObject result = new JSONObject(raw);
            final GlueError error = GlueError.of(result);
            if (error != null) {
                BisatLog.d("create_account_form", "code", error.code(), "error", error);
                final Account.State state = RegisterHandler.stateFor(context, error.code());
                return new Fetched(null, state, describe(context, error, state), Map.of());
            }
            registration = result.getJSONObject("value");
        } catch (final JSONException e) {
            BisatLog.w("create_account_form_bad");
            return new Fetched(null, Account.State.REGISTRATION_FAILED);
        }
        final boolean usable = RegistrationForms.usable(registration);
        BisatLog.d("create_account_form", "usable", usable, "has_url", webUrl(registration) != null);
        if (!usable && webUrl(registration) == null) {
            return new Fetched(null, Account.State.REGISTRATION_FAILED);
        }
        final JSONObject ocr = RegistrationForms.field(RegistrationForms.fields(registration), "ocr");
        if (usable && ocr != null && RegistrationForms.captcha(ocr) == null) {
            BisatLog.d("create_account_captcha_missing");
            return new Fetched(null, Account.State.REGISTRATION_FAILED);
        }
        return new Fetched(registration, null);
    }

    private static final Set<String> KNOWN_CODES =
            Set.of(
                    "nameTaken",
                    "rateLimited",
                    "weakPassword",
                    "captchaFailed",
                    "noInBandRegistration",
                    "auth",
                    "tls",
                    "tlsCert",
                    "proxy",
                    "net");

    private static String describe(
            final Context context, final GlueError error, final Account.State state) {
        if (KNOWN_CODES.contains(error.code())) {
            return context.getString(state.getReadableId());
        } else if (!error.text().isEmpty()) {
            return error.text();
        } else if (!error.serverText().isEmpty()) {
            return error.serverText();
        }
        return error.toString();
    }

    static Fetched submit(final Context context, final String config, final JSONObject registration) {
        final String raw = RegisterHandler.calls.register(config, registration.toString());
        final GlueError error;
        try {
            error = GlueError.of(new JSONObject(raw));
        } catch (final JSONException e) {
            BisatLog.w("create_account_register_bad");
            return new Fetched(registration, Account.State.REGISTRATION_FAILED);
        }
        if (error == null) {
            BisatLog.d("create_account_registered");
            return null;
        }
        BisatLog.d("create_account_register", "code", error.code(), "error", error);
        final Account.State state = RegisterHandler.stateFor(context, error.code());
        return switch (error.code()) {
            case "nameTaken" -> new Fetched(registration, null, Map.of("username", state.getReadableId()));
            case "weakPassword" -> new Fetched(registration, null, Map.of("password", state.getReadableId()));
            case "captchaFailed" -> fetchAgain(context, config, registration, state);
            default -> new Fetched(registration, state, describe(context, error, state), Map.of());
        };
    }

    private static Fetched fetchAgain(
            final Context context,
            final String config,
            final JSONObject old,
            final Account.State state) {
        final Fetched fresh = fetch(context, config);
        if (fresh.registration() == null) {
            return fresh;
        }
        final JSONArray fields = RegistrationForms.fields(fresh.registration());
        try {
            RegistrationForms.setValue(fields, "username", value(old, "username"));
            RegistrationForms.setValue(fields, "password", value(old, "password"));
        } catch (final JSONException e) {
            throw new IllegalStateException(e);
        }
        return new Fetched(fresh.registration(), null, Map.of("ocr", state.getReadableId()));
    }

    static Map<String, Integer> missingRequired(final JSONObject registration) {
        final Map<String, Integer> missing = new HashMap<>();
        final JSONArray fields = RegistrationForms.fields(registration);
        for (int i = 0; i < fields.length(); i++) {
            final JSONObject field = fields.optJSONObject(i);
            if (field == null || !field.optBoolean("required")) {
                continue;
            }
            final String type = field.optString("type");
            final boolean input = "text-single".equals(type) || "text-private".equals(type);
            if (input && first(field).trim().isEmpty()) {
                missing.put(field.optString("var"), R.string.this_field_is_required);
            }
        }
        return missing;
    }

    static String value(final JSONObject registration, final String var) {
        final JSONObject field = RegistrationForms.field(RegistrationForms.fields(registration), var);
        return field == null ? "" : first(field);
    }

    static Next render(final LinearLayout container, final Fetched fetched, final Runnable retry) {
        container.removeAllViews();
        final Context context = container.getContext();
        if (fetched == null) {
            container.addView(new ProgressBar(context));
            return Next.HIDDEN;
        }
        if (fetched.error() != null && fetched.registration() == null) {
            container.addView(errorText(context, fetched));
            container.addView(button(context, R.string.try_again, v -> retry.run()));
            return Next.HIDDEN;
        }
        final JSONObject registration = fetched.registration();
        final String instructions = registration.optString("instructions");
        if (!instructions.isEmpty()) {
            container.addView(text(context, instructions));
        }
        if (!RegistrationForms.usable(registration)) {
            final Uri url = Uri.parse(webUrl(registration).toString());
            container.addView(
                    button(
                            context,
                            R.string.open_website,
                            v -> context.startActivity(new Intent(Intent.ACTION_VIEW, url))));
            return Next.HIDDEN;
        }
        boolean complete = true;
        final JSONArray fields = RegistrationForms.fields(registration);
        for (int i = 0; i < fields.length(); i++) {
            final JSONObject field = fields.optJSONObject(i);
            if (field != null
                    && !addField(container, field, fetched.fieldErrors())
                    && field.optBoolean("required")) {
                complete = false;
            }
        }
        if (fetched.error() != null) {
            container.addView(errorText(context, fetched));
        }
        return complete ? Next.ENABLED : Next.DISABLED;
    }

    private static TextView errorText(final Context context, final Fetched fetched) {
        final String detail = fetched.detail();
        final TextView view =
                text(
                        context,
                        detail.isEmpty()
                                ? context.getString(fetched.error().getReadableId())
                                : detail);
        view.setTextColor(
                fetched.error() == Account.State.REGISTRATION_PLEASE_WAIT
                        ? ContextCompat.getColor(context, R.color.amber_700)
                        : MaterialColors.getColor(
                                view, androidx.appcompat.R.attr.colorError));
        view.setPadding(0, dp(context, 12), 0, 0);
        return view;
    }

    private static int dp(final Context context, final int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    private static boolean addField(
            final LinearLayout container, final JSONObject field, final Map<String, Integer> errors) {
        final Context context = container.getContext();
        final String var = field.optString("var");
        final String label = field.optString("label").isEmpty() ? var : field.optString("label");
        switch (field.optString("type")) {
            case "hidden" -> {}
            case "fixed" -> container.addView(text(context, String.join("\n", values(field))));
            case "boolean" -> {
                final MaterialCheckBox box = new MaterialCheckBox(context);
                box.setTag(var);
                box.setText(label);
                final String value = first(field);
                box.setChecked("1".equals(value) || "true".equals(value));
                box.setOnCheckedChangeListener((b, checked) -> put(field, checked ? "1" : "0"));
                container.addView(box);
            }
            case "list-single" -> addList(container, field, label);
            case "text-single", "text-private" -> addText(container, field, label, errors.get(var));
            default -> {
                container.addView(
                        text(context, context.getString(R.string.create_account_field_not_supported, label)));
                return false;
            }
        }
        return true;
    }

    private static void addText(
            final LinearLayout container,
            final JSONObject field,
            final String label,
            final Integer error) {
        final Context context = container.getContext();
        final Bitmap image = RegistrationForms.captcha(field);
        if (image != null) {
            final ImageView view = new ImageView(context);
            view.setAdjustViewBounds(true);
            view.setImageBitmap(image);
            container.addView(view);
        }
        final TextInputLayout layout = new TextInputLayout(context);
        layout.setHint(label);
        final TextInputEditText input = new TextInputEditText(layout.getContext());
        input.setTag(field.optString("var"));
        final boolean secret = "text-private".equals(field.optString("type"));
        input.setInputType(
                secret
                        ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                        : InputType.TYPE_CLASS_TEXT);
        input.setText(first(field));
        input.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            final CharSequence s, final int start, final int count, final int after) {}

                    @Override
                    public void onTextChanged(
                            final CharSequence s, final int start, final int before, final int count) {}

                    @Override
                    public void afterTextChanged(final Editable s) {
                        put(field, s.toString());
                    }
                });
        layout.addView(input);
        if (secret) {
            layout.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        }
        if (error != null) {
            layout.setError(context.getString(error));
        }
        container.addView(layout);
    }

    private static void addList(
            final LinearLayout container, final JSONObject field, final String label) {
        final Context context = container.getContext();
        final JSONArray options =
                field.optJSONArray("options") == null ? new JSONArray() : field.optJSONArray("options");
        final List<String> labels = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < options.length(); i++) {
            final JSONObject option = options.optJSONObject(i);
            final String value = option == null ? "" : option.optString("value");
            final String text = option == null ? "" : option.optString("label");
            labels.add(text.isEmpty() ? value : text);
            if (value.equals(first(field))) {
                selected = i;
            }
        }
        container.addView(text(context, label));
        final Spinner spinner = new Spinner(context);
        spinner.setTag(field.optString("var"));
        spinner.setAdapter(
                new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, labels));
        spinner.setSelection(selected);
        spinner.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(
                            final AdapterView<?> parent, final View view, final int position, final long id) {
                        final JSONObject option = options.optJSONObject(position);
                        put(field, option == null ? "" : option.optString("value"));
                    }

                    @Override
                    public void onNothingSelected(final AdapterView<?> parent) {}
                });
        container.addView(spinner);
    }

    private static HttpUrl webUrl(final JSONObject registration) {
        final String url = registration.optString("url");
        return url.isEmpty() ? null : HttpUrl.parse(url);
    }

    private static List<String> values(final JSONObject field) {
        final JSONArray values = field.optJSONArray("values");
        final List<String> out = new ArrayList<>();
        for (int i = 0; values != null && i < values.length(); i++) {
            out.add(values.optString(i));
        }
        return out;
    }

    private static String first(final JSONObject field) {
        final List<String> values = values(field);
        return values.isEmpty() ? "" : values.get(0);
    }

    private static void put(final JSONObject field, final String value) {
        try {
            field.put("values", new JSONArray().put(value));
        } catch (final JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static TextView text(final Context context, final String text) {
        final TextView view = new TextView(context);
        view.setText(text);
        return view;
    }

    private static MaterialButton button(
            final Context context, final int text, final View.OnClickListener listener) {
        final MaterialButton button = new MaterialButton(context);
        button.setText(text);
        button.setOnClickListener(listener);
        return button;
    }
}
