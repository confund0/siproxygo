package com.siproxygo.xmpp.manager;

import android.content.Context;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;
import com.siproxygo.bisat.GoGlue;
import com.siproxygo.xmpp.XmppConnection;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Function;

public abstract class AbstractManager extends XmppConnection.Delegate {

    protected static final ScheduledExecutorService FUTURE_TIMEOUT_EXECUTOR =
            Executors.newSingleThreadScheduledExecutor();

    protected AbstractManager(final Context context, final XmppConnection connection) {
        super(context.getApplicationContext(), connection);
    }

    protected ListenableFuture<Void> callForVoid(
            final String op, final Function<GoGlue, String> call) {
        final var future = SettableFuture.<Void>create();
        connection.call(
                op,
                call,
                result -> {
                    if (result.ok()) {
                        future.set(null);
                        return;
                    }
                    future.setException(new IllegalStateException(result.error().shortText()));
                });
        return future;
    }
}
