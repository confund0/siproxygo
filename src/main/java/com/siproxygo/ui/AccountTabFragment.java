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
import com.siproxygo.databinding.FragmentAccountTabBinding;

public class AccountTabFragment extends Fragment {

    private static final String ARG_TITLE = "title";

    public static AccountTabFragment newInstance(final String title) {
        final var fragment = new AccountTabFragment();
        final var args = new Bundle();
        args.putString(ARG_TITLE, title);
        fragment.setArguments(args);
        return fragment;
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        final FragmentAccountTabBinding binding =
                DataBindingUtil.inflate(inflater, R.layout.fragment_account_tab, container, false);
        final var args = getArguments();
        final String title = args == null ? null : args.getString(ARG_TITLE);
        binding.tabName.setText(title);
        return binding.getRoot();
    }
}
