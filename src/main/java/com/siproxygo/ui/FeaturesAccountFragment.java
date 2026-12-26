package com.siproxygo.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import com.siproxygo.R;
import com.siproxygo.databinding.FragmentAccountFeaturesBinding;
import com.siproxygo.entities.Account;
import java.util.Set;

public class FeaturesAccountFragment extends Fragment implements AccountTab {

    private FragmentAccountFeaturesBinding binding;
    private final AccountHighlightAnimator highlightAnimator = new AccountHighlightAnimator();

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding =
                DataBindingUtil.inflate(
                        inflater, R.layout.fragment_account_features, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull final View view, @Nullable final Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        refresh(getAccount());
        if (getActivity() instanceof AccountActivity accountActivity) {
            final String key = accountActivity.takePendingHighlight(AccountActivity.FEATURES_TAB);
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
        binding.callsSwitch.setOnCheckedChangeListener(null);
        binding.callsSwitch.setChecked(draft.flag(AccountDraft.Key.CALLS));
        binding.callsSwitch.setOnCheckedChangeListener(
                (button, checked) -> setDraft(AccountDraft.Key.CALLS, checked));
        binding.correctionSwitch.setOnCheckedChangeListener(null);
        binding.correctionSwitch.setChecked(draft.flag(AccountDraft.Key.CORRECTION));
        binding.correctionSwitch.setOnCheckedChangeListener(
                (button, checked) -> setDraft(AccountDraft.Key.CORRECTION, checked));
        binding.callsProxyWarning.setVisibility(
                draft.text(AccountDraft.Key.PROXY_TYPE).isEmpty() ? View.GONE : View.VISIBLE);
    }

    @Override
    public void highlight(final String key) {
        if (binding == null) {
            return;
        }
        final View row =
                switch (key) {
                    case "calls" -> binding.callsRow;
                    case "correction" -> binding.correctionRow;
                    default -> null;
                };
        highlightAnimator.flash(row);
    }

    static Set<String> highlightKeys() {
        return Set.of("calls", "correction");
    }
}
