package com.siproxygo.bisat;

import org.json.JSONObject;

public record GlueError(
        String code,
        String condition,
        int status,
        String text,
        String spki,
        String serverText,
        long retryAfterMs) {

    public GlueError(
            final String code,
            final String condition,
            final int status,
            final String text,
            final String spki) {
        this(code, condition, status, text, spki, "", 0);
    }

    public GlueError(final String code, final String text) {
        this(code, "", 0, text, "");
    }

    public GlueError(final String code, final String condition, final int status, final String text) {
        this(code, condition, status, text, "");
    }

    public static GlueError of(final JSONObject event) {
        final JSONObject error = event.optJSONObject("error");
        if (error == null) {
            return null;
        }
        return new GlueError(
                error.optString("code"),
                error.optString("condition"),
                error.optInt("status"),
                error.optString("text"),
                error.optString("spki"),
                error.optString("serverText"),
                error.optLong("retryAfterMs"));
    }

    public String shortText() {
        return text.isEmpty() ? code : code + ": " + text;
    }
}
