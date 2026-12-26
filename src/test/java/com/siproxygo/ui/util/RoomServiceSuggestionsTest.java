package com.siproxygo.ui.util;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;

public class RoomServiceSuggestionsTest {

    private static final List<String> SERVICES = List.of("s", "conference.conversations.im");

    @Test
    public void noAt_offersEachService() {
        assertEquals(
                List.of("abc@s", "abc@conference.conversations.im"),
                RoomServiceSuggestions.suggest("abc", SERVICES));
    }

    @Test
    public void emptyDomain_offersEachService() {
        assertEquals(
                List.of("abc@s", "abc@conference.conversations.im"),
                RoomServiceSuggestions.suggest("abc@", SERVICES));
    }

    @Test
    public void domainPrefix_offersMatchingServiceOnly() {
        assertEquals(
                List.of("abc@conference.conversations.im"),
                RoomServiceSuggestions.suggest("abc@con", SERVICES));
    }

    @Test
    public void domainNotAPrefix_offersNone() {
        assertEquals(List.of(), RoomServiceSuggestions.suggest("abc@other", SERVICES));
    }

    @Test
    public void emptyLocal_offersNone() {
        assertEquals(List.of(), RoomServiceSuggestions.suggest("", SERVICES));
    }

    @Test
    public void localBeforeAtOnly_emptyLocal_offersNone() {
        assertEquals(List.of(), RoomServiceSuggestions.suggest("@x", SERVICES));
    }
}
