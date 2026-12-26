package com.siproxygo.ui.util;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.siproxygo.R;

public final class LanPermissionDialog {

    private LanPermissionDialog() {}

    public static void show(final Activity activity) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.missing_local_network_permission)
                .setMessage(activity.getString(R.string.no_lan_permission, activity.getString(R.string.app_name)))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(
                        R.string.open_settings,
                        (dialogInterface, i) -> {
                            final var intent =
                                    new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                            intent.setData(Uri.fromParts("package", activity.getPackageName(), null));
                            activity.startActivity(intent);
                        })
                .create()
                .show();
    }
}
