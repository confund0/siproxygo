package com.siproxygo.ui.util;

import android.app.Activity;
import android.widget.Toast;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.manager.MessageArchiveManager;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONException;
import org.json.JSONObject;

public final class ArchivePrefsDialog {

    private ArchivePrefsDialog() {}

    public static <A extends Activity & LifecycleOwner> void show(
            final A activity, final Account account) {
        final Toast fetchingToast =
                Toast.makeText(activity, R.string.fetching_mam_prefs, Toast.LENGTH_LONG);
        fetchingToast.show();
        final var future =
                account.getXmppConnection()
                        .getManager(MessageArchiveManager.class)
                        .getArchivingPreference();
        Futures.addCallback(
                future,
                new FutureCallback<JSONObject>() {
                    @Override
                    public void onSuccess(final JSONObject current) {
                        fetchingToast.cancel();
                        showPrefsDialog(activity, account, current);
                    }

                    @Override
                    public void onFailure(final Throwable t) {
                        android.util.Log.d(Config.LOGTAG, "error fetching mam preferences", t);
                        fetchingToast.cancel();
                        Toast.makeText(
                                        activity,
                                        R.string.unable_to_fetch_mam_prefs,
                                        Toast.LENGTH_LONG)
                                .show();
                    }
                },
                ContextCompat.getMainExecutor(activity));
    }

    private static <A extends Activity & LifecycleOwner> void showPrefsDialog(
            final A activity, final Account account, final JSONObject current) {
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity);
        builder.setTitle(R.string.server_side_mam_prefs);
        final List<String> defaults = Arrays.asList("never", "roster", "always");
        final AtomicInteger choice =
                new AtomicInteger(Math.max(0, defaults.indexOf(current.optString("default"))));
        builder.setSingleChoiceItems(
                R.array.mam_prefs, choice.get(), (dialog, which) -> choice.set(which));
        builder.setNegativeButton(R.string.cancel, null);
        builder.setPositiveButton(
                R.string.ok,
                (dialog, which) -> {
                    try {
                        current.put("default", defaults.get(choice.get()));
                    } catch (final JSONException e) {
                        throw new AssertionError(e);
                    }
                    account.getXmppConnection()
                            .getManager(MessageArchiveManager.class)
                            .setArchivingPreference(current);
                });
        if (activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
            builder.create().show();
        }
    }
}
