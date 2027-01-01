package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ResultHandlerTest {

    private Rig rig;
    private final List<String> ends = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
    }

    private void call() {
        rig.connection.call(
                "Subscribe",
                glue -> glue.subscribe("bob@example.org", ""),
                result -> ends.add(result.op() + "|" + end(result)));
    }

    private static String end(final ResultHandler.Result result) {
        return result.ok() ? "" : result.error().shortText();
    }

    @Test
    public void resultEndsItsCallOnce() throws Exception {
        rig.online();
        final int from = rig.glue().calls.size();
        call();
        call();
        rig.drain();
        rig.emit("result", "{\"id\":\"req-" + (from + 1) + "\",\"op\":\"Subscribe\"}");
        assertEquals(List.of("Subscribe|"), ends);
        rig.emit("result", "{\"id\":\"req-" + (from + 1) + "\",\"op\":\"Subscribe\"}");
        rig.emit("result", "{\"id\":\"nope\",\"op\":\"Subscribe\"}");
        assertEquals(1, ends.size());
        rig.emit(
                "result",
                "{\"id\":\"req-" + from + "\",\"op\":\"Subscribe\",\"error\":{\"code\":\"x\",\"text\":\"y\"}}");
        assertEquals(List.of("Subscribe|", "Subscribe|x: y"), ends);
    }

    @Test
    public void resultBeforeCallReturnsIsNotLost() throws Exception {
        rig.online();
        rig.connection.call(
                "Block",
                glue -> {
                    final String id = glue.block("bad");
                    rig.glue()
                            .emit(
                                    "result",
                                    "{\"id\":\""
                                            + id
                                            + "\",\"op\":\"Block\",\"error\":{\"code\":\"invalidArgument\",\"text\":\"x\"}}");
                    return id;
                },
                result -> ends.add(result.op() + "|" + end(result)));
        rig.drain();
        rig.drain();
        assertEquals(List.of("Block|invalidArgument: x"), ends);
    }

    @Test
    public void callWithoutGlueFailsAtOnce() throws Exception {
        call();
        rig.drain();
        assertEquals(List.of("Subscribe|notConnected: not connected"), ends);
    }

    @Test
    public void throwingCallEndsWithFailed() throws Exception {
        rig.online();
        rig.connection.call(
                "Subscribe",
                glue -> {
                    throw new IllegalStateException("boom");
                },
                result -> ends.add(result.op() + "|" + end(result)));
        rig.drain();
        assertEquals(List.of("Subscribe|failed: failed"), ends);
    }

    @Test
    public void stoppedGlueEndsOpenCalls() throws Exception {
        rig.online();
        call();
        rig.drain();
        assertTrue(ends.isEmpty());
        rig.connection.disconnect();
        rig.drain();
        assertEquals(List.of("Subscribe|stopped: stopped"), ends);
    }
}
