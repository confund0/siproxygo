package com.siproxygo.ui;

import androidx.annotation.Nullable;
import com.google.common.base.Strings;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class RoomDraft {

    public static final String NAME = "muc#roomconfig_roomname";
    public static final String DESCRIPTION = "muc#roomconfig_roomdesc";
    public static final String SUBJECT = "subject";

    private final Map<String, Integer> tabs = new LinkedHashMap<>();
    private final Map<String, String> saved = new HashMap<>();
    private final Map<String, String> values = new HashMap<>();

    public void follow(final int tab, final Map<String, String> now) {
        for (final var entry : now.entrySet()) {
            final String key = entry.getKey();
            final String value = Strings.nullToEmpty(entry.getValue());
            if (!isChanged(key)) {
                values.put(key, value);
            }
            saved.put(key, value);
            tabs.put(key, tab);
        }
    }

    public void set(final String key, final String value) {
        values.put(key, value);
    }

    public String text(final String key) {
        return Strings.nullToEmpty(values.get(key));
    }

    private boolean isChanged(final String key) {
        return !Objects.equals(values.get(key), saved.get(key));
    }

    public boolean isChanged(final int tab) {
        for (final var entry : tabs.entrySet()) {
            if (entry.getValue() == tab && isChanged(entry.getKey())) {
                return true;
            }
        }
        return false;
    }

    public boolean isChanged() {
        for (final String key : tabs.keySet()) {
            if (isChanged(key)) {
                return true;
            }
        }
        return false;
    }

    public void undo(final int tab) {
        for (final var entry : tabs.entrySet()) {
            if (entry.getValue() == tab) {
                values.put(entry.getKey(), saved.get(entry.getKey()));
            }
        }
    }

    public void trim() {
        for (final String key : List.of(NAME, DESCRIPTION, SUBJECT)) {
            if (isChanged(key)) {
                values.put(key, text(key).trim());
            }
        }
    }

    public Map<String, Object> changedConfig() {
        final Map<String, Object> config = new LinkedHashMap<>();
        for (final String key : tabs.keySet()) {
            if (!SUBJECT.equals(key) && isChanged(key)) {
                config.put(key, text(key));
            }
        }
        return config;
    }

    @Nullable
    public String changedSubject() {
        return tabs.containsKey(SUBJECT) && isChanged(SUBJECT) ? text(SUBJECT) : null;
    }
}
