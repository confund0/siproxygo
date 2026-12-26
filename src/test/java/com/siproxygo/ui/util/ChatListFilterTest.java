package com.siproxygo.ui.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.xmpp.Jid;
import org.junit.Test;

public class ChatListFilterTest {

    private static Conversation conversation(final boolean privateAndNonAnonymous) {
        final Account account = new Account(Jid.of("juliet@example.net"), "pw");
        return new Conversation(
                "room", account, Jid.of("room@conference.example.com"), Conversational.MODE_MULTI) {
            @Override
            public boolean isPrivateAndNonAnonymous() {
                return privateAndNonAnonymous;
            }
        };
    }

    @Test
    public void all_matchesEverything() {
        assertTrue(ChatListFilter.matches(Conversational.MODE_SINGLE, false, ChatListFilter.ALL));
        assertTrue(ChatListFilter.matches(Conversational.MODE_MULTI, true, ChatListFilter.ALL));
        assertTrue(ChatListFilter.matches(Conversational.MODE_MULTI, false, ChatListFilter.ALL));
    }

    @Test
    public void chats_matchesModeSingleOnly() {
        assertTrue(
                ChatListFilter.matches(Conversational.MODE_SINGLE, false, ChatListFilter.CHATS));
        assertFalse(
                ChatListFilter.matches(Conversational.MODE_MULTI, true, ChatListFilter.CHATS));
    }

    @Test
    public void groups_matchesPrivateAndNonAnonymousOnly() {
        assertTrue(
                ChatListFilter.matches(Conversational.MODE_MULTI, true, ChatListFilter.GROUPS));
        assertFalse(
                ChatListFilter.matches(Conversational.MODE_MULTI, false, ChatListFilter.GROUPS));
        assertFalse(
                ChatListFilter.matches(Conversational.MODE_SINGLE, false, ChatListFilter.GROUPS));
    }

    @Test
    public void channels_matchesNonPrivateMultiOnly() {
        assertTrue(
                ChatListFilter.matches(
                        Conversational.MODE_MULTI, false, ChatListFilter.CHANNELS));
        assertFalse(
                ChatListFilter.matches(
                        Conversational.MODE_MULTI, true, ChatListFilter.CHANNELS));
    }

    @Test
    public void unknownValue_readsAsAll() {
        assertTrue(ChatListFilter.matches(Conversational.MODE_SINGLE, false, "bogus"));
        assertTrue(ChatListFilter.matches(Conversational.MODE_MULTI, true, null));
    }

    @Test
    public void matchesBookmark_foundGroup() {
        final Conversation group = conversation(true);
        assertTrue(ChatListFilter.matchesBookmark(group, ChatListFilter.GROUPS));
        assertFalse(ChatListFilter.matchesBookmark(group, ChatListFilter.CHANNELS));
    }

    @Test
    public void matchesBookmark_foundChannel() {
        final Conversation channel = conversation(false);
        assertTrue(ChatListFilter.matchesBookmark(channel, ChatListFilter.CHANNELS));
        assertFalse(ChatListFilter.matchesBookmark(channel, ChatListFilter.GROUPS));
    }

    @Test
    public void matchesBookmark_notFound_readsAsChannel() {
        assertTrue(ChatListFilter.matchesBookmark(null, ChatListFilter.CHANNELS));
        assertFalse(ChatListFilter.matchesBookmark(null, ChatListFilter.GROUPS));
    }
}
