package com.siproxygo.ui.widget;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import androidx.annotation.NonNull;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.ui.XmppActivity;
import com.siproxygo.ui.util.AvatarWorkerTask;
import com.siproxygo.xmpp.XmppConnection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

public class AccountPickerDialog {

    private final XmppActivity xmppActivity;
    private final Function<XmppConnection, Boolean> criteria;
    private final List<Account> explicitAccounts;

    private AccountPickerDialog(
            final XmppActivity xmppActivity, final Function<XmppConnection, Boolean> criteria) {
        this(xmppActivity, criteria, null);
    }

    private AccountPickerDialog(
            final XmppActivity xmppActivity,
            final Function<XmppConnection, Boolean> criteria,
            final List<Account> explicitAccounts) {
        this.xmppActivity = xmppActivity;
        this.criteria = criteria;
        this.explicitAccounts = explicitAccounts;
    }

    private List<Account> getFilteredAccounts() {
        final List<Account> unfiltered;
        if (this.explicitAccounts != null) {
            unfiltered = this.explicitAccounts;
        } else {
            final var service = this.xmppActivity.xmppConnectionService;
            if (service == null) {
                return Collections.emptyList();
            }
            unfiltered = service.getAccounts();
        }
        final var enabled =
                Collections2.filter(unfiltered, a -> Objects.requireNonNull(a).isEnabled());
        return ImmutableList.copyOf(
                Collections2.filter(
                        enabled,
                        a -> {
                            final var c = a != null ? a.getXmppConnection() : null;
                            return c != null && criteria.apply(c);
                        }));
    }

    public boolean hasAnyAccounts() {
        return !this.getFilteredAccounts().isEmpty();
    }

    public void pick(final Consumer<Account> picked) {
        final var accounts = getFilteredAccounts();
        if (accounts.isEmpty()) {
            return;
        }
        if (accounts.size() == 1) {
            picked.accept(Iterables.getOnlyElement(accounts));
            return;
        }
        new MaterialAlertDialogBuilder(xmppActivity)
                .setTitle(R.string.choose_account)
                .setAdapter(
                        new RowAdapter(accounts),
                        (dialog, which) -> picked.accept(accounts.get(which)))
                .setNegativeButton(R.string.cancel, null)
                .create()
                .show();
    }

    private class RowAdapter extends ArrayAdapter<Account> {

        RowAdapter(final List<Account> accounts) {
            super(xmppActivity, 0, accounts);
        }

        @NonNull
        @Override
        public View getView(final int position, final View view, @NonNull final ViewGroup parent) {
            final View row =
                    view != null
                            ? view
                            : LayoutInflater.from(parent.getContext())
                                    .inflate(R.layout.item_account_pick, parent, false);
            final Account account = Objects.requireNonNull(getItem(position));
            final TextView jid = row.findViewById(R.id.account_jid);
            jid.setText(account.getJid().asBareJid().toString());
            AvatarWorkerTask.loadAvatar(
                    account, row.findViewById(R.id.account_image), R.dimen.avatar);
            return row;
        }
    }

    public static class Enabled extends AccountPickerDialog {
        public Enabled(final XmppActivity xmppActivity) {
            super(xmppActivity, xmppConnection -> true);
        }

        public Enabled(final XmppActivity xmppActivity, final List<Account> accounts) {
            super(xmppActivity, xmppConnection -> true, accounts);
        }
    }
}
