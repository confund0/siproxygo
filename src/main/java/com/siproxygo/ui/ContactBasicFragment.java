package com.siproxygo.ui;

import android.os.Bundle;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.RelativeSizeSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import com.google.common.base.Joiner;
import com.google.common.base.Strings;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;
import com.siproxygo.R;
import com.siproxygo.databinding.FragmentContactBasicBinding;
import com.siproxygo.entities.Contact;
import com.siproxygo.services.QuickConversationsService;
import com.siproxygo.ui.adapter.UserAdapter;
import com.siproxygo.ui.util.AvatarWorkerTask;
import com.siproxygo.utils.Emoticons;
import com.siproxygo.utils.IrregularUnicodeDetector;
import com.siproxygo.android.xmpp.model.stanza.Presence;
import java.util.Collection;

public class ContactBasicFragment extends Fragment {

    private FragmentContactBasicBinding binding;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding =
                DataBindingUtil.inflate(
                        inflater, R.layout.fragment_contact_basic, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull final View view, @Nullable final Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        final ContactDetailsActivity activity = getDetailsActivity();
        if (activity == null) {
            return;
        }
        refresh(activity.getContact());
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    private ContactDetailsActivity getDetailsActivity() {
        return getActivity() instanceof ContactDetailsActivity activity ? activity : null;
    }

    void refresh(final Contact contact) {
        final ContactDetailsActivity activity = getDetailsActivity();
        if (binding == null || contact == null || activity == null) {
            return;
        }
        binding.detailsContactName.setText(contact.getDisplayName());
        final String nick = contact.getPresenceName();
        if (Strings.isNullOrEmpty(nick)) {
            binding.detailsContactNick.setVisibility(View.GONE);
        } else {
            binding.detailsContactNick.setVisibility(View.VISIBLE);
            binding.detailsContactNick.setText(nick);
        }
        if (contact.showInRoster()) {
            binding.detailsSendPresence.setVisibility(View.VISIBLE);
            binding.detailsReceivePresence.setVisibility(View.VISIBLE);
            binding.addContactButton.setVisibility(View.GONE);
            binding.detailsSendPresence.setOnCheckedChangeListener(null);
            binding.detailsReceivePresence.setOnCheckedChangeListener(null);

            Collection<String> statusMessages =
                    ImmutableSet.copyOf(
                            Collections2.filter(
                                    Lists.transform(contact.getPresences(), Presence::getStatus),
                                    s -> !Strings.isNullOrEmpty(s)));
            if (statusMessages.isEmpty()) {
                binding.statusMessage.setVisibility(View.GONE);
            } else if (statusMessages.size() == 1) {
                final String message = Iterables.getOnlyElement(statusMessages);
                binding.statusMessage.setVisibility(View.VISIBLE);
                final Spannable span = new SpannableString(message);
                if (Emoticons.isOnlyEmoji(message)) {
                    span.setSpan(
                            new RelativeSizeSpan(2.0f),
                            0,
                            message.length(),
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                binding.statusMessage.setText(span);
            } else {
                binding.statusMessage.setText(Joiner.on('\n').join(statusMessages));
            }

            if (contact.getOption(Contact.Options.FROM)) {
                binding.detailsSendPresence.setText(R.string.send_presence_updates);
                binding.detailsSendPresence.setChecked(true);
            } else if (contact.getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST)) {
                binding.detailsSendPresence.setChecked(false);
                binding.detailsSendPresence.setText(R.string.send_presence_updates);
            } else {
                binding.detailsSendPresence.setText(R.string.preemptively_grant);
                binding.detailsSendPresence.setChecked(
                        contact.getOption(Contact.Options.PREEMPTIVE_GRANT));
            }
            if (contact.getOption(Contact.Options.TO)) {
                binding.detailsReceivePresence.setText(R.string.receive_presence_updates);
                binding.detailsReceivePresence.setChecked(true);
            } else {
                binding.detailsReceivePresence.setText(R.string.ask_for_presence_updates);
                binding.detailsReceivePresence.setChecked(
                        contact.getOption(Contact.Options.ASKING));
            }
            if (contact.getAccount().isOnlineAndConnected()) {
                binding.detailsReceivePresence.setEnabled(true);
                binding.detailsSendPresence.setEnabled(true);
            } else {
                binding.detailsReceivePresence.setEnabled(false);
                binding.detailsSendPresence.setEnabled(false);
            }
            binding.detailsSendPresence.setOnCheckedChangeListener(
                    activity.getSendPresenceListener());
            binding.detailsReceivePresence.setOnCheckedChangeListener(
                    activity.getReceivePresenceListener());
        } else {
            binding.addContactButton.setVisibility(View.VISIBLE);
            binding.detailsSendPresence.setVisibility(View.GONE);
            binding.detailsReceivePresence.setVisibility(View.GONE);
            binding.statusMessage.setVisibility(View.GONE);
        }
        binding.addContactButton.setOnClickListener(
                v -> activity.showAddToRosterDialog(activity.getContact()));
        binding.detailsContactXmppAddress.setText(
                IrregularUnicodeDetector.style(activity, contact.getAddress()));
        binding.detailsContactXmppAddress.setOnClickListener(
                v -> activity.copyAddress(contact.getAddress().asBareJid().toString()));
        final String account = contact.getAccount().getJid().asBareJid().toString();
        binding.detailsAccount.setOnClickListener(activity::onDetailsAccountClicked);
        binding.detailsAccount.setText(getString(R.string.using_account, account));
        AvatarWorkerTask.loadAvatar(
                contact, binding.detailsAvatar, R.dimen.contact_header_avatar_size);
        binding.detailsAvatar.setOnClickListener(activity::onAvatarClicked);
        if (QuickConversationsService.isContactListIntegration(activity)) {
            if (contact.getSystemAccount() == null) {
                binding.addAddressBook.setText(R.string.save_to_contact);
            } else {
                binding.addAddressBook.setText(R.string.show_in_contacts);
            }
            binding.addAddressBook.setVisibility(View.VISIBLE);
            binding.addAddressBook.setOnClickListener(activity::onAddToAddressBookClick);
        } else {
            binding.addAddressBook.setVisibility(View.GONE);
        }

        final var tagList = contact.getTags();
        if (Contact.isNoteworthy(tagList) || activity.isShowDynamicTags()) {
            UserAdapter.setHats(binding.tags, tagList);
        } else {
            binding.tags.setVisibility(View.GONE);
        }
    }
}
