package com.siproxygo.ui.util;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class ChatListRowsTest {

    private static List<String> rows(
            final List<String> conversations,
            final List<String> accounts,
            final boolean groupByAccount) {
        final Set<String> allAccounts = new HashSet<>(accounts);
        for (final String conversation : conversations) {
            allAccounts.add(conversation.split(":")[0]);
        }
        return rows(conversations, accounts, groupByAccount, allAccounts);
    }

    private static List<String> rows(
            final List<String> conversations,
            final List<String> accounts,
            final boolean groupByAccount,
            final Set<String> unfoldedAccounts) {
        final List<String> out = new ArrayList<>();
        for (final var row :
                ChatListRows.build(
                        conversations,
                        accounts,
                        c -> c.split(":")[0],
                        groupByAccount,
                        unfoldedAccounts)) {
            out.add(row.isHeader() ? "[" + row.account() + "]" : row.conversation());
        }
        return out;
    }

    @Test
    public void classicKeepsListOrderWithoutHeaders() {
        assertEquals(
                List.of("b:1", "a:1", "b:2"),
                rows(List.of("b:1", "a:1", "b:2"), List.of("a", "b"), false));
    }

    @Test
    public void groupedHeadersInAccountOrderChatsInListOrder() {
        assertEquals(
                List.of("[a]", "a:1", "a:2", "[b]", "b:1", "b:2"),
                rows(List.of("b:1", "a:1", "b:2", "a:2"), List.of("a", "b"), true));
    }

    @Test
    public void groupedWithOneAccountHasNoHeader() {
        assertEquals(List.of("a:1", "a:2"), rows(List.of("a:1", "a:2"), List.of("a"), true));
    }

    @Test
    public void groupedAccountWithNoChatLeftAfterFilterHasNoHeader() {
        assertEquals(
                List.of("[a]", "a:1", "[c]", "c:1"),
                rows(List.of("c:1", "a:1"), List.of("a", "b", "c"), true));
    }

    @Test
    public void groupedChatOfUnlistedAccountShowsAtTheEnd() {
        assertEquals(
                List.of("[a]", "a:1", "[x]", "x:1"),
                rows(List.of("x:1", "a:1"), List.of("a", "b"), true));
    }

    @Test
    public void foldedGroupHasHeaderOnly() {
        assertEquals(
                List.of("[a]", "[b]", "b:1"),
                rows(
                        List.of("a:1", "a:2", "b:1"),
                        List.of("a", "b"),
                        true,
                        Set.of("b")));
    }

    @Test
    public void unfoldedGroupHasHeaderAndRows() {
        assertEquals(
                List.of("[a]", "a:1", "a:2"),
                rows(List.of("a:1", "a:2"), List.of("a", "b"), true, Set.of("a")));
    }

    @Test
    public void accountWithNoChatHasNoHeaderEvenWhenFolded() {
        assertEquals(
                List.of("[a]"),
                rows(List.of("a:1"), List.of("a", "b"), true, Set.of()));
    }
}
