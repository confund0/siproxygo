package com.siproxygo.http;

import androidx.annotation.NonNull;
import com.google.common.base.MoreObjects;
import com.google.common.base.Strings;
import com.siproxygo.entities.Account;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONObject;

public class ServiceOutageStatus {

    private static final Collection<Account.State> SERVICE_OUTAGE_STATE =
            Arrays.asList(
                    Account.State.CONNECTION_TIMEOUT,
                    Account.State.SERVER_NOT_FOUND,
                    Account.State.STREAM_OPENING_ERROR);

    private final boolean outage;
    private final boolean planned;
    private final long beginning;
    private final long expectedEnd;
    private final Map<String, String> message;

    private ServiceOutageStatus(
            final boolean outage,
            final boolean planned,
            final long beginning,
            final long expectedEnd,
            final Map<String, String> message) {
        this.outage = outage;
        this.planned = planned;
        this.beginning = beginning;
        this.expectedEnd = expectedEnd;
        this.message = message;
    }

    public static ServiceOutageStatus of(final JSONObject json) {
        final Map<String, String> message = new HashMap<>();
        final var texts = json.optJSONObject("message");
        if (texts != null) {
            for (final var it = texts.keys(); it.hasNext(); ) {
                final String lang = it.next();
                message.put(lang, texts.optString(lang));
            }
        }
        return new ServiceOutageStatus(
                json.optBoolean("outage"),
                json.optBoolean("planned"),
                json.optLong("beginning"),
                json.optLong("expectedEnd"),
                message);
    }

    public boolean isNow() {
        final long now = System.currentTimeMillis();
        return outage
                && message.containsKey("default")
                && beginning > 0
                && expectedEnd > 0
                && beginning < now
                && expectedEnd > now;
    }

    public static boolean isPossibleOutage(final Account.State state) {
        return SERVICE_OUTAGE_STATE.contains(state);
    }

    @NonNull
    @Override
    public String toString() {
        return MoreObjects.toStringHelper(this)
                .add("outage", outage)
                .add("planned", planned)
                .add("beginning", beginning)
                .add("expectedEnd", expectedEnd)
                .add("message", message)
                .toString();
    }

    public boolean isPlanned() {
        return this.planned;
    }

    public long getExpectedEnd() {
        return this.expectedEnd;
    }

    public String getMessage() {
        final var translated = this.message.get(Locale.getDefault().getLanguage());
        if (Strings.isNullOrEmpty(translated)) {
            return this.message.get("default");
        }
        return translated;
    }
}
