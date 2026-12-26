package com.siproxygo.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.DialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.siproxygo.R;
import com.siproxygo.databinding.DialogCreatePublicChannelBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.adapter.KnownHostsAdapter;
import com.siproxygo.ui.interfaces.OnBackendConnected;
import com.siproxygo.ui.util.DelayedHintHelper;
import com.siproxygo.ui.widget.AccountChoice;
import com.siproxygo.utils.CryptoHelper;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class CreatePublicChannelDialog extends DialogFragment implements OnBackendConnected {

    private static final char[] FORBIDDEN =
            new char[] {'\u0022', '&', '\'', '/', ':', '<', '>', '@'};

    private static final String ACCOUNTS_LIST_KEY = "activated_accounts_list";
    private static final String SERVICE_KEY = "service";
    private static final String NAME_KEY = "name";
    private CreatePublicChannelDialogListener mListener;
    private KnownHostsAdapter knownHostsAdapter;
    private AccountChoice account;
    private boolean jidWasModified = false;
    private boolean nameEntered = false;
    private boolean skipTetxWatcher = false;

    public static CreatePublicChannelDialog newInstance(final List<String> accounts) {
        CreatePublicChannelDialog dialog = new CreatePublicChannelDialog();
        Bundle bundle = new Bundle();
        bundle.putStringArrayList(ACCOUNTS_LIST_KEY, (ArrayList<String>) accounts);
        dialog.setArguments(bundle);
        return dialog;
    }

    public static CreatePublicChannelDialog newInstance(
            final String account, final String service, final String name) {
        final CreatePublicChannelDialog dialog = newInstance(new ArrayList<>(List.of(account)));
        dialog.requireArguments().putString(SERVICE_KEY, service);
        dialog.requireArguments().putString(NAME_KEY, name);
        return dialog;
    }

    @Override
    public void onActivityCreated(Bundle savedInstanceState) {
        super.onActivityCreated(savedInstanceState);
        setRetainInstance(true);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        jidWasModified =
                savedInstanceState != null
                        && savedInstanceState.getBoolean("jid_was_modified", false);
        nameEntered =
                savedInstanceState != null && savedInstanceState.getBoolean("name_entered", false);
        final MaterialAlertDialogBuilder builder =
                new MaterialAlertDialogBuilder(requireActivity());
        builder.setTitle(R.string.create_public_channel);
        final DialogCreatePublicChannelBinding binding =
                DataBindingUtil.inflate(
                        getActivity().getLayoutInflater(),
                        R.layout.dialog_create_public_channel,
                        null,
                        false);
        if (savedInstanceState == null) {
            binding.groupChatName.setText(getArguments().getString(NAME_KEY));
        }
        final XmppActivity activity = (XmppActivity) requireActivity();
        final List<Account> accounts =
                AccountChoice.accounts(
                        activity, getArguments().getStringArrayList(ACCOUNTS_LIST_KEY));
        this.account = AccountChoice.bind(activity, binding.accountChoice, accounts, null);
        final boolean hasAccount = accounts.isEmpty() || this.account.get() != null;
        binding.groupChatName.setEnabled(hasAccount);
        binding.jid.setEnabled(hasAccount);
        this.account.setOnChanged(
                picked -> {
                    updateJidSuggestion(binding);
                    if (!binding.groupChatName.isEnabled()) {
                        binding.groupChatName.setEnabled(true);
                        binding.jid.setEnabled(true);
                        updateInputs(binding, true);
                        final AlertDialog d = (AlertDialog) getDialog();
                        if (d != null) {
                            d.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(true);
                        }
                    }
                });
        binding.jid.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            CharSequence s, int start, int count, int after) {}

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {}

                    @Override
                    public void afterTextChanged(Editable s) {
                        if (skipTetxWatcher) {
                            return;
                        }
                        if (jidWasModified) {
                            jidWasModified = !TextUtils.isEmpty(s);
                        } else {
                            jidWasModified = !s.toString().equals(getJidSuggestion(binding));
                        }
                    }
                });
        updateInputs(binding, false);
        builder.setView(binding.getRoot());
        builder.setPositiveButton(nameEntered ? R.string.create : R.string.next, null);
        builder.setNegativeButton(nameEntered ? R.string.back : R.string.cancel, null);
        DelayedHintHelper.setHint(R.string.channel_bare_jid_example, binding.jid);
        this.knownHostsAdapter = new KnownHostsAdapter(getActivity(), R.layout.item_autocomplete);
        binding.jid.setAdapter(knownHostsAdapter);
        final AlertDialog dialog = builder.create();
        binding.groupChatName.setOnEditorActionListener((v, actionId, event) -> {
            submit(dialog, binding);
            return true;
        });
        dialog.setOnShowListener(dialogInterface -> {
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE)
                    .setOnClickListener(v -> goBack(dialog, binding));
            dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                    .setOnClickListener(v -> submit(dialog, binding));
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(hasAccount);
        });
        return dialog;
    }

    private void updateJidSuggestion(final DialogCreatePublicChannelBinding binding) {
        if (jidWasModified) {
            return;
        }
        String jid = getJidSuggestion(binding);
        skipTetxWatcher = true;
        binding.jid.setText(jid);
        skipTetxWatcher = false;
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
        outState.putBoolean("jid_was_modified", jidWasModified);
        outState.putBoolean("name_entered", nameEntered);
        super.onSaveInstanceState(outState);
    }

    private String getJidSuggestion(final DialogCreatePublicChannelBinding binding) {
        final Account account = this.account.get();
        final XmppConnection connection = account == null ? null : account.getXmppConnection();
        if (connection == null) {
            return "";
        }
        final Editable nameText = binding.groupChatName.getText();
        final String name = nameText == null ? "" : nameText.toString().trim();
        final String service = requireArguments().getString(SERVICE_KEY);
        final var domain =
                service == null
                        ? connection.getManager(MultiUserChatManager.class).getService()
                        : Jid.of(service);
        if (domain == null) {
            return "";
        }
        final String localpart = clean(name);
        if (TextUtils.isEmpty(localpart)) {
            return "";
        } else {
            try {
                return Jid.of(localpart, domain, null).toString();
            } catch (IllegalArgumentException e) {
                return Jid.of(CryptoHelper.pronounceable(), domain, null).toString();
            }
        }
    }

    private static String clean(String name) {
        for (char c : FORBIDDEN) {
            name = name.replace(String.valueOf(c), "");
        }
        return name.replaceAll("\\s+", "-");
    }

    private void goBack(AlertDialog dialog, DialogCreatePublicChannelBinding binding) {
        if (nameEntered) {
            nameEntered = false;
            updateInputs(binding, true);
            updateButtons(dialog);
        } else {
            dialog.dismiss();
        }
    }

    private void submit(AlertDialog dialog, DialogCreatePublicChannelBinding binding) {
        final Context context = binding.getRoot().getContext();
        final Editable nameText = binding.groupChatName.getText();
        final String name = nameText == null ? "" : nameText.toString().trim();
        final Editable addressText = binding.jid.getText();
        final String address = addressText == null ? "" : addressText.toString().trim();
        if (nameEntered) {
            binding.nameLayout.setError(null);
            if (address.isEmpty()) {
                binding.xmppAddressLayout.setError(
                        context.getText(R.string.please_enter_xmpp_address));
            } else {
                final Jid jid;
                try {
                    jid = Jid.ofUserInput(address);
                } catch (final IllegalArgumentException e) {
                    binding.xmppAddressLayout.setError(context.getText(R.string.invalid_jid));
                    return;
                }
                final Account account = this.account.get();
                if (account == null) {
                    return;
                }
                final XmppConnectionService service =
                        ((XmppActivity) context).xmppConnectionService;
                if (service != null && service.findFirstMuc(jid) != null) {
                    binding.xmppAddressLayout.setError(
                            context.getString(R.string.channel_already_exists));
                    return;
                }
                mListener.onCreatePublicChannel(account, name, jid);
                dialog.dismiss();
            }
        } else {
            binding.xmppAddressLayout.setError(null);
            if (name.isEmpty()) {
                binding.nameLayout.setError(context.getText(R.string.please_enter_name));
            } else if (StartConversationActivity.isValidJid(name)) {
                binding.nameLayout.setError(context.getText(R.string.this_is_an_xmpp_address));
            } else {
                binding.nameLayout.setError(null);
                nameEntered = true;
                updateInputs(binding, true);
                updateButtons(dialog);
                binding.jid.setText("");
                binding.jid.append(getJidSuggestion(binding));
            }
        }
    }

    private void updateInputs(
            final DialogCreatePublicChannelBinding binding, final boolean requestFocus) {
        binding.xmppAddressLayout.setVisibility(nameEntered ? View.VISIBLE : View.GONE);
        binding.nameLayout.setVisibility(nameEntered ? View.GONE : View.VISIBLE);
        if (!requestFocus) {
            return;
        }
        if (nameEntered) {
            binding.xmppAddressLayout.requestFocus();
        } else {
            binding.nameLayout.requestFocus();
        }
    }

    private void updateButtons(AlertDialog dialog) {
        final Button positive = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        final Button negative = dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
        positive.setText(nameEntered ? R.string.create : R.string.next);
        negative.setText(nameEntered ? R.string.back : R.string.cancel);
    }

    @Override
    public void onBackendConnected() {
        refreshKnownHosts();
    }

    private void refreshKnownHosts() {
        Activity activity = getActivity();
        if (activity instanceof XmppActivity xmppActivity) {
            Collection<String> hosts = xmppActivity.xmppConnectionService.getKnownConferenceHosts();
            this.knownHostsAdapter.refresh(hosts);
        }
    }

    public interface CreatePublicChannelDialogListener {
        void onCreatePublicChannel(Account account, String name, Jid address);
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        try {
            mListener = (CreatePublicChannelDialogListener) context;
        } catch (ClassCastException e) {
            throw new ClassCastException(
                    context + " must implement CreateConferenceDialogListener");
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        final Activity activity = getActivity();
        if (activity instanceof XmppActivity
                && ((XmppActivity) activity).xmppConnectionService != null) {
            refreshKnownHosts();
        }
    }

    @Override
    public void onDestroyView() {
        Dialog dialog = getDialog();
        if (dialog != null && getRetainInstance()) {
            dialog.setDismissMessage(null);
        }
        super.onDestroyView();
    }
}
