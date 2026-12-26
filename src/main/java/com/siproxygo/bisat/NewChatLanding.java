package com.siproxygo.bisat;

import com.siproxygo.xmpp.Jid;

public enum NewChatLanding {
    OPEN_CHAT,
    ADD_CONTACT,
    JOIN_ROOM,
    ASK_PASSWORD,
    CREATE_ROOM,
    SERVER,
    REGISTER,
    UNKNOWN,
    NOT_SUPPORTED;

    public static NewChatLanding of(
            final ChatAddress a, final boolean known, final boolean hasPassword) {
        if (a.address().isEmpty() || a.action().equals("invite")) {
            return NOT_SUPPORTED;
        }
        if (a.action().equals("register")) {
            return REGISTER;
        }
        return switch (a.kind()) {
            case ChatAddress.PERSON -> known ? OPEN_CHAT : ADD_CONTACT;
            case ChatAddress.ROOM -> {
                final var room = a.room();
                if (room != null && !room.exists()) {
                    yield CREATE_ROOM;
                }
                yield room != null && room.passwordProtected() && !hasPassword
                        ? ASK_PASSWORD
                        : JOIN_ROOM;
            }
            case ChatAddress.ROOM_SERVICE -> CREATE_ROOM;
            case ChatAddress.SERVER -> SERVER;
            default -> UNKNOWN;
        };
    }

    public static boolean canOpenAnyway(final ChatAddress parsed) {
        if (parsed.address().isEmpty()
                || !(ChatAddress.PERSON.equals(parsed.kind())
                        || "unknown".equals(parsed.kind()))) {
            return false;
        }
        try {
            return Jid.of(parsed.address()).getLocal() != null;
        } catch (final IllegalArgumentException e) {
            return false;
        }
    }
}
