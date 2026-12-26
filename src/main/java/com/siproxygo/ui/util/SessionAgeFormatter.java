package com.siproxygo.ui.util;

public final class SessionAgeFormatter {

    private SessionAgeFormatter() {}

    public static String format(final long ageMs) {
        final long totalMinutes = Math.max(0, ageMs) / 60000L;
        final long days = totalMinutes / (24 * 60);
        final long hours = (totalMinutes / 60) % 24;
        final long minutes = totalMinutes % 60;
        if (days > 0) {
            return days + "d" + hours + "h" + minutes + "m";
        }
        if (hours > 0) {
            return hours + "h" + minutes + "m";
        }
        return minutes + "m";
    }
}
