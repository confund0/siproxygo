package com.siproxygo.ui.util;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.siproxygo.R;
import com.siproxygo.entities.Conversation;
import com.siproxygo.ui.XmppActivity;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

public final class NotificationsDialog {

    private NotificationsDialog() {}

    public static void show(
            final XmppActivity activity, final Conversation conversation, final Runnable onChanged) {
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity);
        builder.setTitle(R.string.pref_notification_settings);
        String[] choices = {
            activity.getString(R.string.notify_on_all_messages),
            activity.getString(R.string.notify_only_when_highlighted),
            activity.getString(R.string.notify_never)
        };
        final AtomicInteger choice;
        if (Instant.MAX.equals(conversation.getMutedTill())) {
            choice = new AtomicInteger(2);
        } else {
            choice = new AtomicInteger(conversation.alwaysNotify() ? 0 : 1);
        }
        builder.setSingleChoiceItems(choices, choice.get(), (dialog, which) -> choice.set(which));
        builder.setNegativeButton(R.string.cancel, null);
        builder.setPositiveButton(
                R.string.ok,
                (dialog, which) -> {
                    if (choice.get() == 2) {
                        conversation.setMutedTill(Instant.MAX);
                    } else {
                        conversation.setMutedTill(null);
                        conversation.setAlwaysNotify(choice.get() == 0);
                    }
                    activity.xmppConnectionService.updateConversation(conversation);
                    if (onChanged != null) {
                        onChanged.run();
                    }
                });
        builder.create().show();
    }
}
