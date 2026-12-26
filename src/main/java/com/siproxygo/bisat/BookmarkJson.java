package com.siproxygo.bisat;

import com.google.common.base.Strings;
import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.android.model.Bookmark;
import com.siproxygo.android.model.ImmutableBookmark;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jspecify.annotations.Nullable;

public final class BookmarkJson {

    private BookmarkJson() {}

    public static String of(final Bookmark bookmark) {
        final var json = new JSONObject();
        try {
            json.put("room", bookmark.getAddress().asBareJid().toString());
            json.put("name", bookmark.getName());
            json.put("nick", bookmark.getNick());
            json.put("password", bookmark.getPassword());
            json.put("autojoin", bookmark.isAutoJoin());
            if (!bookmark.getGroups().isEmpty()) {
                json.put("groups", new JSONArray(bookmark.getGroups()));
            }
            json.put("extensions", bookmark.getExtensions());
        } catch (final JSONException e) {
            throw new IllegalStateException(e);
        }
        return json.toString();
    }

    @Nullable
    public static Bookmark toBookmark(final Account account, final JSONObject json) {
        final var room = Jid.Invalid.getNullForInvalid(Jid.ofOrInvalid(json.optString("room")));
        if (room == null || room.isFullJid()) {
            return null;
        }
        final var builder =
                ImmutableBookmark.builder()
                        .account(account)
                        .address(room)
                        .name(Strings.emptyToNull(json.optString("name")))
                        .nick(Strings.emptyToNull(json.optString("nick")))
                        .password(Strings.emptyToNull(json.optString("password")))
                        .isAutoJoin(json.optBoolean("autojoin"))
                        .extensions(Strings.emptyToNull(json.optString("extensions")));
        final var groups = json.optJSONArray("groups");
        if (groups != null) {
            for (int i = 0; i < groups.length(); i++) {
                builder.addGroups(groups.optString(i));
            }
        }
        return builder.build();
    }
}
