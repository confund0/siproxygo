package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.common.util.concurrent.ListenableFuture;
import com.siproxygo.entities.Account;
import java.io.File;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RemoveAccountTest {

    private static final String LOG_LINE = "event=account_remove account=alice@example.org result=";
    private static final String OWN_DEVICE_LINE =
            "event=own_device_remove account=alice@example.org result=";

    private Rig rig;
    private File store;
    private Boolean storeAtStop;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        store = BisatConfig.storeFile(rig.app, rig.account);
        store.getParentFile().mkdirs();
        Files.write(store.toPath(), new byte[] {1, 2, 3});
        rig.glue().onStop = () -> storeAtStop = store.exists();
    }

    private ListenableFuture<Void> remove() throws Exception {
        final int from = rig.glue().calls.size();
        final var future = rig.service.removeAccountOnServer(rig.account);
        rig.drain();
        assertEquals(List.of("removeAccount"), rig.callsAfter(from));
        return future;
    }

    private String result(final int index, final String tail) {
        return "{\"id\":\"req-" + index + "\",\"op\":\"RemoveAccount\"" + tail + "}";
    }

    private void deleteAccount() throws Exception {
        try {
            rig.service.deleteAccount(rig.account);
        } catch (final IllegalStateException e) {
            assertEquals("Application is not Conversations", e.getMessage());
        }
        rig.drain();
        rig.drain();
    }

    @Test
    public void successDeletesTheStoreAfterTheStop() throws Exception {
        final int index = rig.glue().calls.size();
        final var future = remove();
        rig.emit("{\"state\":\"disconnected\"}");
        rig.emit("result", result(index, ""));
        future.get(5, TimeUnit.SECONDS);
        deleteAccount();
        assertEquals(1, rig.glue().stops);
        assertEquals(Boolean.TRUE, storeAtStop);
        assertFalse(store.exists());
        assertFalse(rig.service.getAccounts().contains(rig.account));
        final String log = Rig.log();
        assertTrue(log, log.contains(LOG_LINE + "ok"));
        assertTrue(log, log.contains("event=store_deleted account=alice@example.org"));
    }

    @Test
    public void stanzaErrorKeepsTheAccountAndStore() throws Exception {
        final int index = rig.glue().calls.size();
        final var future = remove();
        rig.emit(
                "result",
                result(
                        index,
                        ",\"error\":{\"code\":\"stanza\",\"condition\":\"not-allowed\","
                                + "\"text\":\"no\"}"));
        final var e =
                assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
        assertEquals("stanza", ((GlueException) e.getCause()).error().code());
        assertEquals(0, rig.glue().stops);
        assertTrue(store.exists());
        assertTrue(rig.service.getAccounts().contains(rig.account));
        assertEquals(Account.State.ONLINE, rig.account.getStatus());
        final String log = Rig.log();
        assertTrue(log, log.contains(LOG_LINE + "stanza"));
    }

    private int deleteOnline() throws Exception {
        final int index = rig.glue().calls.size();
        deleteAccount();
        assertEquals(List.of("removeOwnDevice"), rig.callsAfter(index));
        assertEquals(0, rig.glue().stops);
        assertTrue(store.exists());
        assertFalse(rig.service.getAccounts().contains(rig.account));
        return index;
    }

    private String ownDeviceResult(final int index, final String tail) {
        return "{\"id\":\"req-" + index + "\",\"op\":\"RemoveOwnDevice\"" + tail + "}";
    }

    @Test
    public void successRemovesOwnDeviceThenStops() throws Exception {
        final int index = deleteOnline();
        rig.emit("result", ownDeviceResult(index, ""));
        assertEquals(1, rig.glue().stops);
        assertEquals(Boolean.TRUE, storeAtStop);
        assertFalse(store.exists());
        final String log = Rig.log();
        assertTrue(log, log.contains(OWN_DEVICE_LINE + "ok"));
    }

    @Test
    public void stanzaErrorStillDeletesLocally() throws Exception {
        final int index = deleteOnline();
        rig.emit(
                "result",
                ownDeviceResult(
                        index,
                        ",\"error\":{\"code\":\"stanza\",\"condition\":\"not-allowed\","
                                + "\"text\":\"no\"}"));
        assertEquals(1, rig.glue().stops);
        assertEquals(Boolean.TRUE, storeAtStop);
        assertFalse(store.exists());
        final String log = Rig.log();
        assertTrue(log, log.contains(OWN_DEVICE_LINE + "stanza"));
    }

    @Test
    public void messageWhileWaitingIsDropped() throws Exception {
        deleteOnline();
        rig.emit(
                "message",
                "{\"id\":\"m1\",\"from\":\"bob@example.org/phone\","
                        + "\"to\":\"alice@example.org/SiproxyGo.abcd\",\"type\":\"chat\","
                        + "\"body\":\"hi\",\"stanzaId\":\"s1\",\"sent\":false,\"delay\":0,"
                        + "\"device\":0,\"markable\":true,\"refId\":\"m1\"}");
        assertTrue(
                rig.service.getConversations().stream()
                        .noneMatch(c -> c.getAccount() == rig.account));
        final String log = Rig.log();
        assertTrue(log, log.contains("kind=message reason=deleted"));
    }

    @Test
    public void glueStopWhileWaitingStillDeletes() throws Exception {
        deleteOnline();
        rig.connection.disconnect();
        rig.drain();
        rig.drain();
        assertEquals(1, rig.glue().stops);
        assertEquals(Boolean.TRUE, storeAtStop);
        assertFalse(store.exists());
        final String log = Rig.log();
        assertTrue(log, log.contains(OWN_DEVICE_LINE + "stopped"));
    }

    @Test
    public void offlineAccountSkipsTheCall() throws Exception {
        rig.emit("{\"state\":\"disconnected\"}");
        assertFalse(rig.account.getStatus() == Account.State.ONLINE);
        final int index = rig.glue().calls.size();
        deleteAccount();
        assertFalse(rig.callsAfter(index).contains("removeOwnDevice"));
        assertEquals(1, rig.glue().stops);
        assertEquals(Boolean.TRUE, storeAtStop);
        assertFalse(store.exists());
    }

    @Test
    public void disconnectedAfterSuccessIsNoErrorAndNoReconnect() throws Exception {
        remove();
        rig.emit("{\"state\":\"disconnected\"}");
        assertEquals(Account.State.OFFLINE, rig.account.getStatus());
        assertFalse(rig.account.getStatus().isError());
        ShadowSystemClock.advanceBy(Duration.ofMinutes(10));
        rig.service.manageAccountConnectionStatesInternal();
        rig.drain();
        assertEquals(1, rig.glues.size());
        assertEquals(0, rig.glue().stops);
    }
}
