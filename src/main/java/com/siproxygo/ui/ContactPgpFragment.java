package com.siproxygo.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import com.google.android.material.color.MaterialColors;
import com.siproxygo.R;
import com.siproxygo.databinding.FragmentContactPgpBinding;
import com.siproxygo.entities.Contact;
import org.openintents.openpgp.util.OpenPgpUtils;

public class ContactPgpFragment extends Fragment {

    private FragmentContactPgpBinding binding;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding =
                DataBindingUtil.inflate(
                        inflater, R.layout.fragment_contact_pgp, container, false);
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
        binding.header.setText(
                getString(R.string.openpgp_key_of_x, contact.getAddress().toString()));
        binding.detailsContactKeys.removeAllViews();
        final LayoutInflater inflater = getLayoutInflater();
        if (contact.getPgpKeyId() != 0) {
            View view =
                    inflater.inflate(
                            R.layout.item_device_fingerprint, binding.detailsContactKeys, false);
            TextView key = view.findViewById(R.id.key);
            TextView keyType = view.findViewById(R.id.key_type);
            keyType.setText(R.string.openpgp_key_id);
            if ("pgp".equals(activity.getMessageFingerprint())) {
                keyType.setTextColor(
                        MaterialColors.getColor(
                                keyType, com.google.android.material.R.attr.colorPrimaryVariant));
            }
            key.setText(OpenPgpUtils.convertKeyIdToHex(contact.getPgpKeyId()));
            final OnClickListener openKey = v -> activity.launchOpenKeyChain(contact.getPgpKeyId());
            view.setOnClickListener(openKey);
            key.setOnClickListener(openKey);
            keyType.setOnClickListener(openKey);
            binding.detailsContactKeys.addView(view);
        }
    }
}
