package com.siproxygo.bisat;

import com.siproxygo.entities.Account;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;

public final class ResultHandler {

    public static final GlueError NOT_CONNECTED = new GlueError("notConnected", "not connected");

    public static final GlueError STOPPED = new GlueError("stopped", "stopped");

    static final GlueError CANCELED = new GlueError("canceled", "canceled");

    static boolean noSession(final GlueError error) {
        return error != null
                && (NOT_CONNECTED.code().equals(error.code())
                        || STOPPED.code().equals(error.code()));
    }

    public static final GlueError ENCRYPTION_UNSUPPORTED =
            new GlueError("encryptionUnsupported", "no send for it");

    public record Result(String op, GlueError error, String value) {
        public Result(final String op, final GlueError error) {
            this(op, error, "");
        }

        public boolean ok() {
            return error == null;
        }
    }

    private final Account account;
    private final Map<String, Open> pending = new HashMap<>();

    private record Open(String op, Consumer<Result> onResult) {}

    public ResultHandler(final Account account) {
        this.account = account;
    }

    void expect(final String id, final String op, final Consumer<Result> onResult) {
        pending.put(id, new Open(op, onResult));
    }

    public void handle(final String kind, final String json) {
        final JSONObject event;
        try {
            event = new JSONObject(json);
        } catch (final JSONException e) {
            BisatLog.w("glue_event_bad", "kind", kind, "account", jid());
            return;
        }
        final String id = event.optString("id");
        final var result =
                new Result(
                        event.optString("op"), GlueError.of(event), event.optString("value"));
        final var open = pending.remove(id);
        BisatLog.d(
                "glue_event",
                "kind",
                kind,
                "account",
                jid(),
                "op",
                result.op(),
                "id",
                id,
                "error",
                result.error(),
                "waited",
                open != null);
        if (open != null) {
            open.onResult().accept(result);
        }
    }

    void stopped() {
        final var open = new ArrayList<>(pending.values());
        pending.clear();
        for (final var call : open) {
            BisatLog.d("glue_call_dropped", "account", jid(), "op", call.op());
            call.onResult().accept(new Result(call.op(), STOPPED));
        }
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
