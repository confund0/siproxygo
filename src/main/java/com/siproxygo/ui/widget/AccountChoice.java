package com.siproxygo.ui.widget;

import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.Nullable;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.ui.XmppActivity;
import com.siproxygo.ui.util.AvatarWorkerTask;
import com.siproxygo.xmpp.Jid;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class AccountChoice {

    private final View row;
    private Account chosen;
    private Consumer<Account> listener;

    private AccountChoice(final View row, final Account chosen) {
        this.row = row;
        this.chosen = chosen;
    }

    public Account get() {
        return chosen;
    }

    public static AccountChoice bind(
            final XmppActivity activity,
            final View row,
            final List<Account> accounts,
            @Nullable final Account initial) {
        final Account first = accounts.isEmpty() ? null : accounts.get(0);
        final Account start =
                initial != null && accounts.contains(initial)
                        ? initial
                        : accounts.size() <= 1 ? first : null;
        final AccountChoice choice = new AccountChoice(row, start);
        if (accounts.size() <= 1) {
            row.setVisibility(View.GONE);
            return choice;
        }
        row.setVisibility(View.VISIBLE);
        choice.render();
        row.setOnClickListener(
                v ->
                        new AccountPickerDialog.Enabled(activity, accounts)
                                .pick(
                                        picked -> {
                                            choice.chosen = picked;
                                            choice.render();
                                            if (choice.listener != null) {
                                                choice.listener.accept(picked);
                                            }
                                        }));
        return choice;
    }

    public static List<Account> accounts(final XmppActivity activity, final List<String> jids) {
        final var service = activity.xmppConnectionService;
        if (service == null) {
            return List.of();
        }
        final var accounts = new ArrayList<Account>();
        for (final String jid : jids) {
            try {
                final Account account = service.findAccountByJid(Jid.of(jid));
                if (account != null) {
                    accounts.add(account);
                }
            } catch (final IllegalArgumentException e) {
            }
        }
        return accounts;
    }

    public void setOnChanged(final Consumer<Account> listener) {
        this.listener = listener;
    }

    public void showFixed() {
        row.setVisibility(View.VISIBLE);
        row.setClickable(false);
        row.setFocusable(false);
        row.findViewById(R.id.account_chevron).setVisibility(View.GONE);
        render();
    }

    private void render() {
        final Account account = this.chosen;
        final TextView jid = row.findViewById(R.id.account_jid);
        final ImageView image = row.findViewById(R.id.account_image);
        if (account == null) {
            jid.setText(R.string.choose_from);
            image.setImageResource(R.mipmap.new_launcher);
            return;
        }
        jid.setText(account.getJid().asBareJid().toString());
        AvatarWorkerTask.loadAvatar(account, image, R.dimen.avatar);
    }
}
