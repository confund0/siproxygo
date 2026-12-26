package com.siproxygo.ui.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SessionAgeFormatterTest {

    @Test
    public void table() {
        assertEquals("0m", SessionAgeFormatter.format(0));
        assertEquals("0m", SessionAgeFormatter.format(59_000));
        assertEquals("1m", SessionAgeFormatter.format(61_000));
        assertEquals("1h0m", SessionAgeFormatter.format(60 * 60_000L));
        assertEquals(
                "1d2h3m", SessionAgeFormatter.format((24 * 60 + 2 * 60 + 3) * 60_000L));
    }
}
