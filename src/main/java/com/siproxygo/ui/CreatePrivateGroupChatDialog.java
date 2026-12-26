package com.siproxygo.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.DialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.siproxygo.R;
import com.siproxygo.databinding.DialogCreateConferenceBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.ui.widget.AccountChoice;
import java.util.ArrayList;
import java.util.List;

public class CreatePrivateGroupChatDialog extends DialogFragment {

    private static final String ACCOUNTS_LIST_KEY = "activated_accounts_list";
    private CreateConferenceDialogListener mListener;

    public static CreatePrivateGroupChatDialog newInstance(List<String> accounts) {
        CreatePrivateGroupChatDialog dialog = new CreatePrivateGroupChatDialog();
        Bundle bundle = new Bundle();
        bundle.putStringArrayList(ACCOUNTS_LIST_KEY, (ArrayList<String>) accounts);
        dialog.setArguments(bundle);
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
        final MaterialAlertDialogBuilder builder =
                new MaterialAlertDialogBuilder(requireActivity());
        builder.setTitle(R.string.create_private_group_chat);
        final DialogCreateConferenceBinding binding =
                DataBindingUtil.inflate(
                        getActivity().getLayoutInflater(),
                        R.layout.dialog_create_conference,
                        null,
                        false);
        final XmppActivity activity = (XmppActivity) requireActivity();
        final List<Account> accounts =
                AccountChoice.accounts(
                        activity, requireArguments().getStringArrayList(ACCOUNTS_LIST_KEY));
        final AccountChoice account =
                AccountChoice.bind(activity, binding.accountChoice, accounts, null);
        builder.setView(binding.getRoot());
        builder.setPositiveButton(R.string.choose_participants, null);
        builder.setNegativeButton(R.string.cancel, null);
        binding.groupChatName.setOnEditorActionListener((v, actionId, event) -> {
            submit(account, binding);
            return true;
        });
        final boolean hasAccount = accounts.isEmpty() || account.get() != null;
        binding.groupChatName.setEnabled(hasAccount);
        final AlertDialog dialog = builder.create();
        dialog.setOnShowListener(
                d -> {
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                            .setOnClickListener(v -> submit(account, binding));
                    updatePositiveButton(dialog, account, binding);
                });
        account.setOnChanged(
                picked -> {
                    if (!binding.groupChatName.isEnabled()) {
                        binding.groupChatName.setEnabled(true);
                        binding.groupChatName.requestFocus();
                    }
                    updatePositiveButton(dialog, account, binding);
                });
        binding.groupChatName.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {}

                    @Override
                    public void afterTextChanged(Editable s) {
                        updatePositiveButton(dialog, account, binding);
                    }
                });
        return dialog;
    }

    private static void updatePositiveButton(
            final AlertDialog dialog,
            final AccountChoice account,
            final DialogCreateConferenceBinding binding) {
        final boolean hasName = !binding.groupChatName.getText().toString().trim().isEmpty();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                .setEnabled(account.get() != null && hasName);
    }

    private void submit(
            final AccountChoice account, final DialogCreateConferenceBinding binding) {
        final Account chosen = account.get();
        final String name = binding.groupChatName.getText().toString().trim();
        if (chosen == null || name.isEmpty()) {
            return;
        }
        mListener.onCreateDialogPositiveClick(chosen, name);
        dismiss();
    }

    public interface CreateConferenceDialogListener {
        void onCreateDialogPositiveClick(Account account, String subject);
    }

    @Override
    public void onAttach(Context context) {
        super.onAttach(context);
        try {
            mListener = (CreateConferenceDialogListener) context;
        } catch (ClassCastException e) {
            throw new ClassCastException(
                    context + " must implement CreateConferenceDialogListener");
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
