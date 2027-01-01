package com.siproxygo.ui;

import android.os.Bundle;
import android.view.Menu;
import android.text.Editable;
import android.widget.Toast;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Blockable;
import com.siproxygo.entities.ListItem;
import com.siproxygo.entities.RawBlockable;
import com.siproxygo.ui.interfaces.OnBackendConnected;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.OnUpdateBlocklist;
import com.siproxygo.xmpp.manager.BlockingManager;
import java.util.Collections;

public class BlocklistActivity extends AbstractSearchableListItemActivity
        implements OnUpdateBlocklist {

    private Account account = null;

    @Override
    public void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getListView()
                .setOnItemLongClickListener((parent, view, position, id) -> {
                    BlockContactDialog.show(
                            BlocklistActivity.this, (Blockable) getListItems().get(position));
                    return true;
                });
        this.binding.fab.show();
        this.binding.fab.setOnClickListener(v -> showEnterJidDialog());
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        super.onCreateOptionsMenu(menu);
        menu.removeItem(R.id.action_view);
        return true;
    }

    @Override
    public void onBackendConnected() {
        for (final Account account : xmppConnectionService.getAccounts()) {
            if (account.getJid().toString().equals(getIntent().getStringExtra(EXTRA_ACCOUNT))) {
                this.account = account;
                break;
            }
        }
        filterContacts();
        Fragment fragment = getSupportFragmentManager().findFragmentByTag(FRAGMENT_TAG_DIALOG);
        if (fragment instanceof OnBackendConnected) {
            ((OnBackendConnected) fragment).onBackendConnected();
        }
    }

    @Override
    protected void filterContacts(final String needle) {
        getListItems().clear();
        if (account != null) {
            for (final Jid jid :
                    account.getXmppConnection().getManager(BlockingManager.class).getBlocklist()) {
                ListItem item;
                if (jid.isFullJid()) {
                    item = new RawBlockable(account, jid);
                } else {
                    item = account.getRoster().getContact(jid);
                }
                if (item.match(needle)) {
                    getListItems().add(item);
                }
            }
            Collections.sort(getListItems());
        }
        getListItemAdapter().notifyDataSetChanged();
    }

    protected void showEnterJidDialog() {
        FragmentTransaction ft = getSupportFragmentManager().beginTransaction();
        Fragment prev = getSupportFragmentManager().findFragmentByTag("dialog");
        if (prev != null) {
            ft.remove(prev);
        }
        ft.addToBackStack(null);
        EnterJidDialog dialog =
                EnterJidDialog.newInstance(
                        null,
                        getString(R.string.block_jabber_id),
                        getString(R.string.block),
                        null,
                        account.getJid().asBareJid().toString(),
                        true,
                        false);

        dialog.setOnEnterJidDialogPositiveListener((accountJid, contactJid) -> {
            Blockable blockable = new RawBlockable(account, contactJid);
            if (xmppConnectionService.sendBlockRequest(blockable, false, null)) {
                Toast.makeText(
                                BlocklistActivity.this,
                                R.string.corresponding_chats_closed,
                                Toast.LENGTH_SHORT)
                        .show();
            }
            return true;
        });

        dialog.show(ft, "dialog");
    }

    protected void refreshUiReal() {
        final Editable editable = getSearchEditText().getText();
        if (editable != null) {
            filterContacts(editable.toString());
        } else {
            filterContacts();
        }
    }

    @Override
    public void OnUpdateBlocklist(final OnUpdateBlocklist.Status status) {
        refreshUi();
    }
}
