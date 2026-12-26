package com.siproxygo.bisat;

import com.google.common.base.Strings;
import com.google.common.collect.ImmutableSet;
import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.jingle.Media;
import com.siproxygo.xmpp.manager.JingleManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.webrtc.PeerConnection;

public final class CallHandler {

    private final Account account;
    private final XmppConnection connection;

    public CallHandler(final Account account, final XmppConnection connection) {
        this.account = account;
        this.connection = connection;
    }

    public void handle(final String kind, final String json) {
        final JSONObject event;
        try {
            event = new JSONObject(json);
        } catch (final JSONException e) {
            BisatLog.w("glue_event_bad", "kind", kind, "account", jid());
            return;
        }
        final String sid = event.optString("sid");
        BisatLog.d("glue_event", "kind", kind, "account", jid(), "sid", sid);
        if (sid.isEmpty()) {
            BisatLog.w("glue_call_bad", "kind", kind, "account", jid());
            return;
        }
        final var manager = connection.getManager(JingleManager.class);
        switch (kind) {
            case "callIncoming" -> incoming(manager, sid, event);
            case "callMissed" -> missed(manager, sid, event);
            case "callRinging" -> ringing(manager, sid, event);
            case "callAccepted" -> accepted(manager, sid, event);
            default -> {
                final var rtpConnection = manager.findRtpConnection(sid);
                if (rtpConnection == null) {
                    if (kind.equals("callEnded")
                            && manager.proposalEnded(sid, event.optString("reason"))) {
                        return;
                    }
                    if (kind.equals("callEnded")
                            && event.optBoolean("elsewhere")
                            && "success".equals(event.optString("reason"))) {
                        manager.acceptedElsewhere(sid);
                        return;
                    }
                    BisatLog.d("glue_call_unknown", "kind", kind, "account", jid(), "sid", sid);
                    return;
                }
                switch (kind) {
                    case "callOffer" -> rtpConnection.receiveOffer(event.optString("sdp"));
                    case "callAnswer" -> rtpConnection.receiveAnswer(event.optString("sdp"));
                    case "callRenegotiate" ->
                            rtpConnection.receiveRenegotiation(
                                    event.optString("sdp"),
                                    event.optBoolean("offer"),
                                    event.optString("kind"),
                                    media(event));
                    case "callCandidate" -> {
                        final JSONObject candidate = event.optJSONObject("candidate");
                        if (candidate != null) {
                            rtpConnection.receiveCandidate(
                                    candidate.optString("mid"),
                                    candidate.optInt("mLineIndex"),
                                    candidate.optString("candidate"));
                        }
                    }
                    case "callEnded" ->
                            rtpConnection.receiveEnded(
                                    event.optString("reason"),
                                    event.optString("text"),
                                    event.optString("by"),
                                    event.optBoolean("elsewhere"));
                    case "callContentAdd" ->
                            rtpConnection.receiveContentAdd(
                                    contents(event), event.optBoolean("withdrawn"));
                    case "callInfo" ->
                            BisatLog.d(
                                    "glue_call_info",
                                    "kind",
                                    kind,
                                    "sid",
                                    sid,
                                    "info",
                                    event.optString("info"),
                                    "media",
                                    event.optString("media"));
                    default -> BisatLog.d("glue_call_unhandled", "kind", kind, "sid", sid);
                }
            }
        }
    }

    private void incoming(final JingleManager manager, final String sid, final JSONObject event) {
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        if (from == null) {
            BisatLog.w("glue_call_bad", "kind", "callIncoming", "account", jid());
            return;
        }
        manager.incomingCall(
                from, sid, media(event), time(event), event.optString("replaces"));
    }

    private void ringing(final JingleManager manager, final String sid, final JSONObject event) {
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        if (from == null) {
            BisatLog.w("glue_call_bad", "kind", "callRinging", "account", jid());
            return;
        }
        manager.updateProposedSessionDiscovered(
                from, sid, JingleManager.DeviceDiscoveryState.DISCOVERED);
    }

    private void accepted(final JingleManager manager, final String sid, final JSONObject event) {
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        if (from == null || !from.isFullJid()) {
            BisatLog.w("glue_call_bad", "kind", "callAccepted", "account", jid());
            return;
        }
        manager.callAccepted(from, sid);
    }

    private void missed(final JingleManager manager, final String sid, final JSONObject event) {
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        if (from == null) {
            BisatLog.w("glue_call_bad", "kind", "callMissed", "account", jid());
            return;
        }
        final boolean elsewhere = event.optBoolean("elsewhere");
        final boolean accepted = elsewhere && "success".equals(event.optString("reason"));
        manager.missedCall(from, sid, time(event), elsewhere, accepted);
    }

    private static Set<Media> media(final JSONObject event) {
        final JSONArray media = event.optJSONArray("media");
        final Set<Media> out = new HashSet<>();
        for (int i = 0; media != null && i < media.length(); i++) {
            out.add(Media.of(media.optString(i)));
        }
        return out;
    }

    private static Map<String, Media> contents(final JSONObject event) {
        final JSONArray mids = event.optJSONArray("mids");
        final JSONArray media = event.optJSONArray("media");
        final Map<String, Media> out = new LinkedHashMap<>();
        for (int i = 0; mids != null && media != null && i < mids.length(); i++) {
            out.put(mids.optString(i), Media.of(media.optString(i)));
        }
        return out;
    }

    private static long time(final JSONObject event) {
        final long delay = event.optLong("delay");
        return delay > 0 ? delay : System.currentTimeMillis();
    }

    public record IceSet(Collection<PeerConnection.IceServer> servers, boolean relayOnly) {
        public static IceSet none(final boolean accountHasProxy) {
            return new IceSet(ImmutableSet.of(), accountHasProxy);
        }

        public boolean useRelay(final boolean useRelaysSetting) {
            return relayOnly || useRelaysSetting;
        }
    }

    public static IceSet iceSet(final String json, final boolean accountHasProxy) {
        final JSONObject value;
        try {
            value = new JSONObject(json);
        } catch (final JSONException e) {
            BisatLog.w("ice_servers_bad", "err", e.getMessage());
            return IceSet.none(accountHasProxy);
        }
        final JSONArray servers = value.optJSONArray("servers");
        final List<PeerConnection.IceServer> out = new ArrayList<>();
        for (int i = 0; servers != null && i < servers.length(); i++) {
            final JSONObject server = servers.optJSONObject(i);
            final String url = server == null ? "" : server.optString("url");
            if (url.isEmpty()) {
                continue;
            }
            final String username = Strings.emptyToNull(server.optString("username"));
            final String password = Strings.emptyToNull(server.optString("password"));
            final var builder = PeerConnection.IceServer.builder(url);
            builder.setTlsCertPolicy(PeerConnection.TlsCertPolicy.TLS_CERT_POLICY_INSECURE_NO_CHECK);
            if (username != null && password != null) {
                builder.setUsername(username);
                builder.setPassword(password);
            } else if (url.startsWith("turn")) {
                BisatLog.w("ice_server_skipped", "url", url, "reason", "no_creds");
                continue;
            }
            out.add(builder.createIceServer());
        }
        final boolean relayOnly = value.optBoolean("relayOnly");
        BisatLog.d("ice_servers", "count", out.size(), "relayOnly", relayOnly);
        return new IceSet(out, relayOnly);
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
