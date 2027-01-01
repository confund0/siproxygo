package com.siproxygo.ui;

import android.os.Bundle;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import com.google.android.material.tabs.TabLayout;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.siproxygo.AppSettings;
import com.siproxygo.R;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.databinding.ActivityInvitesBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.RoomInvite;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.adapter.InviteAdapter;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import com.siproxygo.xmpp.manager.PresenceManager;
import java.util.ArrayList;
import java.util.List;

public class InvitesActivity extends XmppActivity
        implements XmppConnectionService.OnConversationUpdate, InviteAdapter.Listener {

    private ActivityInvitesBinding binding;
    private InviteAdapter adapter;
    private boolean openTab = true;
    private int loadGeneration = 0;

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        this.binding = DataBindingUtil.setContentView(this, R.layout.activity_invites);
        setSupportActionBar(binding.toolbar);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());
        configureActionBar(getSupportActionBar());
        binding.invitesList.setLayoutManager(new LinearLayoutManager(this));
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText(R.string.invites_tab_open));
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText(R.string.invites_tab_history));
        binding.tabLayout.addOnTabSelectedListener(
                new TabLayout.OnTabSelectedListener() {
                    @Override
                    public void onTabSelected(final TabLayout.Tab tab) {
                        openTab = tab.getPosition() == 0;
                        refreshUiReal();
                    }

                    @Override
                    public void onTabUnselected(final TabLayout.Tab tab) {}

                    @Override
                    public void onTabReselected(final TabLayout.Tab tab) {}
                });
    }

    @Override
    public void onResume() {
        super.onResume();
        new AppSettings(this).setInvitesSeen(System.currentTimeMillis());
    }

    @Override
    public void onPause() {
        new AppSettings(this).setInvitesSeen(System.currentTimeMillis());
        super.onPause();
    }

    @Override
    protected void onBackendConnected() {
        if (this.adapter == null) {
            this.adapter = new InviteAdapter(this, xmppConnectionService, this);
            binding.invitesList.setAdapter(adapter);
        }
        refreshUiReal();
    }

    @Override
    protected void refreshUiReal() {
        if (xmppConnectionService == null || adapter == null) {
            return;
        }
        final boolean wantOpen = this.openTab;
        final List<Account> enabled = new ArrayList<>();
        for (final Account account : xmppConnectionService.getAccounts()) {
            if (account.isEnabled()) {
                enabled.add(account);
            }
        }
        final int generation = ++this.loadGeneration;
        Futures.addCallback(
                Futures.submit(
                        () -> loadInvites(enabled, wantOpen), XmppConnectionService.DATABASE_READER),
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final List<RoomInvite> invites) {
                        if (generation != loadGeneration) {
                            return;
                        }
                        adapter.setInvites(invites);
                        binding.emptyView.setVisibility(invites.isEmpty() ? View.VISIBLE : View.GONE);
                    }

                    @Override
                    public void onFailure(@NonNull final Throwable t) {
                        BisatLog.w("invites_load_failed", "error", t.toString());
                    }
                },
                ContextCompat.getMainExecutor(this));
    }

    private List<RoomInvite> loadInvites(final List<Account> accounts, final boolean wantOpen) {
        final List<RoomInvite> invites = new ArrayList<>();
        for (final Account account : accounts) {
            for (final RoomInvite invite : xmppConnectionService.databaseBackend.getInvites(account)) {
                final boolean open = RoomInvite.STATE_OPEN.equals(invite.getState());
                if (open == wantOpen) {
                    invites.add(invite);
                }
            }
        }
        invites.sort(
                (a, b) ->
                        Long.compare(
                                wantOpen ? b.getReceived() : b.getChanged(),
                                wantOpen ? a.getReceived() : a.getChanged()));
        return invites;
    }

    @Override
    public void onConversationUpdate() {
        refreshUi();
    }

    private Account findAccount(final RoomInvite invite) {
        for (final Account account : xmppConnectionService.getAccounts()) {
            if (account.getUuid().equals(invite.getAccount())) {
                return account;
            }
        }
        return null;
    }

    @Override
    public void onJoin(final RoomInvite invite) {
        final Account account = findAccount(invite);
        if (account == null) {
            return;
        }
        if (RoomInvite.KIND_CONTACT.equals(invite.getKind())) {
            account.getXmppConnection().getManager(PresenceManager.class).allowInvite(invite);
        } else {
            account.getXmppConnection().getManager(MultiUserChatManager.class).joinInvite(invite);
        }
    }

    @Override
    public void onReject(final RoomInvite invite) {
        final Account account = findAccount(invite);
        if (account == null) {
            return;
        }
        if (RoomInvite.KIND_CONTACT.equals(invite.getKind())) {
            account.getXmppConnection().getManager(PresenceManager.class).denyInvite(invite);
        } else {
            account.getXmppConnection().getManager(MultiUserChatManager.class).rejectInvite(invite);
        }
    }

    @Override
    public void onBlock(final RoomInvite invite) {
        final Account account = findAccount(invite);
        if (account == null) {
            return;
        }
        if (RoomInvite.KIND_CONTACT.equals(invite.getKind())) {
            account.getXmppConnection().getManager(PresenceManager.class).blockInvite(invite);
        } else {
            account.getXmppConnection().getManager(MultiUserChatManager.class).blockInvite(invite);
        }
    }

    @Override
    public void onCheck(final RoomInvite invite) {
        final Account account = findAccount(invite);
        if (account == null) {
            return;
        }
        final String jid = account.getJid().asBareJid().toString();
        BisatLog.d("invite_check", "account", jid, "room", invite.getRoom().asBareJid());
        NewChatDialog.forInvite(jid, invite.getRoom().asBareJid().toString(), invite.getUuid())
                .show(getSupportFragmentManager(), "invite_check");
    }

    void joinInvite(final String uuid) {
        XmppConnectionService.DATABASE_READER.execute(
                () -> {
                    final RoomInvite invite = xmppConnectionService.databaseBackend.findInvite(uuid);
                    if (invite == null) {
                        BisatLog.d("invite_check_gone", "uuid", uuid);
                        return;
                    }
                    runOnUiThread(() -> onJoin(invite));
                });
    }
}
