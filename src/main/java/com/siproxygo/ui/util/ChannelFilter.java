package com.siproxygo.ui.util;

import com.siproxygo.entities.Room;
import com.siproxygo.xmpp.Jid;
import java.lang.Character.UnicodeScript;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

public class ChannelFilter {

    public enum Script {
        LATIN,
        CYRILLIC,
        GREEK,
        ARABIC,
        HEBREW,
        INDIC,
        THAI,
        CHINESE,
        JAPANESE,
        KOREAN,
        OTHER
    }

    private ChannelFilter() {}

    public static Set<Script> scriptsOf(final String title) {
        final Set<Script> scripts = EnumSet.noneOf(Script.class);
        if (title == null) {
            return scripts;
        }
        int i = 0;
        while (i < title.length()) {
            final int codePoint = title.codePointAt(i);
            i += Character.charCount(codePoint);
            if (!Character.isLetter(codePoint)) {
                continue;
            }
            final UnicodeScript unicodeScript = UnicodeScript.of(codePoint);
            if (unicodeScript == UnicodeScript.COMMON || unicodeScript == UnicodeScript.INHERITED) {
                continue;
            }
            scripts.add(toScript(unicodeScript));
        }
        if (scripts.contains(Script.JAPANESE) || scripts.contains(Script.KOREAN)) {
            scripts.remove(Script.CHINESE);
        }
        return scripts;
    }

    private static Script toScript(final UnicodeScript unicodeScript) {
        switch (unicodeScript) {
            case LATIN:
                return Script.LATIN;
            case CYRILLIC:
                return Script.CYRILLIC;
            case GREEK:
                return Script.GREEK;
            case ARABIC:
                return Script.ARABIC;
            case HEBREW:
                return Script.HEBREW;
            case DEVANAGARI:
            case BENGALI:
            case TAMIL:
            case GURMUKHI:
            case GUJARATI:
            case ORIYA:
            case TELUGU:
            case KANNADA:
            case MALAYALAM:
            case SINHALA:
                return Script.INDIC;
            case THAI:
                return Script.THAI;
            case HAN:
                return Script.CHINESE;
            case HIRAGANA:
            case KATAKANA:
                return Script.JAPANESE;
            case HANGUL:
                return Script.KOREAN;
            default:
                return Script.OTHER;
        }
    }

    public static boolean onServer(final String roomAddress, final Set<String> domains) {
        if (domains.isEmpty()) {
            return true;
        }
        final String roomDomain;
        try {
            roomDomain = Jid.of(roomAddress).getDomain().toString();
        } catch (final IllegalArgumentException e) {
            return false;
        }
        for (final String domain : domains) {
            if (roomDomain.equals(domain) || roomDomain.endsWith("." + domain)) {
                return true;
            }
        }
        return false;
    }

    public static List<Room> apply(
            final List<Room> rooms,
            final Set<Script> scripts,
            final Set<String> domains,
            final int minUsers,
            final int maxUsers) {
        final List<Room> result = new ArrayList<>();
        for (final Room room : rooms) {
            if (!scripts.isEmpty() && !scripts.containsAll(scriptsOf(room.getName()))) {
                continue;
            }
            if (!onServer(room.address, domains)) {
                continue;
            }
            if (room.numberOfUsers >= 0) {
                if (minUsers > 0 && room.numberOfUsers < minUsers) {
                    continue;
                }
                if (maxUsers > 0 && room.numberOfUsers > maxUsers) {
                    continue;
                }
            }
            result.add(room);
        }
        return result;
    }
}
