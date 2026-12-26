package com.siproxygo.ui.util;

import android.app.Activity;
import androidx.databinding.DataBindingUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.siproxygo.AppSettings;
import com.siproxygo.R;
import com.siproxygo.databinding.DialogPresenceBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.PresenceTemplate;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.adapter.PresenceTemplateAdapter;
import com.siproxygo.android.xmpp.model.stanza.Presence;
import java.util.List;

public final class ChangePresenceDialog {

    public interface OnConfirmed {
        void onConfirmed(PresenceTemplate template);
    }

    private ChangePresenceDialog() {}

    public static void show(
            final Activity activity,
            final XmppConnectionService xmppConnectionService,
            final Account account,
            final OnConfirmed onConfirmed) {
        final boolean manualStatus = new AppSettings(activity).isUserManagedAvailability();
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity);
        final DialogPresenceBinding binding =
                DataBindingUtil.inflate(
                        activity.getLayoutInflater(), R.layout.dialog_presence, null, false);
        final String current = account.getPresenceStatusMessage();
        if (current != null && !current.trim().isEmpty()) {
            binding.statusMessage.append(current);
        }
        setAvailabilityRadioButton(account.getPresenceStatus(), binding);
        binding.show.setVisibility(manualStatus ? android.view.View.VISIBLE : android.view.View.GONE);
        final List<PresenceTemplate> templates = xmppConnectionService.getPresenceTemplates(account);
        final PresenceTemplateAdapter adapter =
                new PresenceTemplateAdapter(activity, R.layout.item_autocomplete, templates);
        binding.statusMessage.setAdapter(adapter);
        binding.statusMessage.setOnItemClickListener(
                (parent, view, position, id) -> {
                    final PresenceTemplate template = (PresenceTemplate) parent.getItemAtPosition(position);
                    setAvailabilityRadioButton(template.getStatus(), binding);
                });
        builder.setTitle(R.string.edit_status_message_title);
        builder.setView(binding.getRoot());
        builder.setNegativeButton(R.string.cancel, null);
        builder.setPositiveButton(
                R.string.confirm,
                (dialog, which) -> {
                    final PresenceTemplate template =
                            new PresenceTemplate(
                                    getAvailabilityRadioButton(binding),
                                    binding.statusMessage.getText().toString().trim());
                    onConfirmed.onConfirmed(template);
                });
        builder.create().show();
    }

    private static void setAvailabilityRadioButton(
            final Presence.Availability status, final DialogPresenceBinding binding) {
        if (status == null) {
            binding.online.setChecked(true);
            return;
        }
        switch (status) {
            case DND:
                binding.dnd.setChecked(true);
                break;
            case XA:
                binding.xa.setChecked(true);
                break;
            case AWAY:
                binding.away.setChecked(true);
                break;
            case CHAT:
                binding.chat.setChecked(true);
                break;
            default:
                binding.online.setChecked(true);
        }
    }

    private static Presence.Availability getAvailabilityRadioButton(final DialogPresenceBinding binding) {
        if (binding.dnd.isChecked()) {
            return Presence.Availability.DND;
        } else if (binding.xa.isChecked()) {
            return Presence.Availability.XA;
        } else if (binding.away.isChecked()) {
            return Presence.Availability.AWAY;
        } else if (binding.chat.isChecked()) {
            return Presence.Availability.CHAT;
        } else {
            return Presence.Availability.ONLINE;
        }
    }
}
