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
import com.siproxygo.crypto.axolotl.AxolotlService;
import com.siproxygo.crypto.axolotl.FingerprintStatus;
import com.siproxygo.crypto.axolotl.XmppAxolotlSession;
import com.siproxygo.databinding.FragmentContactOmemoBinding;
import com.siproxygo.entities.Contact;
import java.util.Collection;

public class ContactOmemoFragment extends Fragment {

    private FragmentContactOmemoBinding binding;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding =
                DataBindingUtil.inflate(
                        inflater, R.layout.fragment_contact_omemo, container, false);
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
                getString(R.string.omemo_fingerprints_of_x, contact.getAddress().toString()));
        binding.detailsContactKeys.removeAllViews();
        boolean hasKeys = false;
        final AxolotlService axolotlService = contact.getAccount().getAxolotlService();
        if (axolotlService != null) {
            final Collection<XmppAxolotlSession> sessions =
                    axolotlService.findSessionsForContact(contact);
            boolean anyActive = false;
            for (XmppAxolotlSession session : sessions) {
                anyActive = session.getTrust().isActive();
                if (anyActive) {
                    break;
                }
            }
            boolean skippedInactive = false;
            boolean showsInactive = false;
            boolean showUnverifiedWarning = false;
            for (final XmppAxolotlSession session : sessions) {
                final FingerprintStatus trust = session.getTrust();
                hasKeys |= !trust.isCompromised();
                if (!trust.isActive() && anyActive) {
                    if (activity.isShowInactiveOmemo()) {
                        showsInactive = true;
                    } else {
                        skippedInactive = true;
                        continue;
                    }
                }
                if (!trust.isCompromised()) {
                    boolean highlight =
                            session.getFingerprint().equals(activity.getMessageFingerprint());
                    activity.addFingerprintRow(binding.detailsContactKeys, session, highlight);
                }
                if (trust.isUnverified()) {
                    showUnverifiedWarning = true;
                }
            }
            binding.unverifiedWarning.setVisibility(
                    showUnverifiedWarning ? View.VISIBLE : View.GONE);
            if (showsInactive || skippedInactive) {
                binding.showInactiveDevices.setText(
                        showsInactive
                                ? R.string.hide_inactive_devices
                                : R.string.show_inactive_devices);
                binding.showInactiveDevices.setVisibility(View.VISIBLE);
            } else {
                binding.showInactiveDevices.setVisibility(View.GONE);
            }
        } else {
            binding.showInactiveDevices.setVisibility(View.GONE);
        }
        binding.showInactiveDevices.setOnClickListener(v -> activity.toggleShowInactiveOmemo());
        final boolean isCameraFeatureAvailable = activity.isCameraFeatureAvailable();
        binding.scanButton.setVisibility(
                hasKeys && isCameraFeatureAvailable ? View.VISIBLE : View.GONE);
        binding.enterLinkButton.setVisibility(hasKeys ? View.VISIBLE : View.GONE);
        if (hasKeys) {
            binding.scanButton.setOnClickListener(v -> activity.requestPermissionAndScanQrCode());
            binding.enterLinkButton.setOnClickListener(v -> activity.showEnterOmemoLinkDialog());
        }
        binding.keysWrapper.setVisibility(hasKeys ? View.VISIBLE : View.GONE);
        binding.noOmemoKeys.setVisibility(hasKeys ? View.GONE : View.VISIBLE);
    }
}
