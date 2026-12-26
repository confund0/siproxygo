package com.siproxygo.ui.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

public final class ChatListRows {

    private ChatListRows() {}

    public record Row<A, C>(A account, C conversation) {
        public boolean isHeader() {
            return conversation == null;
        }
    }

    public static <A, C> List<Row<A, C>> build(
            final List<C> conversations,
            final List<A> accounts,
            final Function<C, A> accountOf,
            final boolean groupByAccount,
            final Set<A> unfoldedAccounts) {
        final List<Row<A, C>> rows = new ArrayList<>();
        if (!groupByAccount || accounts.size() < 2) {
            for (final C conversation : conversations) {
                rows.add(new Row<>(accountOf.apply(conversation), conversation));
            }
            return rows;
        }
        final Map<A, List<C>> groups = new LinkedHashMap<>();
        for (final A account : accounts) {
            groups.put(account, new ArrayList<>());
        }
        for (final C conversation : conversations) {
            groups.computeIfAbsent(accountOf.apply(conversation), a -> new ArrayList<>())
                    .add(conversation);
        }
        for (final var group : groups.entrySet()) {
            if (group.getValue().isEmpty()) {
                continue;
            }
            rows.add(new Row<>(group.getKey(), null));
            if (!unfoldedAccounts.contains(group.getKey())) {
                continue;
            }
            for (final C conversation : group.getValue()) {
                rows.add(new Row<>(group.getKey(), conversation));
            }
        }
        return rows;
    }
}
