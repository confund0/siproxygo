package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.http.ServiceOutageStatus;
import java.util.List;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class OutageStatusTest {

    private static final long HOUR = 3_600_000L;

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private static String status(final boolean outage, final long beginning, final long end) {
        return "{\"outage\":"
                + outage
                + ",\"planned\":true,\"beginning\":"
                + beginning
                + ",\"expectedEnd\":"
                + end
                + ",\"message\":{\"default\":\"maintenance\"}}";
    }

    @Test
    public void fetchStoresTheResult() throws Exception {
        final int from = rig.glue().calls.size();
        rig.service.fetchServiceOutageStatus(rig.account);
        rig.drain();
        assertEquals(List.of("outageStatus"), rig.callsAfter(from));
        final long now = System.currentTimeMillis();
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"OutageStatus\",\"value\":"
                        + status(true, now - HOUR, now + HOUR)
                        + "}");
        final var sos = rig.account.getServiceOutageStatus();
        assertTrue(sos.isNow());
        assertTrue(sos.isPlanned());
        assertEquals(now + HOUR, sos.getExpectedEnd());
        assertEquals("maintenance", sos.getMessage());
    }

    @Test
    public void fetchErrorKeepsNoStatus() throws Exception {
        final int from = rig.glue().calls.size();
        rig.service.fetchServiceOutageStatus(rig.account);
        rig.drain();
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"OutageStatus\",\"error\":{\"code\":\"notSupported\","
                        + "\"text\":\"no addresses\"}}");
        assertNull(rig.account.getServiceOutageStatus());
    }

    @Test
    public void isNowNeedsOutageAndTheTimeWindow() throws Exception {
        final long now = System.currentTimeMillis();
        assertFalse(of(status(false, now - HOUR, now + HOUR)).isNow());
        assertFalse(of(status(true, now + HOUR, now + 2 * HOUR)).isNow());
        assertFalse(of(status(true, now - 2 * HOUR, now - HOUR)).isNow());
        assertFalse(of(status(true, now - HOUR, 0)).isNow());
        assertFalse(
                of("{\"outage\":true,\"beginning\":1,\"expectedEnd\":" + (now + HOUR) + "}")
                        .isNow());
    }

    private static ServiceOutageStatus of(final String json) throws Exception {
        return ServiceOutageStatus.of(new JSONObject(json));
    }
}
