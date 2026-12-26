package com.siproxygo.xmpp.manager;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.SettableFuture;
import com.siproxygo.bisat.GoGlue;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.XmppConnection;
import org.json.JSONException;
import org.json.JSONObject;

public class MessageArchiveManager extends AbstractManager {

    public MessageArchiveManager(
            final XmppConnectionService service, final XmppConnection connection) {
        super(service.getApplicationContext(), connection);
    }

    public boolean hasFeature() {
        return true;
    }

    public ListenableFuture<JSONObject> getArchivingPreference() {
        final var future = SettableFuture.<JSONObject>create();
        connection.call(
                "ArchivePrefs",
                GoGlue::archivePrefs,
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

    public ListenableFuture<Void> setArchivingPreference(final JSONObject prefs) {
        final String json = prefs.toString();
        return callForVoid("SetArchivePrefs", glue -> glue.setArchivePrefs(json));
    }
}
