package com.siproxygo.ui.util;

import java.util.ArrayList;
import java.util.List;

public class RoomServiceSuggestions {

    private RoomServiceSuggestions() {}

    public static List<String> suggest(final String input, final List<String> services) {
        final List<String> out = new ArrayList<>();
        if (services.isEmpty()) {
            return out;
        }
        final int at = input.indexOf('@');
        final String local = at < 0 ? input : input.substring(0, at);
        if (local.isEmpty()) {
            return out;
        }
        final String domain = at < 0 ? null : input.substring(at + 1);
        for (final String service : services) {
            if (domain == null || domain.isEmpty() || service.startsWith(domain)) {
                out.add(local + "@" + service);
            }
        }
        return out;
    }
}
