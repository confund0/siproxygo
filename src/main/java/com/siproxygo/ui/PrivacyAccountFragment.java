package com.siproxygo.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import com.siproxygo.R;
import com.siproxygo.databinding.FragmentAccountPrivacyBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.ui.util.ArchivePrefsDialog;
import com.siproxygo.xmpp.manager.BlockingManager;
import com.siproxygo.xmpp.manager.MessageArchiveManager;
import java.util.Set;

public class PrivacyAccountFragment extends Fragment implements AccountTab {

    private FragmentAccountPrivacyBinding binding;
    private final AccountHighlightAnimator highlightAnimator = new AccountHighlightAnimator();

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding =
                DataBindingUtil.inflate(
                        inflater, R.layout.fragment_account_privacy, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull final View view, @Nullable final Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        refresh(getAccount());
        if (getActivity() instanceof AccountActivity accountActivity) {
            final String key = accountActivity.takePendingHighlight(AccountActivity.PRIVACY_TAB);
            if (key != null) {
                view.post(() -> highlight(key));
            }
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        highlightAnimator.cancel();
        binding = null;
    }

    @Override
    public void highlight(final String key) {
        if (binding == null) {
            return;
        }
        final View row =
                switch (key) {
                    case "receipts" -> binding.receiptsRow;
                    case "chat_states" -> binding.chatStatesRow;
                    case "idle" -> binding.idleRow;
                    case "share_availability" -> binding.shareAvailabilityRow;
                    case "archive_prefs" -> binding.archivePrefsButton;
                    case "block_list" -> binding.blockListButton;
                    default -> null;
                };
        highlightAnimator.flash(row);
    }

    static Set<String> highlightKeys() {
        return Set.of(
                "receipts",
                "chat_states",
                "idle",
                "share_availability",
                "archive_prefs",
                "block_list");
    }

    private Account getAccount() {
        final var activity = getActivity();
        return activity instanceof AccountActivity accountActivity ? accountActivity.getAccount() : null;
    }

    private AccountDraft getDraft() {
        final var activity = getActivity();
        return activity instanceof AccountActivity accountActivity ? accountActivity.getDraft() : null;
    }

    private void setDraft(final AccountDraft.Key key, final Object value) {
        final AccountDraft draft = getDraft();
        if (draft != null && getActivity() instanceof AccountActivity accountActivity) {
            draft.set(key, value);
            accountActivity.onDraftChanged();
        }
    }

    void refresh(final Account account) {
        final AccountDraft draft = getDraft();
        if (binding == null || account == null || draft == null) {
            return;
        }
        binding.receiptsSwitch.setOnCheckedChangeListener(null);
        binding.receiptsSwitch.setChecked(draft.flag(AccountDraft.Key.RECEIPTS));
        binding.receiptsSwitch.setOnCheckedChangeListener(
                (button, checked) -> setDraft(AccountDraft.Key.RECEIPTS, checked));
        binding.chatStatesSwitch.setOnCheckedChangeListener(null);
        binding.chatStatesSwitch.setChecked(draft.flag(AccountDraft.Key.CHAT_STATES));
        binding.chatStatesSwitch.setOnCheckedChangeListener(
                (button, checked) -> setDraft(AccountDraft.Key.CHAT_STATES, checked));
        binding.idleSwitch.setOnCheckedChangeListener(null);
        binding.idleSwitch.setChecked(draft.flag(AccountDraft.Key.IDLE));
        binding.idleSwitch.setOnCheckedChangeListener(
                (button, checked) -> setDraft(AccountDraft.Key.IDLE, checked));
        binding.shareAvailabilitySwitch.setOnCheckedChangeListener(null);
        binding.shareAvailabilitySwitch.setChecked(draft.flag(AccountDraft.Key.SHARE_AVAILABILITY));
        binding.shareAvailabilitySwitch.setOnCheckedChangeListener(
                (button, checked) -> setDraft(AccountDraft.Key.SHARE_AVAILABILITY, checked));

        final boolean online = account.isOnlineAndConnected();
        final boolean mamFeature =
                online
                        && account.getXmppConnection()
                                .getManager(MessageArchiveManager.class)
                                .hasFeature();
        binding.archivePrefsButton.setVisibility(mamFeature ? View.VISIBLE : View.GONE);
        binding.archivePrefsButton.setOnClickListener(
                v -> {
                    if (getActivity() instanceof AccountActivity accountActivity) {
                        ArchivePrefsDialog.show(accountActivity, account);
                    }
                });

        final boolean blockingFeature =
                online
                        && account.getXmppConnection()
                                .getManager(BlockingManager.class)
                                .hasFeature();
        binding.blockListButton.setVisibility(blockingFeature ? View.VISIBLE : View.GONE);
        binding.blockListButton.setOnClickListener(
                v -> {
                    final Intent intent = new Intent(getActivity(), BlocklistActivity.class);
                    intent.putExtra(XmppActivity.EXTRA_ACCOUNT, account.getJid().toString());
                    startActivity(intent);
                });
    }
}
