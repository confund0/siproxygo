package com.siproxygo.bisat;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.util.Base64;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class RegistrationForms {

    private RegistrationForms() {}

    public static JSONArray fields(final JSONObject registration) {
        final JSONObject form = registration.optJSONObject("form");
        final JSONArray fields = form == null ? null : form.optJSONArray("fields");
        return fields == null ? new JSONArray() : fields;
    }

    public static JSONObject field(final JSONArray fields, final String var) {
        for (int i = 0; i < fields.length(); i++) {
            final JSONObject field = fields.optJSONObject(i);
            if (field != null && var.equals(field.optString("var"))) {
                return field;
            }
        }
        return null;
    }

    public static boolean usable(final JSONObject registration) {
        final JSONArray fields = fields(registration);
        return field(fields, "username") != null && field(fields, "password") != null;
    }

    public static void setValue(final JSONArray fields, final String var, final String value)
            throws JSONException {
        final JSONObject field = field(fields, var);
        if (field != null) {
            field.put("values", new JSONArray().put(value));
        }
    }

    public static Bitmap captcha(final JSONObject field) {
        final JSONArray media = field.optJSONArray("media");
        if (media == null) {
            return null;
        }
        for (int i = 0; i < media.length(); i++) {
            final JSONObject item = media.optJSONObject(i);
            final String data = item == null ? "" : item.optString("data");
            if (data.isEmpty()) {
                continue;
            }
            final byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(data);
            } catch (final IllegalArgumentException e) {
                continue;
            }
            final Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bitmap != null) {
                return bitmap;
            }
        }
        return null;
    }
}
