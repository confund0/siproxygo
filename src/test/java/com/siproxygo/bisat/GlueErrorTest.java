package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class GlueErrorTest {

    @Test
    public void ofReadsTheErrorObject() throws Exception {
        final var event =
                new JSONObject("{\"error\":{\"code\":\"stanza\",\"condition\":\"conflict\","
                        + "\"status\":404,\"text\":\"conflict\"}}");
        final var error = GlueError.of(event);
        assertEquals("stanza", error.code());
        assertEquals("conflict", error.condition());
        assertEquals(404, error.status());
        assertEquals("conflict", error.text());
    }

    @Test
    public void ofIsNullWithoutAnErrorKey() throws Exception {
        assertNull(GlueError.of(new JSONObject("{}")));
    }

    @Test
    public void ofIsNullForANonObjectError() throws Exception {
        assertNull(GlueError.of(new JSONObject("{\"error\":\"state: stopped\"}")));
    }

    @Test
    public void shortTextJoinsCodeAndText() {
        assertEquals("notConnected: not connected", ResultHandler.NOT_CONNECTED.shortText());
    }

    @Test
    public void shortTextIsJustTheCodeWithoutText() {
        assertEquals("timeout", new GlueError("timeout", "", 0, "").shortText());
    }
}
