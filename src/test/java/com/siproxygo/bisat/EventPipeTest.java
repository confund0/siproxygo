package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class EventPipeTest {

    private static final String[] KINDS = {
        "state",
        "roster",
        "rosterChanged",
        "presence",
        "subscriptionRequest",
        "presenceError",
        "blocklist",
        "blocklistChanged",
        "message",
        "acked",
        "delivered",
        "displayed",
        "messageError",
        "chatState",
        "decryptFailed",
        "devices",
        "roomJoined",
        "roomLeft",
        "occupant",
        "roomSubject",
        "roomStanzaId",
        "roomInfoChanged",
        "roomConfigChanged",
        "fileOffer",
        "fileOfferEnded",
        "result",
        "progress"
    };

    @Test
    public void everyKindReachesAHandler() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.reconnect();
        for (final String kind : KINDS) {
            final String json = kind.equals("devices") ? "oops" : "{}";
            rig.glue().onEvent.accept(kind, json);
        }
        rig.drain();
        final String log = Rig.log();
        assertFalse("a kind fell to the default case", log.contains("event=glue_event_unported"));
        for (final String kind : KINDS) {
            assertTrue("no handler log for kind " + kind, log.contains("kind=" + kind));
        }
    }

    @Test
    public void progressWithoutResultDoesNotThrow() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.reconnect();
        final Field field = rig.connection.getClass().getDeclaredField("pipe");
        field.setAccessible(true);
        final EventPipe pipe = (EventPipe) field.get(rig.connection);
        pipe.call("Presence", glue -> glue.setPresence("", ""), null, (done, total) -> {});
        rig.drain();
        rig.glue().emit("result", "{\"id\":\"req-0\",\"op\":\"Presence\"}");
        rig.drain();
        assertFalse("the call task failed", Rig.log().contains("event=glue_task_failed"));
    }

    private static EventPipe pipeOf(final Rig rig) throws Exception {
        final Field field = rig.connection.getClass().getDeclaredField("pipe");
        field.setAccessible(true);
        return (EventPipe) field.get(rig.connection);
    }

    @Test
    public void storedAliasSetsClientKeyBeforeStart() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.account.setPrivateKeyAlias("alice-cert");
        rig.reconnect();
        assertEquals(1, rig.glue().clientKeySets);
        final GoGlue.ClientKey key = rig.glue().keyAtStart;
        assertTrue("no client key at start", key instanceof KeyChainClientKey);
        assertEquals("alice-cert", ((KeyChainClientKey) key).alias);
    }

    @Test
    public void noAliasSetsNoClientKey() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.reconnect();
        assertEquals(1, rig.glue().starts);
        assertEquals(0, rig.glue().clientKeySets);
    }

    @Test
    public void networkChangedSendsOnlyOnChange() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.reconnect();
        final EventPipe pipe = pipeOf(rig);

        pipe.networkChanged(true);
        pipe.networkChanged(true);
        assertEquals(List.of(true), rig.glue().networkChanges);

        pipe.networkChanged(false);
        assertEquals(List.of(true, false), rig.glue().networkChanges);

        rig.connection.reconnect();
        rig.drain();
        pipe.networkChanged(false);
        assertEquals(List.of(false), rig.glue().networkChanges);
    }
}
