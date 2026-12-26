package com.siproxygo.ui;

import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputLayout;
import com.google.common.base.Splitter;
import com.siproxygo.R;
import com.siproxygo.bisat.RoomForm;
import com.siproxygo.databinding.RoomTabConfigBinding;
import com.siproxygo.entities.Conversation;
import com.siproxygo.ui.adapter.UserAdapter;
import com.siproxygo.android.model.DynamicTag;
import com.siproxygo.android.xmpp.model.muc.Affiliation;
import com.siproxygo.android.xmpp.model.muc.Role;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class RoomConfigFragment extends Fragment {

    private static final String PREFIX = "muc#roomconfig_";
    private static final String WHOIS = PREFIX + "whois";
    private static final Set<String> MULTI = Set.of("list-multi", "jid-multi", "text-multi");
    private static final Map<String, Integer> LABELS =
            Map.ofEntries(
                    Map.entry(PREFIX + "membersonly", R.string.room_config_members_only),
                    Map.entry(PREFIX + "moderatedroom", R.string.room_config_moderated),
                    Map.entry(
                            PREFIX + "passwordprotectedroom",
                            R.string.room_config_password_protected),
                    Map.entry(PREFIX + "roomsecret", R.string.room_config_password),
                    Map.entry(PREFIX + "maxusers", R.string.room_config_max_users),
                    Map.entry(PREFIX + "persistentroom", R.string.room_config_persistent),
                    Map.entry(PREFIX + "publicroom", R.string.room_config_public),
                    Map.entry(PREFIX + "enablelogging", R.string.room_config_history),
                    Map.entry(PREFIX + "mam", R.string.room_config_history),
                    Map.entry(PREFIX + "allowinvites", R.string.room_config_allow_invites),
                    Map.entry(PREFIX + "changesubject", R.string.room_config_change_subject),
                    Map.entry(WHOIS, R.string.room_config_whois),
                    Map.entry(PREFIX + "allowpm", R.string.room_config_allow_pm),
                    Map.entry(
                            PREFIX + "presencebroadcast", R.string.room_config_presence_broadcast),
                    Map.entry(PREFIX + "getmemberlist", R.string.room_config_get_member_list));

    private RoomTabConfigBinding binding;
    private RoomForm shown;
    private final List<Runnable> painters = new ArrayList<>();
    private boolean painting;
    private TextView whoisWarning;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding = DataBindingUtil.inflate(inflater, R.layout.room_tab_config, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull final View view, @Nullable final Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        final ConferenceDetailsActivity activity = (ConferenceDetailsActivity) requireActivity();
        refresh(activity.getConversation());
        activity.fetchConfigurationIfStale();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
        shown = null;
        painters.clear();
        whoisWarning = null;
    }

    private ConferenceDetailsActivity getDetailsActivity() {
        return getActivity() instanceof ConferenceDetailsActivity activity ? activity : null;
    }

    void refresh(final Conversation conversation) {
        final var activity = getDetailsActivity();
        if (binding == null || activity == null || conversation == null) {
            return;
        }
        final var self = conversation.getMucOptions().getSelf();
        final boolean owner = self.ranks(Affiliation.OWNER);
        final RoomForm form = owner ? activity.getRoomForm() : null;
        if (self.getAffiliation() == Affiliation.NONE && self.getRole() == Role.NONE) {
            binding.configYou.setVisibility(View.GONE);
        } else {
            UserAdapter.setAttributes(
                    (TextView) binding.configRank,
                    new DynamicTag.Attributes(self.getAffiliation(), self.getRole()));
            binding.configYou.setVisibility(View.VISIBLE);
        }
        binding.configMessage.setText(
                !owner
                        ? R.string.room_config_not_owner
                        : activity.roomFormFailed()
                                ? R.string.room_config_load_failed
                                : R.string.room_config_on_save);
        if (form != shown) {
            build(form);
        }
        painting = true;
        painters.forEach(Runnable::run);
        painting = false;
    }

    private void build(@Nullable final RoomForm form) {
        shown = form;
        painters.clear();
        whoisWarning = null;
        binding.configFields.removeAllViews();
        if (form == null) {
            return;
        }
        for (final RoomForm.Field field : form.fields()) {
            if ("fixed".equals(field.type())) {
                if (!field.values().isEmpty()) {
                    addLine(String.join("\n", field.values()));
                }
                continue;
            }
            if (!edits(field)) {
                continue;
            }
            switch (field.type()) {
                case "boolean" -> addSwitch(field);
                case "list-single" -> addDropdown(field);
                case "list-multi" -> addCheckboxes(field);
                default -> addTextField(field);
            }
            if (WHOIS.equals(field.var())) {
                whoisWarning = addLine(getString(R.string.room_config_whois_omemo));
                painters.add(this::paintWhoisWarning);
            }
        }
    }

    private static boolean edits(final RoomForm.Field field) {
        return !field.var().isEmpty()
                && !"hidden".equals(field.type())
                && !"fixed".equals(field.type())
                && !RoomDraft.NAME.equals(field.var())
                && !RoomDraft.DESCRIPTION.equals(field.var());
    }

    static Map<String, String> draftValues(final RoomForm form) {
        final Map<String, String> values = new LinkedHashMap<>();
        for (final RoomForm.Field field : form.fields()) {
            if (!edits(field)) {
                continue;
            }
            final List<String> now = field.values();
            final String first = now.isEmpty() ? "" : now.get(0);
            values.put(
                    field.var(),
                    switch (field.type()) {
                        case "boolean" -> "1".equals(first) || "true".equals(first) ? "1" : "0";
                        case "list-multi" -> String.join("\n", ordered(field, now));
                        case "jid-multi", "text-multi" -> String.join("\n", now);
                        default -> first;
                    });
        }
        return values;
    }

    static Map<String, Object> pushValues(
            @Nullable final RoomForm form, final Map<String, Object> changed) {
        final Map<String, Object> out = new LinkedHashMap<>(changed);
        if (form == null) {
            return out;
        }
        for (final RoomForm.Field field : form.fields()) {
            if (MULTI.contains(field.type()) && out.get(field.var()) instanceof String text) {
                out.put(field.var(), lines(text));
            }
        }
        return out;
    }

    private static List<String> lines(final String text) {
        return Splitter.on('\n').trimResults().omitEmptyStrings().splitToList(text);
    }

    private static List<String> ordered(final RoomForm.Field field, final Collection<String> selected) {
        final List<String> out = new ArrayList<>();
        final List<String> optionValues = new ArrayList<>();
        for (final RoomForm.Option option : field.options()) {
            optionValues.add(option.value());
            if (selected.contains(option.value())) {
                out.add(option.value());
            }
        }
        for (final String value : selected) {
            if (!optionValues.contains(value) && !out.contains(value)) {
                out.add(value);
            }
        }
        return out;
    }

    private String label(final RoomForm.Field field) {
        final Integer known = LABELS.get(field.var());
        if (known != null) {
            return getString(known);
        }
        return field.label().isEmpty() ? field.var() : field.label();
    }

    private static String optionLabel(final RoomForm.Option option) {
        return option.label().isEmpty() ? option.value() : option.label();
    }

    private String text(final String key) {
        final var activity = getDetailsActivity();
        return activity == null ? "" : activity.getDraft().text(key);
    }

    private void change(final String key, final String value) {
        final var activity = getDetailsActivity();
        if (painting || activity == null) {
            return;
        }
        activity.getDraft().set(key, value);
        activity.onDraftChanged();
        if (WHOIS.equals(key)) {
            paintWhoisWarning();
        }
    }

    private void paintWhoisWarning() {
        if (whoisWarning != null) {
            whoisWarning.setVisibility("anyone".equals(text(WHOIS)) ? View.GONE : View.VISIBLE);
        }
    }

    private TextView addLine(final String text) {
        final TextView line = new TextView(requireContext());
        line.setText(text);
        line.setPadding(0, 8, 0, 8);
        binding.configFields.addView(line);
        return line;
    }

    private void addSwitch(final RoomForm.Field field) {
        final MaterialSwitch view = new MaterialSwitch(requireContext());
        view.setText(label(field));
        view.setSaveEnabled(false);
        view.setOnCheckedChangeListener(
                (button, checked) -> change(field.var(), checked ? "1" : "0"));
        painters.add(() -> view.setChecked("1".equals(text(field.var()))));
        binding.configFields.addView(view);
    }

    private void addTextField(final RoomForm.Field field) {
        final TextInputLayout layout =
                (TextInputLayout)
                        getLayoutInflater()
                                .inflate(R.layout.room_config_text, binding.configFields, false);
        final EditText edit = layout.getEditText();
        layout.setHint(label(field));
        if ("text-private".equals(field.type())) {
            edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            layout.setEndIconMode(TextInputLayout.END_ICON_PASSWORD_TOGGLE);
        } else if (MULTI.contains(field.type())) {
            edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        }
        edit.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            final CharSequence s, final int start, final int count, final int after) {}

                    @Override
                    public void onTextChanged(
                            final CharSequence s, final int start, final int before, final int count) {}

                    @Override
                    public void afterTextChanged(final Editable s) {
                        change(field.var(), s.toString());
                    }
                });
        painters.add(
                () -> {
                    final String value = text(field.var());
                    if (!value.contentEquals(edit.getText())) {
                        edit.setText(value);
                    }
                });
        binding.configFields.addView(layout);
    }

    private void addDropdown(final RoomForm.Field field) {
        final TextInputLayout layout =
                (TextInputLayout)
                        getLayoutInflater()
                                .inflate(R.layout.room_config_dropdown, binding.configFields, false);
        final MaterialAutoCompleteTextView edit = (MaterialAutoCompleteTextView) layout.getEditText();
        layout.setHint(label(field));
        final List<RoomForm.Option> options = field.options();
        edit.setSimpleItems(options.stream().map(RoomConfigFragment::optionLabel).toArray(String[]::new));
        edit.setOnItemClickListener(
                (parent, view, position, id) -> change(field.var(), options.get(position).value()));
        painters.add(
                () -> {
                    final String value = text(field.var());
                    String shownText = value;
                    for (final RoomForm.Option option : options) {
                        if (option.value().equals(value)) {
                            shownText = optionLabel(option);
                        }
                    }
                    if (!shownText.contentEquals(edit.getText())) {
                        edit.setText(shownText, false);
                    }
                });
        binding.configFields.addView(layout);
    }

    private void addCheckboxes(final RoomForm.Field field) {
        addLine(label(field));
        final List<MaterialCheckBox> boxes = new ArrayList<>();
        for (final RoomForm.Option option : field.options()) {
            final MaterialCheckBox box = new MaterialCheckBox(requireContext());
            box.setText(optionLabel(option));
            box.setSaveEnabled(false);
            box.setOnCheckedChangeListener(
                    (button, checked) -> {
                        final List<String> selected = new ArrayList<>(lines(text(field.var())));
                        for (int i = 0; i < boxes.size(); i++) {
                            final String value = field.options().get(i).value();
                            selected.remove(value);
                            if (boxes.get(i).isChecked()) {
                                selected.add(value);
                            }
                        }
                        change(field.var(), String.join("\n", ordered(field, selected)));
                    });
            painters.add(() -> box.setChecked(lines(text(field.var())).contains(option.value())));
            boxes.add(box);
            binding.configFields.addView(box);
        }
    }
}
