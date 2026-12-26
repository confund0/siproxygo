package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class XepNamesTest {

    @Test
    public void discoInfoAndItemsGiveOneServiceDiscoveryEntry() {
        final List<String> xeps =
                XepNames.xepsOf(
                        List.of(
                                "http://jabber.org/protocol/disco#info",
                                "http://jabber.org/protocol/disco#items"));
        assertEquals(List.of("XEP-0030 Service Discovery"), xeps);
    }

    @Test
    public void pubsubSubFeatureGivesPublishSubscribe() {
        final List<String> xeps =
                XepNames.xepsOf(List.of("http://jabber.org/protocol/pubsub#owner"));
        assertEquals(List.of("XEP-0060 Publish-Subscribe"), xeps);
    }

    @Test
    public void mamExtendedGivesMessageArchiveManagement() {
        final List<String> xeps = XepNames.xepsOf(List.of("urn:xmpp:mam:2#extended"));
        assertEquals(List.of("XEP-0313 Message Archive Management"), xeps);
    }

    @Test
    public void prefixNeedsABoundary() {
        assertTrue(XepNames.xepsOf(List.of("urn:xmpp:mam:20")).isEmpty());
    }

    @Test
    public void unknownNamespaceGivesNothing() {
        assertTrue(XepNames.xepsOf(List.of("urn:xmpp:tmp:unknown:0")).isEmpty());
    }

    @Test
    public void listIsSortedByNumber() {
        final List<String> xeps =
                XepNames.xepsOf(List.of("urn:xmpp:ping", "jabber:x:data", "urn:xmpp:blocking"));
        assertEquals(
                List.of("XEP-0004 Data Forms", "XEP-0191 Blocking Command", "XEP-0199 Ping"),
                xeps);
    }
}
