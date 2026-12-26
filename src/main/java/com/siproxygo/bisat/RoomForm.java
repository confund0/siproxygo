package com.siproxygo.bisat;

import com.google.common.collect.ImmutableList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public record RoomForm(List<Field> fields) {

    public record Option(String label, String value) {}

    public record Field(
            String var,
            String type,
            String label,
            List<String> values,
            List<Option> options,
            boolean required) {}

    public static RoomForm parse(final String json) throws JSONException {
        final var fields = new JSONObject(json).optJSONArray("fields");
        final var out = new ImmutableList.Builder<Field>();
        for (int i = 0; fields != null && i < fields.length(); i++) {
            final JSONObject field = fields.getJSONObject(i);
            out.add(
                    new Field(
                            field.optString("var"),
                            field.optString("type"),
                            field.optString("label"),
                            values(field.optJSONArray("values")),
                            options(field.optJSONArray("options")),
                            field.optBoolean("required")));
        }
        return new RoomForm(out.build());
    }

    private static List<String> values(final JSONArray array) throws JSONException {
        final var out = new ImmutableList.Builder<String>();
        for (int i = 0; array != null && i < array.length(); i++) {
            out.add(array.getString(i));
        }
        return out.build();
    }

    private static List<Option> options(final JSONArray array) throws JSONException {
        final var out = new ImmutableList.Builder<Option>();
        for (int i = 0; array != null && i < array.length(); i++) {
            final JSONObject option = array.getJSONObject(i);
            out.add(new Option(option.optString("label"), option.optString("value")));
        }
        return out.build();
    }
}
