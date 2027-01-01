package com.siproxygo.entities;

import android.content.ContentValues;
import android.database.Cursor;
import com.siproxygo.xmpp.Jid;

public class RoomInvite extends AbstractEntity {

    public static final String TABLENAME = "invites";
    public static final String KIND = "kind";
    public static final String ACCOUNT = "account";
    public static final String ROOM = "room";
    public static final String INVITER = "inviter";
    public static final String REASON = "reason";
    public static final String PASSWORD = "password";
    public static final String DIRECT = "direct";
    public static final String RECEIVED = "received";
    public static final String STATE = "state";
    public static final String CHANGED = "changed";

    public static final String STATE_OPEN = "open";
    public static final String STATE_JOINED = "joined";
    public static final String STATE_REJECTED = "rejected";
    public static final String STATE_BLOCKED = "blocked";

    public static final String KIND_ROOM = "room";
    public static final String KIND_CONTACT = "contact";

    private String kind = KIND_ROOM;
    private String account;
    private Jid room;
    private Jid inviter;
    private String reason;
    private String password;
    private boolean direct;
    private long received;
    private String state;
    private long changed;

    public RoomInvite(
            final String account,
            final Jid room,
            final Jid inviter,
            final String reason,
            final String password,
            final boolean direct) {
        this.uuid = java.util.UUID.randomUUID().toString();
        this.account = account;
        this.room = room;
        this.inviter = inviter;
        this.reason = reason;
        this.password = password;
        this.direct = direct;
        this.received = System.currentTimeMillis();
        this.state = STATE_OPEN;
        this.changed = this.received;
    }

    private RoomInvite() {}

    public static RoomInvite contact(final String account, final Jid from, final String reason) {
        final RoomInvite invite = new RoomInvite(account, null, from, reason, null, false);
        invite.kind = KIND_CONTACT;
        return invite;
    }

    @Override
    public ContentValues getContentValues() {
        final ContentValues values = new ContentValues();
        values.put(UUID, uuid);
        values.put(KIND, kind);
        values.put(ACCOUNT, account);
        values.put(ROOM, room == null ? null : room.toString());
        values.put(INVITER, inviter.toString());
        values.put(REASON, reason);
        values.put(PASSWORD, password);
        values.put(DIRECT, direct ? 1 : 0);
        values.put(RECEIVED, received);
        values.put(STATE, state);
        values.put(CHANGED, changed);
        return values;
    }

    public static RoomInvite fromCursor(final Cursor cursor) {
        final RoomInvite invite = new RoomInvite();
        invite.uuid = cursor.getString(cursor.getColumnIndexOrThrow(UUID));
        invite.kind = cursor.getString(cursor.getColumnIndexOrThrow(KIND));
        invite.account = cursor.getString(cursor.getColumnIndexOrThrow(ACCOUNT));
        final String room = cursor.getString(cursor.getColumnIndexOrThrow(ROOM));
        invite.room = room == null ? null : Jid.of(room);
        invite.inviter = Jid.of(cursor.getString(cursor.getColumnIndexOrThrow(INVITER)));
        invite.reason = cursor.getString(cursor.getColumnIndexOrThrow(REASON));
        invite.password = cursor.getString(cursor.getColumnIndexOrThrow(PASSWORD));
        invite.direct = cursor.getInt(cursor.getColumnIndexOrThrow(DIRECT)) != 0;
        invite.received = cursor.getLong(cursor.getColumnIndexOrThrow(RECEIVED));
        invite.state = cursor.getString(cursor.getColumnIndexOrThrow(STATE));
        invite.changed = cursor.getLong(cursor.getColumnIndexOrThrow(CHANGED));
        return invite;
    }

    public void received(
            final Jid inviter, final String reason, final String password, final boolean direct) {
        this.inviter = inviter;
        this.direct = direct;
        this.reason = reason;
        this.password = password;
        this.received = System.currentTimeMillis();
        this.changed = this.received;
    }

    public void setState(final String state) {
        this.state = state;
        this.changed = System.currentTimeMillis();
    }

    public String getKind() {
        return kind;
    }

    public String getAccount() {
        return account;
    }

    public Jid getRoom() {
        return room;
    }

    public Jid getInviter() {
        return inviter;
    }

    public String getReason() {
        return reason;
    }

    public String getPassword() {
        return password;
    }

    public boolean isDirect() {
        return direct;
    }

    public long getReceived() {
        return received;
    }

    public String getState() {
        return state;
    }

    public long getChanged() {
        return changed;
    }
}
