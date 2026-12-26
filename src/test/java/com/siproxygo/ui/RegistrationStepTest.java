package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.siproxygo.R;
import com.siproxygo.bisat.RegisterHandler;
import com.siproxygo.entities.Account;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RegistrationStepTest {

    private final RegisterHandler.Calls original = RegisterHandler.calls;
    private String formResult;
    private String registerResult = "{\"value\":null,\"error\":null}";
    private final List<String> configs = new ArrayList<>();
    private final List<String> registered = new ArrayList<>();
    private Context context;
    private LinearLayout container;
    private int retries;

    @Before
    public void setUp() {
        context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Conversations3);
        container = new LinearLayout(context);
        RegisterHandler.calls =
                new RegisterHandler.Calls() {
                    @Override
                    public String registrationForm(final String configJson) {
                        configs.add(configJson);
                        return formResult;
                    }

                    @Override
                    public String register(final String configJson, final String registration) {
                        registered.add(registration);
                        return registerResult;
                    }
                };
    }

    private static String error(final String code) {
        return "{\"value\":null,\"error\":{\"code\":\"" + code + "\",\"text\":\"no\"}}";
    }

    private void type(final String var, final String text) {
        ((TextView) container.findViewWithTag(var)).setText(text);
    }

    private CharSequence errorOf(final String var) {
        for (final TextInputLayout layout : all(container, TextInputLayout.class)) {
            if (layout.getEditText() != null && var.equals(layout.getEditText().getTag())) {
                return layout.getError();
            }
        }
        throw new AssertionError("no input " + var);
    }

    private static String valueOf(final JSONObject registration, final String var) throws Exception {
        final JSONArray fields = registration.getJSONObject("form").getJSONArray("fields");
        for (int i = 0; i < fields.length(); i++) {
            final JSONObject field = fields.getJSONObject(i);
            if (var.equals(field.getString("var"))) {
                final JSONArray values = field.optJSONArray("values");
                return values == null ? "" : values.getString(0);
            }
        }
        throw new AssertionError("no field " + var);
    }

    @After
    public void tearDown() {
        RegisterHandler.calls = original;
    }

    private static JSONObject field(final String var, final String type) throws Exception {
        return new JSONObject().put("var", var).put("type", type).put("required", true);
    }

    private static String form(final String url, final JSONObject... fields) throws Exception {
        final JSONArray array = new JSONArray();
        for (final JSONObject field : fields) {
            array.put(field);
        }
        final JSONObject value =
                new JSONObject()
                        .put("form", new JSONObject().put("fields", array))
                        .put("legacy", false)
                        .put("instructions", "")
                        .put("url", url);
        return new JSONObject().put("value", value).put("error", JSONObject.NULL).toString();
    }

    private static JSONObject ocr() throws Exception {
        final Bitmap image = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888);
        final ByteArrayOutputStream png = new ByteArrayOutputStream();
        image.compress(Bitmap.CompressFormat.PNG, 100, png);
        final JSONObject media =
                new JSONObject()
                        .put("type", "image/png")
                        .put("uri", "cid:x")
                        .put("data", Base64.getEncoder().encodeToString(png.toByteArray()));
        return field("ocr", "text-single").put("media", new JSONArray().put(media));
    }

    private RegistrationStep.Next fetchAndRender() {
        final RegistrationStep.Fetched fetched = RegistrationStep.fetch(context, "{\"domain\":\"example.org\"}");
        assertEquals(List.of("{\"domain\":\"example.org\"}"), configs);
        return RegistrationStep.render(container, fetched, () -> retries++);
    }

    private static <T extends View> List<T> all(final View root, final Class<T> type) {
        final List<T> out = new ArrayList<>();
        if (type.isInstance(root)) {
            out.add(type.cast(root));
        }
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                out.addAll(all(group.getChildAt(i), type));
            }
        }
        return out;
    }

    private Button button(final int text) {
        for (final Button button : all(container, Button.class)) {
            if (context.getString(text).contentEquals(button.getText())) {
                return button;
            }
        }
        return null;
    }

    @Test
    public void formWithCaptchaShowsThreeInputsAndTheImage() throws Exception {
        formResult =
                form("", field("username", "text-single"), field("password", "text-private"), ocr());
        assertEquals(RegistrationStep.Next.ENABLED, fetchAndRender());
        final List<TextInputEditText> inputs = all(container, TextInputEditText.class);
        assertEquals(3, inputs.size());
        assertNotNull(container.findViewWithTag("username"));
        assertNotNull(container.findViewWithTag("password"));
        assertNotNull(container.findViewWithTag("ocr"));
        final List<ImageView> images = new ArrayList<>();
        for (int i = 0; i < container.getChildCount(); i++) {
            if (container.getChildAt(i) instanceof ImageView image) {
                images.add(image);
            }
        }
        assertEquals(1, images.size());
        assertNotNull(images.get(0).getDrawable());
    }

    @Test
    public void typedValueGoesIntoTheForm() throws Exception {
        formResult = form("", field("username", "text-single"), field("password", "text-private"));
        final RegistrationStep.Fetched fetched = RegistrationStep.fetch(context, "{}");
        RegistrationStep.render(container, fetched, () -> {});
        final TextInputEditText username = container.findViewWithTag("username");
        username.setText("alice");
        final JSONObject field = fetched.registration().getJSONObject("form").getJSONArray("fields").getJSONObject(0);
        assertEquals("alice", field.getJSONArray("values").getString(0));
        RegistrationStep.render(container, fetched, () -> {});
        assertEquals("alice", ((TextView) container.findViewWithTag("username")).getText().toString());
    }

    @Test
    public void requiredUnsupportedFieldKeepsNextDisabled() throws Exception {
        formResult =
                form(
                        "",
                        field("username", "text-single"),
                        field("password", "text-private"),
                        field("colors", "list-multi").put("label", "Colors"));
        assertEquals(RegistrationStep.Next.DISABLED, fetchAndRender());
        boolean shown = false;
        for (final TextView text : all(container, TextView.class)) {
            shown |= context.getString(R.string.create_account_field_not_supported, "Colors")
                    .contentEquals(text.getText());
        }
        assertTrue(shown);
    }

    @Test
    public void urlOnlyFormShowsTheBrowserButton() throws Exception {
        formResult = form("https://example.org/register", field("email", "text-single"));
        assertEquals(RegistrationStep.Next.HIDDEN, fetchAndRender());
        assertNotNull(button(R.string.open_website));
        assertTrue(all(container, TextInputEditText.class).isEmpty());
    }

    @Test
    public void glueErrorShowsTheErrorAndTryAgain() throws Exception {
        formResult =
                "{\"value\":null,\"error\":{\"code\":\"noInBandRegistration\",\"text\":\"no\"}}";
        assertEquals(RegistrationStep.Next.HIDDEN, fetchAndRender());
        boolean shown = false;
        for (final TextView text : all(container, TextView.class)) {
            shown |= context.getString(R.string.account_status_regis_not_sup).contentEquals(text.getText());
        }
        assertTrue(shown);
        final Button again = button(R.string.try_again);
        assertNotNull(again);
        again.performClick();
        assertEquals(1, retries);
    }

    @Test
    public void formWithoutUsernameAndUrlIsAnError() throws Exception {
        formResult = form("", field("email", "text-single"));
        final RegistrationStep.Fetched fetched = RegistrationStep.fetch(context, "{}");
        assertNull(fetched.registration());
        assertEquals(Account.State.REGISTRATION_FAILED, fetched.error());
    }

    @Test
    public void ocrWithoutImageIsAFailedForm() throws Exception {
        formResult =
                form(
                        "",
                        field("username", "text-single"),
                        field("password", "text-private"),
                        field("ocr", "text-single"));
        assertEquals(RegistrationStep.Next.HIDDEN, fetchAndRender());
        boolean shown = false;
        for (final TextView text : all(container, TextView.class)) {
            shown |= context.getString(R.string.account_status_regis_fail).contentEquals(text.getText());
        }
        assertTrue(shown);
    }

    @Test
    public void emptyRequiredInputGetsAnError() throws Exception {
        formResult = form("", field("username", "text-single"), field("password", "text-private"));
        final RegistrationStep.Fetched fetched = RegistrationStep.fetch(context, "{}");
        RegistrationStep.render(container, fetched, () -> {});
        type("password", "secret");
        assertEquals(
                Map.of("username", R.string.this_field_is_required),
                RegistrationStep.missingRequired(fetched.registration()));
    }

    @Test
    public void submitSendsTheTypedValues() throws Exception {
        formResult = form("", field("username", "text-single"), field("password", "text-private"));
        final RegistrationStep.Fetched fetched = RegistrationStep.fetch(context, "{}");
        RegistrationStep.render(container, fetched, () -> {});
        type("username", "alice");
        type("password", "secret");
        assertNull(RegistrationStep.submit(context, "{\"domain\":\"example.org\"}", fetched.registration()));
        assertEquals(1, registered.size());
        final JSONObject sent = new JSONObject(registered.get(0));
        assertEquals("alice", valueOf(sent, "username"));
        assertEquals("secret", valueOf(sent, "password"));
    }

    @Test
    public void nameTakenPutsTheErrorOnTheUsernameInput() throws Exception {
        formResult = form("", field("username", "text-single"), field("password", "text-private"));
        final RegistrationStep.Fetched fetched = RegistrationStep.fetch(context, "{}");
        RegistrationStep.render(container, fetched, () -> {});
        type("username", "alice");
        type("password", "secret");
        registerResult = error("nameTaken");
        final RegistrationStep.Fetched result =
                RegistrationStep.submit(context, "{}", fetched.registration());
        assertEquals(RegistrationStep.Next.ENABLED, RegistrationStep.render(container, result, () -> {}));
        assertEquals(
                context.getString(Account.State.REGISTRATION_CONFLICT.getReadableId()),
                String.valueOf(errorOf("username")));
        assertNull(errorOf("password"));
        assertEquals("alice", ((TextView) container.findViewWithTag("username")).getText().toString());
    }

    @Test
    public void captchaFailedFetchesAgainAndKeepsUsernameAndPassword() throws Exception {
        formResult =
                form("", field("username", "text-single"), field("password", "text-private"), ocr());
        final RegistrationStep.Fetched fetched = RegistrationStep.fetch(context, "{}");
        RegistrationStep.render(container, fetched, () -> {});
        type("username", "alice");
        type("password", "secret");
        type("ocr", "wrong");
        registerResult = error("captchaFailed");
        final RegistrationStep.Fetched result =
                RegistrationStep.submit(context, "{}", fetched.registration());
        assertEquals(2, configs.size());
        assertNotSame(fetched.registration(), result.registration());
        assertEquals("alice", valueOf(result.registration(), "username"));
        assertEquals("secret", valueOf(result.registration(), "password"));
        assertEquals("", valueOf(result.registration(), "ocr"));
        RegistrationStep.render(container, result, () -> {});
        assertEquals(
                context.getString(Account.State.REGISTRATION_INVALID_CAPTCHA.getReadableId()),
                String.valueOf(errorOf("ocr")));
    }

    @Test
    public void otherCodeShowsTheErrorLineAndKeepsTheForm() throws Exception {
        formResult = form("", field("username", "text-single"), field("password", "text-private"));
        final RegistrationStep.Fetched fetched = RegistrationStep.fetch(context, "{}");
        registerResult = error("rateLimited");
        final RegistrationStep.Fetched result =
                RegistrationStep.submit(context, "{}", fetched.registration());
        assertEquals(RegistrationStep.Next.ENABLED, RegistrationStep.render(container, result, () -> {}));
        boolean shown = false;
        for (final TextView text : all(container, TextView.class)) {
            shown |= context.getString(R.string.registration_please_wait)
                    .contentEquals(text.getText());
        }
        assertTrue(shown);
        assertNotNull(container.findViewWithTag("username"));
    }
}
