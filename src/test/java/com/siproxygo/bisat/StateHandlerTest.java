package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.provider.Settings;
import com.siproxygo.entities.Account;
import java.util.Collections;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class StateHandlerTest {

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
    }

    @Test
    public void newClientErrorCode() {
        assertEquals(
                "invalidArgument",
                StateHandler.code("{\"code\":\"invalidArgument\",\"text\":\"x\"}"));
        assertEquals("", StateHandler.code("input: x"));
    }

    @Test
    public void reconnectStartsGlueAndConnects() throws Exception {
        rig.reconnect();
        assertEquals(1, rig.glues.size());
        assertEquals(1, rig.glue().starts);
        assertEquals(Account.State.CONNECTING, rig.account.getStatus());
        rig.emit("{\"state\":\"connecting\"}");
        assertEquals(Account.State.CONNECTING, rig.account.getStatus());
    }

    @Test
    public void connectedRunsOnlinePathOnce() throws Exception {
        rig.reconnect();
        rig.emit("{\"state\":\"connected\",\"jid\":\"alice@example.org/SiproxyGo.abcd\"}");
        assertEquals(Account.State.ONLINE, rig.account.getStatus());
        assertTrue(rig.account.isOptionSet(Account.OPTION_LOGGED_IN_SUCCESSFULLY));
        rig.drain();
        assertEquals(1, Collections.frequency(rig.glue().calls, "bookmarks"));
        assertEquals(1, rig.glue().actives.size());

        rig.emit("{\"state\":\"connected\",\"jid\":\"alice@example.org/SiproxyGo.abcd\"}");
        rig.drain();
        assertEquals(1, Collections.frequency(rig.glue().calls, "bookmarks"));
        assertEquals(1, rig.glue().actives.size());
    }

    @Test
    public void bindPathDoesNotCallSetPresence() throws Exception {
        rig.reconnect();
        rig.emit("{\"state\":\"connected\",\"jid\":\"alice@example.org/SiproxyGo.abcd\"}");
        assertEquals(Account.State.ONLINE, rig.account.getStatus());
        rig.drain();
        for (final String call : rig.glue().calls) {
            assertFalse("bind path called setPresence: " + call, call.startsWith("setPresence"));
        }
    }

    @Test
    public void resumedGoesOnlineWithoutBindPath() throws Exception {
        rig.reconnect();
        rig.emit("{\"state\":\"connected\",\"resumed\":true}");
        assertEquals(Account.State.ONLINE, rig.account.getStatus());
        assertFalse(rig.account.isOptionSet(Account.OPTION_LOGGED_IN_SUCCESSFULLY));
    }

    @Test
    public void boundResourceIsSaved() throws Exception {
        rig.reconnect();
        rig.emit("{\"state\":\"connected\",\"jid\":\"alice@example.org/other\"}");
        assertEquals("other", rig.account.getResource());
        assertEquals("other", rig.saved().getResource());
    }

    @Test
    public void disconnectedGoesOffline() throws Exception {
        rig.reconnect();
        rig.emit("{\"state\":\"connected\"}");
        rig.emit(
                "{\"state\":\"disconnected\",\"error\":{\"code\":\"net\",\"text\":\"read: connection reset\"}}");
        assertEquals(Account.State.OFFLINE, rig.account.getStatus());
    }

    @Test
    public void failedAuth() throws Exception {
        assertFailed("auth", Account.State.UNAUTHORIZED);
    }

    @Test
    public void failedTls() throws Exception {
        assertFailed("tls", Account.State.TLS_ERROR);
    }

    @Test
    public void failedClientKey() throws Exception {
        assertFailed("clientKey", Account.State.CLIENT_KEY_ERROR);
    }

    @Test
    public void failedClientCert() throws Exception {
        assertFailed("clientCert", Account.State.CLIENT_CERT_REFUSED);
        assertFalse(Account.State.CLIENT_CERT_REFUSED.isAttemptReconnect());
    }

    @Test
    public void failedTlsCertOffersSpki() throws Exception {
        rig.reconnect();
        rig.emit(
                "{\"state\":\"failed\",\"error\":{\"code\":\"tlsCert\",\"spki\":\""
                        + "ab".repeat(32)
                        + "\"}}");
        assertEquals(Account.State.TLS_ERROR, rig.account.getStatus());
        assertEquals("ab".repeat(32), rig.account.getOfferedSpki());
    }

    @Test
    public void otherFailureAfterTlsCertClearsOfferedSpki() throws Exception {
        rig.reconnect();
        rig.emit(
                "{\"state\":\"failed\",\"error\":{\"code\":\"tlsCert\",\"spki\":\""
                        + "ab".repeat(32)
                        + "\"}}");
        rig.emit("{\"state\":\"connecting\"}");
        assertNull(rig.account.getOfferedSpki());
        rig.emit(
                "{\"state\":\"failed\",\"error\":{\"code\":\"tlsCert\",\"spki\":\""
                        + "ab".repeat(32)
                        + "\"}}");
        rig.emit("{\"state\":\"failed\",\"error\":{\"code\":\"tls\"}}");
        assertEquals(Account.State.TLS_ERROR, rig.account.getStatus());
        assertNull(rig.account.getOfferedSpki());
    }

    @Test
    public void connectedClearsOfferedSpki() throws Exception {
        rig.reconnect();
        rig.emit(
                "{\"state\":\"failed\",\"error\":{\"code\":\"tlsCert\",\"spki\":\""
                        + "ab".repeat(32)
                        + "\"}}");
        assertEquals("ab".repeat(32), rig.account.getOfferedSpki());
        rig.reconnect();
        rig.emit("{\"state\":\"connected\"}");
        assertEquals(null, rig.account.getOfferedSpki());
    }

    @Test
    public void failedProxy() throws Exception {
        assertFailed("proxy", Account.State.PROXY_NOT_AVAILABLE);
    }

    @Test
    public void failedNet() throws Exception {
        networkUp();
        assertFailed("net", Account.State.SERVER_NOT_FOUND);
    }

    @Test
    public void failedNetNoInternet() throws Exception {
        networkDown(false);
        assertFailed("net", Account.State.NO_INTERNET);
    }

    @Test
    public void failedNetAirplaneMode() throws Exception {
        networkDown(true);
        assertFailed("net", Account.State.AIRPLANE_MODE);
    }

    @Test
    public void staleOnlinePathAfterDatabaseWaitDoesNotRun() throws Exception {
        final Rig waiting = new Rig("bob@example.org/SiproxyGo.efgh", false);
        waiting.reconnect();
        waiting.glue().emitState("{\"state\":\"connected\"}");
        final long until = System.currentTimeMillis() + 10_000;
        while (!Rig.log().contains("account=bob@example.org state=connected")) {
            if (System.currentTimeMillis() > until) {
                throw new AssertionError("connected event not handled");
            }
            Thread.sleep(20);
        }
        waiting.connection.disconnect();
        waiting.service.restoredFromDatabaseLatch.countDown();
        waiting.drain();
        assertFalse(waiting.account.isOptionSet(Account.OPTION_LOGGED_IN_SUCCESSFULLY));
        assertEquals(Account.State.CONNECTING, waiting.account.getStatus());
    }

    @Test
    public void failedStore() throws Exception {
        assertFailed("storeKey", Account.State.INCOMPATIBLE_SERVER);
    }

    @Test
    public void failedState() throws Exception {
        assertFailed("notConnected", Account.State.INCOMPATIBLE_SERVER);
    }

    @Test
    public void eventsOfStoppedGlueDrop() throws Exception {
        rig.reconnect();
        final FakeGoGlue old = rig.glue();
        rig.reconnect();
        assertEquals(1, old.stops);
        old.emitState("{\"state\":\"connected\"}");
        rig.drain();
        assertEquals(Account.State.CONNECTING, rig.account.getStatus());
        rig.emit("{\"state\":\"connected\"}");
        assertEquals(Account.State.ONLINE, rig.account.getStatus());
    }

    private void networkUp() {
        final var connectivity = rig.app.getSystemService(ConnectivityManager.class);
        Shadows.shadowOf(connectivity).setDefaultNetworkActive(true);
        final NetworkCapabilities capabilities = ShadowNetworkCapabilities.newInstance();
        Shadows.shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        Shadows.shadowOf(connectivity)
                .setNetworkCapabilities(connectivity.getActiveNetwork(), capabilities);
    }

    private void networkDown(final boolean airplaneMode) {
        final var connectivity = rig.app.getSystemService(ConnectivityManager.class);
        Shadows.shadowOf(connectivity).setDefaultNetworkActive(false);
        Settings.Global.putInt(
                rig.app.getContentResolver(),
                Settings.Global.AIRPLANE_MODE_ON,
                airplaneMode ? 1 : 0);
    }

    private void assertFailed(final String code, final Account.State expected) throws Exception {
        rig.reconnect();
        rig.emit("{\"state\":\"failed\",\"error\":{\"code\":\"" + code + "\",\"text\":\"x\"}}");
        assertEquals(expected, rig.account.getStatus());
        assertEquals(1, rig.glues.size());
    }
}
