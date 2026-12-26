package com.siproxygo.xmpp.manager;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;
import com.siproxygo.bisat.GoGlue;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.XmppConnection;
import org.json.JSONException;
import org.json.JSONObject;

public class ServerInfoManager extends AbstractManager {

    public ServerInfoManager(
            final XmppConnectionService service, final XmppConnection connection) {
        super(service.getApplicationContext(), connection);
    }

    public ListenableFuture<JSONObject> serverInfo() {
        final var future = SettableFuture.<JSONObject>create();
        final String domain = getAccount().getJid().getDomain().toString();
        connection.call(
                "DiscoInfo",
                glue -> glue.discoInfo(domain, ""),
                result -> {
                    if (!result.ok()) {
                        future.setException(new IllegalStateException(result.error().shortText()));
                        return;
                    }
                    try {
                        future.set(new JSONObject(result.value()));
                    } catch (final JSONException e) {
                        future.setException(e);
                    }
                });
        return future;
    }

    public ListenableFuture<JSONObject> softwareVersion() {
        final var future = SettableFuture.<JSONObject>create();
        final String domain = getAccount().getJid().getDomain().toString();
        connection.call(
                "SoftwareVersion",
                glue -> glue.softwareVersion(domain),
                result -> {
                    if (!result.ok()) {
                        future.setException(new IllegalStateException(result.error().shortText()));
                        return;
                    }
                    try {
                        future.set(new JSONObject(result.value()));
                    } catch (final JSONException e) {
                        future.setException(e);
                    }
                });
        return future;
    }

    public ListenableFuture<JSONObject> uploadService() {
        final var future = SettableFuture.<JSONObject>create();
        connection.call(
                "UploadService",
                GoGlue::uploadService,
                result -> {
                    if (!result.ok()) {
                        future.setException(new IllegalStateException(result.error().shortText()));
                        return;
                    }
                    try {
                        future.set(new JSONObject(result.value()));
                    } catch (final JSONException e) {
                        future.setException(e);
                    }
                });
        return future;
    }
}
