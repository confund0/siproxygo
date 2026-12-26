package com.siproxygo.ui;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class XepNames {

    private XepNames() {}

    record Entry(int number, String name) {
        String text() {
            return String.format("XEP-%04d %s", number, name);
        }
    }

    private static final Map<String, Entry> EXACT =
            Map.ofEntries(
                    Map.entry("http://jabber.org/protocol/disco#info", new Entry(30, "Service Discovery")),
                    Map.entry("http://jabber.org/protocol/disco#items", new Entry(30, "Service Discovery")),
                    Map.entry("jabber:x:data", new Entry(4, "Data Forms")),
                    Map.entry("jabber:iq:last", new Entry(12, "Last Activity")),
                    Map.entry("jabber:iq:privacy", new Entry(16, "Privacy Lists")),
                    Map.entry("http://jabber.org/protocol/muc", new Entry(45, "Multi-User Chat")),
                    Map.entry("jabber:iq:private", new Entry(49, "Private XML Storage")),
                    Map.entry("http://jabber.org/protocol/commands", new Entry(50, "Ad-Hoc Commands")),
                    Map.entry("vcard-temp", new Entry(54, "vcard-temp")),
                    Map.entry("jabber:iq:register", new Entry(77, "In-Band Registration")),
                    Map.entry("jabber:iq:version", new Entry(92, "Software Version")),
                    Map.entry("http://jabber.org/protocol/caps", new Entry(115, "Entity Capabilities")),
                    Map.entry("msgoffline", new Entry(160, "Flexible Offline Message Retrieval")),
                    Map.entry("urn:xmpp:blocking", new Entry(191, "Blocking Command")),
                    Map.entry("urn:xmpp:sm:3", new Entry(198, "Stream Management")),
                    Map.entry("urn:xmpp:ping", new Entry(199, "Ping")),
                    Map.entry("urn:xmpp:time", new Entry(202, "Entity Time")),
                    Map.entry("urn:xmpp:extdisco:1", new Entry(215, "External Service Discovery")),
                    Map.entry("urn:xmpp:extdisco:2", new Entry(215, "External Service Discovery")),
                    Map.entry("urn:xmpp:features:rosterver", new Entry(237, "Roster Versioning")),
                    Map.entry("urn:xmpp:carbons:2", new Entry(280, "Message Carbons")),
                    Map.entry("urn:xmpp:vcard4", new Entry(292, "vCard4 Over XMPP")),
                    Map.entry("urn:xmpp:hashes:2", new Entry(300, "Hashes")),
                    Map.entry("urn:xmpp:tmp:roster-management:0", new Entry(321, "Remote Roster")),
                    Map.entry("urn:xmpp:csi:0", new Entry(352, "Client State Indication")),
                    Map.entry("urn:xmpp:push:0", new Entry(357, "Push Notifications")),
                    Map.entry("urn:xmpp:sid:0", new Entry(359, "Unique and Stable Stanza IDs")),
                    Map.entry("urn:xmpp:http:upload:0", new Entry(363, "HTTP File Upload")),
                    Map.entry("urn:xmpp:spam-report:0", new Entry(377, "Spam Reporting")),
                    Map.entry(
                            "urn:xmpp:features:pre-approval",
                            new Entry(379, "Pre-Authenticated Roster Subscription")),
                    Map.entry("urn:xmpp:sasl:2", new Entry(388, "Extensible SASL Profile")),
                    Map.entry("urn:xmpp:bind:0", new Entry(386, "Bind 2")),
                    Map.entry("urn:xmpp:invite", new Entry(401, "Easy User Onboarding")),
                    Map.entry("urn:xmpp:bookmarks:1", new Entry(402, "PEP Native Bookmarks")),
                    Map.entry("urn:xmpp:occupant-id:0", new Entry(421, "Occupant Identifiers")),
                    Map.entry("urn:xmpp:fast:0", new Entry(484, "FAST")),
                    Map.entry(
                            "urn:xmpp:mds:displayed:0",
                            new Entry(490, "Message Displayed Synchronization")));

    private static final Map<String, Entry> PREFIXES =
            Map.of(
                    "http://jabber.org/protocol/pubsub", new Entry(60, "Publish-Subscribe"),
                    "urn:xmpp:mam:2", new Entry(313, "Message Archive Management"));

    private static Entry lookup(final String feature) {
        final Entry exact = EXACT.get(feature);
        if (exact != null) {
            return exact;
        }
        for (final var prefixEntry : PREFIXES.entrySet()) {
            final String prefix = prefixEntry.getKey();
            if (feature.equals(prefix) || feature.startsWith(prefix + "#")) {
                return prefixEntry.getValue();
            }
        }
        return null;
    }

    static List<String> xepsOf(final Collection<String> features) {
        final TreeMap<Integer, String> byNumber = new TreeMap<>();
        for (final String feature : features) {
            final Entry entry = lookup(feature);
            if (entry != null) {
                byNumber.put(entry.number(), entry.text());
            }
        }
        return new ArrayList<>(byNumber.values());
    }
}
