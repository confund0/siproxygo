package com.siproxygo.bisat;

import static org.junit.Assert.assertTrue;

import com.siproxygo.xml.Namespace;
import com.siproxygo.android.xmpp.model.disco.info.InfoQuery;
import com.siproxygo.android.xmpp.model.stanza.Iq;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class XmppConnectionTest {

    @Test
    public void unportedLogHasChildNamespace() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final var iq = new Iq(Iq.Type.GET, new InfoQuery());
        rig.connection.sendIqPacket(iq, true);
        assertTrue(Rig.log().contains("namespace=" + Namespace.DISCO_INFO));
    }

    @Test
    public void unportedLogHasNoneForChildlessStanza() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final var iq = new Iq(Iq.Type.GET);
        rig.connection.sendIqPacket(iq, true);
        assertTrue(Rig.log().contains("namespace=none"));
    }
}
