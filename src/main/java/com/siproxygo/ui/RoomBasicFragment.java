package com.siproxygo.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.SpannableString;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import de.gultsch.common.Linkify;
import com.siproxygo.R;
import com.siproxygo.databinding.RoomTabBasicBinding;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.entities.MucOptions.User;
import com.siproxygo.ui.adapter.UserAdapter;
import com.siproxygo.ui.text.FixedURLSpan;
import com.siproxygo.ui.util.AvatarWorkerTask;
import com.siproxygo.utils.StylingHelper;
import com.siproxygo.android.model.Bookmark;
import com.siproxygo.android.model.DynamicTag;
import com.siproxygo.android.xmpp.model.muc.Affiliation;
import com.siproxygo.android.xmpp.model.muc.Role;

public class RoomBasicFragment extends Fragment {

    private RoomTabBasicBinding binding;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding = DataBindingUtil.inflate(inflater, R.layout.room_tab_basic, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull final View view, @Nullable final Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        final ConferenceDetailsActivity activity = (ConferenceDetailsActivity) requireActivity();
        binding.yourPhoto.setOnClickListener(v -> openAvatarEditor());
        watchField(binding.roomName, RoomDraft.NAME);
        watchField(binding.roomDescription, RoomDraft.DESCRIPTION);
        watchField(binding.roomSubject, RoomDraft.SUBJECT);
        binding.roomSubject.addTextChangedListener(
                new StylingHelper.MessageEditorStyler(binding.roomSubject));
        refresh(activity.getConversation());
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    private ConferenceDetailsActivity getDetailsActivity() {
        return getActivity() instanceof ConferenceDetailsActivity activity ? activity : null;
    }

    private RoomDraft getDraft() {
        final var activity = getDetailsActivity();
        return activity == null ? null : activity.getDraft();
    }

    private void openAvatarEditor() {
        final var activity = getDetailsActivity();
        final Conversation conversation = activity == null ? null : activity.getConversation();
        if (conversation == null) {
            return;
        }
        final MucOptions mucOptions = conversation.getMucOptions();
        if (!mucOptions.hasVCards()) {
            Toast.makeText(
                            activity,
                            R.string.host_does_not_support_group_chat_avatars,
                            Toast.LENGTH_SHORT)
                    .show();
            return;
        }
        if (!mucOptions.getSelf().ranks(Affiliation.OWNER)) {
            Toast.makeText(
                            activity,
                            R.string.only_the_owner_can_change_group_chat_avatar,
                            Toast.LENGTH_SHORT)
                    .show();
            return;
        }
        final Intent intent = new Intent(activity, PublishGroupChatProfilePictureActivity.class);
        intent.putExtra("uuid", conversation.getUuid());
        startActivity(intent);
    }

    private void watchField(final EditText field, final String key) {
        field.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            final CharSequence s, final int start, final int count, final int after) {}

                    @Override
                    public void onTextChanged(
                            final CharSequence s, final int start, final int before, final int count) {}

                    @Override
                    public void afterTextChanged(final Editable s) {
                        final var activity = getDetailsActivity();
                        if (activity != null) {
                            activity.getDraft().set(key, s.toString());
                            activity.onDraftChanged();
                        }
                    }
                });
    }

    private void showField(
            final RoomDraft draft, final EditText field, final String key, final boolean enabled) {
        final String text = draft.text(key);
        if (!text.contentEquals(field.getText())) {
            field.setText(text);
        }
        field.setEnabled(enabled);
    }

    void refresh(final Conversation conversation) {
        final RoomDraft draft = getDraft();
        if (binding == null || conversation == null || draft == null) {
            return;
        }
        final MucOptions mucOptions = conversation.getMucOptions();
        final User self = mucOptions.getSelf();
        final String account = conversation.getAccount().getJid().asBareJid().toString();
        final boolean owner = self.ranks(Affiliation.OWNER);
        showField(draft, binding.roomName, RoomDraft.NAME, owner);
        showField(draft, binding.roomDescription, RoomDraft.DESCRIPTION, owner);
        showField(draft, binding.roomSubject, RoomDraft.SUBJECT, mucOptions.canChangeSubject());
        binding.detailsAccount.setText(getString(R.string.using_account, account));
        final String address = conversation.getAddress().asBareJid().toString();
        binding.jid.setText(getString(R.string.room_jid, address));
        binding.jid.setOnClickListener(
                v -> {
                    final var activity = getDetailsActivity();
                    if (activity != null) {
                        activity.copyAddress(address);
                    }
                });
        AvatarWorkerTask.loadAvatar(
                conversation, binding.yourPhoto, R.dimen.avatar_on_details_screen_size);
        String roomName = mucOptions.getName();
        String subject = mucOptions.getSubject();
        final boolean hasTitle;
        if (Bookmark.printableValue(roomName)) {
            binding.mucTitle.setText(roomName);
            binding.mucTitle.setVisibility(View.VISIBLE);
            hasTitle = true;
        } else if (!Bookmark.printableValue(subject)) {
            binding.mucTitle.setText(conversation.getName());
            hasTitle = true;
            binding.mucTitle.setVisibility(View.VISIBLE);
        } else {
            hasTitle = false;
            binding.mucTitle.setVisibility(View.GONE);
        }
        if (Bookmark.printableValue(subject)) {
            final var spannable = new SpannableString(subject);
            StylingHelper.format(spannable, binding.mucSubject.getCurrentTextColor());
            Linkify.addLinks(spannable);
            FixedURLSpan.fix(spannable);
            binding.mucSubject.setText(spannable);
            binding.mucSubject.setTextAppearance(
                    subject.length() > (hasTitle ? 128 : 196)
                            ? com.google.android.material.R.style
                                    .TextAppearance_Material3_BodyMedium
                            : com.google.android.material.R.style
                                    .TextAppearance_Material3_BodyLarge);
            binding.mucSubject.setVisibility(View.VISIBLE);
            binding.mucSubject.setMovementMethod(LinkMovementMethod.getInstance());
        } else {
            binding.mucSubject.setVisibility(View.GONE);
        }
        if (mucOptions.online()) {
            binding.jidWarning.setVisibility(
                    mucOptions.isCompliant() ? View.INVISIBLE : View.VISIBLE);
        } else {
            binding.jidWarning.setVisibility(View.INVISIBLE);
        }

        final android.widget.TextView affiliationTag = (android.widget.TextView) binding.affiliationTag;
        final android.widget.TextView roleTag = (android.widget.TextView) binding.roleTag;
        if (self.getAffiliation() == Affiliation.NONE) {
            affiliationTag.setVisibility(View.GONE);
        } else {
            UserAdapter.setAttributes(
                    affiliationTag, new DynamicTag.Attributes(self.getAffiliation(), Role.NONE));
            affiliationTag.setVisibility(View.VISIBLE);
        }
        if (self.getRole() == Role.NONE) {
            roleTag.setVisibility(View.GONE);
        } else {
            UserAdapter.setAttributes(
                    roleTag, new DynamicTag.Attributes(Affiliation.NONE, self.getRole()));
            roleTag.setVisibility(View.VISIBLE);
        }

        if (mucOptions.hasDiscoveryInfo()) {
            binding.roomFeaturesWrapper.setVisibility(View.VISIBLE);
            setFeature(binding.featurePersistent, R.string.room_feature_persistent, mucOptions.persistent());
            setFeature(binding.featureMembersOnly, R.string.room_feature_members_only, mucOptions.membersOnly());
            setFeature(
                    binding.featurePasswordProtected,
                    R.string.room_feature_password_protected,
                    mucOptions.passwordProtected());
            setFeature(binding.featurePublic, R.string.room_feature_public, mucOptions.isPublic());
            setFeature(binding.featureModerated, R.string.room_feature_moderated, mucOptions.moderated());
            setFeature(
                    binding.featureNonAnonymous, R.string.room_feature_non_anonymous, mucOptions.nonanonymous());
            binding.featureOmemo.setText(
                    mucOptions.isPrivateAndNonAnonymous()
                            ? R.string.room_feature_omemo_supported
                            : R.string.room_feature_omemo_not_supported);
        } else {
            binding.roomFeaturesWrapper.setVisibility(View.GONE);
        }
    }

    private void setFeature(final android.widget.TextView view, final int labelRes, final boolean value) {
        view.setText(labelRes);
        final var glyph =
                ContextCompat.getDrawable(
                                requireContext(),
                                value ? R.drawable.ic_check_circle_24dp : R.drawable.ic_cancel_24dp)
                        .mutate();
        glyph.setTint(
                ContextCompat.getColor(requireContext(), value ? R.color.green_700 : R.color.red_500));
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, glyph, null);
        view.setContentDescription(
                getString(labelRes) + ": " + getString(value ? R.string.yes : R.string.no));
    }
}
