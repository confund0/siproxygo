package com.siproxygo.bisat;

import static org.junit.Assert.assertTrue;

import com.siproxygo.xmpp.manager.CarbonsManager;
import com.siproxygo.xmpp.manager.MessageArchiveManager;
import com.siproxygo.xmpp.manager.PepManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class FeatureFlagsTest {

    @Test
    public void carbonsFeatureIsPresent() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        assertTrue(rig.connection.getManager(CarbonsManager.class).hasFeature());
    }

    @Test
    public void mamFeatureIsPresent() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        assertTrue(rig.connection.getManager(MessageArchiveManager.class).hasFeature());
    }

    @Test
    public void pepIsAvailable() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        assertTrue(rig.connection.getManager(PepManager.class).isAvailable());
    }
}
