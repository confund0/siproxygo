package com.siproxygo.ui.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.common.collect.ImmutableSet;
import com.siproxygo.entities.Room;
import com.siproxygo.ui.util.ChannelFilter.Script;
import java.util.EnumSet;
import java.util.List;
import org.junit.Test;

public class ChannelFilterTest {

    @Test
    public void scriptsOf_latin() {
        assertEquals(EnumSet.of(Script.LATIN), ChannelFilter.scriptsOf("Linux Chat"));
    }

    @Test
    public void scriptsOf_cyrillic() {
        assertEquals(EnumSet.of(Script.CYRILLIC), ChannelFilter.scriptsOf("Привет"));
    }

    @Test
    public void scriptsOf_arabic() {
        assertEquals(EnumSet.of(Script.ARABIC), ChannelFilter.scriptsOf("مرحبا"));
    }

    @Test
    public void scriptsOf_chinese() {
        assertEquals(EnumSet.of(Script.CHINESE), ChannelFilter.scriptsOf("中文"));
    }

    @Test
    public void scriptsOf_japanese_hanAndKana() {
        assertEquals(EnumSet.of(Script.JAPANESE), ChannelFilter.scriptsOf("日本語かな"));
    }

    @Test
    public void scriptsOf_korean() {
        assertEquals(EnumSet.of(Script.KOREAN), ChannelFilter.scriptsOf("한국어"));
    }

    @Test
    public void scriptsOf_digitsAndEmojiOnly_isEmpty() {
        assertTrue(ChannelFilter.scriptsOf("123 😀").isEmpty());
    }

    @Test
    public void scriptsOf_mixedTitle_hasBoth() {
        assertEquals(
                EnumSet.of(Script.LATIN, Script.CHINESE), ChannelFilter.scriptsOf("Linux 中文"));
    }

    @Test
    public void apply_mixedTitle_needsEveryScriptTicked() {
        final Room room = new Room("room@yax.im", "中文 chat room", null, null, null);
        assertTrue(
                ChannelFilter.apply(List.of(room), EnumSet.of(Script.LATIN), ImmutableSet.of())
                        .isEmpty());
        assertEquals(
                1,
                ChannelFilter.apply(
                                List.of(room),
                                EnumSet.of(Script.LATIN, Script.CHINESE),
                                ImmutableSet.of())
                        .size());
    }

    @Test
    public void onServer_exactMatch() {
        assertTrue(ChannelFilter.onServer("room@yax.im", ImmutableSet.of("yax.im")));
    }

    @Test
    public void onServer_subdomainMatch() {
        assertTrue(
                ChannelFilter.onServer("room@conference.yax.im", ImmutableSet.of("yax.im")));
    }

    @Test
    public void onServer_otherDomainNotMatched() {
        assertFalse(ChannelFilter.onServer("room@evilyax.im", ImmutableSet.of("yax.im")));
    }

    @Test
    public void apply_emptySets_returnsAll() {
        final Room room = new Room("room@yax.im", "中文", null, null, null);
        final List<Room> result =
                ChannelFilter.apply(List.of(room), ImmutableSet.of(), ImmutableSet.of());
        assertEquals(1, result.size());
    }
}
