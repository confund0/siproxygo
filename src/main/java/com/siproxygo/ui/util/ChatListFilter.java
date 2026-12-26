package com.siproxygo.ui.util;

import androidx.annotation.Nullable;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;

public class ChatListFilter {

    public static final String ALL = "all";
    public static final String CHATS = "chats";
    public static final String GROUPS = "groups";
    public static final String CHANNELS = "channels";

    private ChatListFilter() {}

    public static String normalize(final String value) {
        if (CHATS.equals(value) || GROUPS.equals(value) || CHANNELS.equals(value)) {
            return value;
        }
        return ALL;
    }

    public static boolean matches(
            final int mode, final boolean privateAndNonAnonymous, final String filter) {
        return switch (normalize(filter)) {
            case CHATS -> mode == Conversational.MODE_SINGLE;
            case GROUPS -> mode == Conversational.MODE_MULTI && privateAndNonAnonymous;
            case CHANNELS -> mode == Conversational.MODE_MULTI && !privateAndNonAnonymous;
            default -> true;
        };
    }

    public static boolean matchesBookmark(
            @Nullable final Conversation conversation, final String filter) {
        final boolean privateAndNonAnonymous =
                conversation != null && conversation.isPrivateAndNonAnonymous();
        return matches(Conversational.MODE_MULTI, privateAndNonAnonymous, filter);
    }
}
