package com.siproxygo.bisat;

import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public record ChatAddress(
        String kind,
        String address,
        String action,
        String body,
        String password,
        String preauth,
        String name,
        List<OmemoKey> omemo,
        @Nullable Room room) {

    public static final String PERSON = "person";
    public static final String ROOM = "room";
    public static final String ROOM_SERVICE = "roomService";
    public static final String SERVER = "server";

    public record OmemoKey(long device, String fingerprint) {}

    public record Room(
            boolean exists,
            boolean passwordProtected,
            String name,
            String description,
            String subject,
            int occupants) {}

    public record Outcome(@Nullable ChatAddress address, @Nullable GlueError error) {}

    public interface Calls {
        String parseAddress(String input);

        String fetchInvitePage(String link, String proxy);
    }

    public static volatile Calls calls =
            new Calls() {
                @Override
                public String parseAddress(final String input) {
                    return mobile.Mobile.parseAddress(input);
                }

                @Override
                public String fetchInvitePage(final String link, final String proxy) {
                    return mobile.Mobile.fetchInvitePage(link, proxy);
                }
            };

    public static Outcome parse(final String input) {
        return outcome(calls.parseAddress(input), "ParseAddress");
    }

    public static Outcome fetchInvitePage(final String link) {
        return outcome(calls.fetchInvitePage(link, ""), "FetchInvitePage");
    }

    private static Outcome outcome(final String raw, final String call) {
        try {
            final JSONObject result = new JSONObject(raw);
            final GlueError error = GlueError.of(result);
            if (error != null) {
                return new Outcome(null, error);
            }
            return new Outcome(of(result.getJSONObject("value")), null);
        } catch (final JSONException e) {
            BisatLog.w("chat_address_bad", "call", call);
            return new Outcome(null, new GlueError("badResult", "bad " + call + " result"));
        }
    }

    public static Outcome resolved(final ResultHandler.Result result) {
        if (!result.ok()) {
            return new Outcome(null, result.error());
        }
        try {
            return new Outcome(of(new JSONObject(result.value())), null);
        } catch (final JSONException e) {
            BisatLog.w("new_chat_resolve_bad");
            return new Outcome(null, new GlueError("badResult", "bad ResolveAddress result"));
        }
    }

    private static ChatAddress of(final JSONObject value) throws JSONException {
        final JSONArray omemo = value.optJSONArray("omemo");
        final List<OmemoKey> keys = new ArrayList<>();
        for (int i = 0; omemo != null && i < omemo.length(); i++) {
            final JSONObject key = omemo.getJSONObject(i);
            keys.add(new OmemoKey(key.optLong("device"), key.getString("fingerprint")));
        }
        final JSONObject room = value.optJSONObject("room");
        return new ChatAddress(
                value.getString("kind"),
                value.optString("address"),
                value.optString("action"),
                value.optString("body"),
                value.optString("password"),
                value.optString("preauth"),
                value.optString("name"),
                keys,
                room == null
                        ? null
                        : new Room(
                                room.optBoolean("exists"),
                                room.optBoolean("passwordProtected"),
                                room.optString("name"),
                                room.optString("description"),
                                room.optString("subject"),
                                room.optInt("occupants", -1)));
    }
}
