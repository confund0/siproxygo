package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;

import android.net.ConnectivityManager;
import com.siproxygo.entities.Account;
import java.time.Duration;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class KeepaliveTest {

    @Test
    public void onlineAccountWithNoJavaTrafficDoesNotReconnect() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.reconnect();
        rig.emit("{\"state\":\"connected\"}");
        assertEquals(Account.State.ONLINE, rig.account.getStatus());
        ShadowSystemClock.advanceBy(Duration.ofHours(2));
        rig.service.manageAccountConnectionStatesInternal();
        rig.drain();
        rig.service.manageAccountConnectionStatesInternal();
        rig.drain();
        assertEquals(Account.State.ONLINE, rig.account.getStatus());
        assertEquals(1, rig.glues.size());
        assertEquals(0, rig.glue().stops);
        assertEquals(1, rig.glue().networkChanges.size());
    }

    @Test
    public void offlineWhileBisatRetriesDoesNotRestart() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.reconnect();
        rig.emit("{\"state\":\"connected\"}");
        rig.emit("{\"state\":\"disconnected\",\"error\":{\"code\":\"net\",\"text\":\"read: reset\"}}");
        assertEquals(Account.State.OFFLINE, rig.account.getStatus());
        ShadowSystemClock.advanceBy(Duration.ofSeconds(30));
        rig.service.manageAccountConnectionStatesInternal();
        rig.drain();
        assertEquals(1, rig.glues.size());
        assertEquals(0, rig.glue().stops);
        assertEquals(1, rig.glue().networkChanges.size());
        assertEquals(Account.State.OFFLINE, rig.account.getStatus());
    }

    @Test
    public void offlineWithoutGlueConnects() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.service.manageAccountConnectionStatesInternal();
        rig.drain();
        assertEquals(1, rig.glues.size());
        assertEquals(1, rig.glue().starts);
    }

    @Test
    public void failedFirstConnectIsRetriedByJava() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.reconnect();
        rig.emit("{\"state\":\"failed\",\"error\":{\"code\":\"net\",\"text\":\"dial tcp: refused\"}}");
        final FakeGoGlue first = rig.glue();
        ShadowSystemClock.advanceBy(Duration.ofMinutes(10));
        rig.service.manageAccountConnectionStatesInternal();
        rig.drain();
        assertEquals(2, rig.glues.size());
        assertEquals(1, first.stops);
        assertEquals(1, rig.glue().starts);
    }

    @Test
    public void connectivityChangeWithSameValueSendsOnce() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.reconnect();
        rig.manage(ConnectivityManager.CONNECTIVITY_ACTION);
        assertEquals(Account.State.CONNECTING, rig.account.getStatus());
        assertEquals(1, rig.glue().networkChanges.size());
        rig.emit("{\"state\":\"connected\"}");
        rig.manage(ConnectivityManager.CONNECTIVITY_ACTION);
        assertEquals(1, rig.glue().networkChanges.size());
        assertEquals(1, rig.glues.size());
    }
}
