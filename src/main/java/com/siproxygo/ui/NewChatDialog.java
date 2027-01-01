package com.siproxygo.ui;

import android.Manifest;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.DialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.base.Strings;
import com.siproxygo.R;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.ChatAddress;
import com.siproxygo.bisat.GlueError;
import com.siproxygo.bisat.NewChatLanding;
import com.siproxygo.bisat.RegisterHandler;
import com.siproxygo.databinding.DialogNewChatBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.activity.result.ScanQrCode;
import com.siproxygo.ui.adapter.RoomServiceAdapter;
import com.siproxygo.ui.widget.AccountChoice;
import com.siproxygo.utils.CharSequences;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.BookmarkManager;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import com.siproxygo.android.model.Bookmark;
import com.siproxygo.android.model.ImmutableBookmark;
import java.util.ArrayList;
import java.util.List;

public class NewChatDialog extends DialogFragment {

    private static final String ACCOUNTS = "accounts";
    private static final String INPUT = "input";
    private static final String SCANNED = "scanned";
    private static final String ACCOUNT = "account";
    private static final String MODE = "mode";
    private static final String INVITE = "invite";

    public enum Mode {
        CHAT,
        CHANNEL
    }

    private record Waiting(Account account, String input, ChatAddress address) {}

    private DialogNewChatBinding binding;
    private AccountChoice accountChoice;
    private Mode mode = Mode.CHAT;
    private Waiting waiting;
    private Waiting unreachable;
    private Waiting preview;
    private boolean resolving;
    private String scannedInput;
    private boolean inputScanned;

    private final ActivityResultLauncher<Void> scanQrCode =
            registerForActivityResult(new ScanQrCode(), this::scanned);
    private final ActivityResultLauncher<String> requestCamera =
            registerForActivityResult(
                    new ActivityResultContracts.RequestPermission(),
                    granted -> {
                        if (Boolean.TRUE.equals(granted)) {
                            scanQrCode.launch(null);
                        } else {
                            Toast.makeText(
                                            requireContext(),
                                            R.string.qr_code_scanner_needs_access_to_camera,
                                            Toast.LENGTH_LONG)
                                    .show();
                        }
                    });

    public static NewChatDialog newInstance(
            final List<String> accounts,
            @Nullable final String input,
            @Nullable final String account,
            final boolean scanned) {
        final NewChatDialog dialog = new NewChatDialog();
        final Bundle arguments = new Bundle();
        arguments.putStringArrayList(ACCOUNTS, new ArrayList<>(accounts));
        arguments.putString(INPUT, input);
        arguments.putBoolean(SCANNED, scanned);
        arguments.putString(ACCOUNT, account);
        dialog.setArguments(arguments);
        return dialog;
    }

    public static NewChatDialog newInstance(final List<String> accounts, final Mode mode) {
        final NewChatDialog dialog = newInstance(accounts, null, null, false);
        dialog.requireArguments().putString(MODE, mode.name());
        return dialog;
    }

    public static NewChatDialog forInvite(
            final String account, final String room, final String inviteUuid) {
        final NewChatDialog dialog = newInstance(List.of(account), room, account, false);
        dialog.requireArguments().putString(MODE, Mode.CHANNEL.name());
        dialog.requireArguments().putString(INVITE, inviteUuid);
        return dialog;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(final Bundle savedInstanceState) {
        binding =
                DataBindingUtil.inflate(
                        requireActivity().getLayoutInflater(),
                        R.layout.dialog_new_chat,
                        null,
                        false);
        final var activity = (XmppActivity) requireActivity();
        final List<String> accountJids = requireArguments().getStringArrayList(ACCOUNTS);
        final List<Account> accounts = AccountChoice.accounts(activity, accountJids);
        final String initialJid = requireArguments().getString(ACCOUNT);
        final Account initial =
                accounts.stream()
                        .filter(a -> jid(a).equals(initialJid))
                        .findFirst()
                        .orElse(null);
        accountChoice = AccountChoice.bind(activity, binding.accountChoice, accounts, initial);
        final boolean hasAccount = accounts.isEmpty() || accountChoice.get() != null;
        mode = Mode.valueOf(requireArguments().getString(MODE, Mode.CHAT.name()));
        if (mode != Mode.CHAT) {
            binding.addressLayout.setHint(getString(R.string.new_chat_room_address_hint));
        }
        final RoomServiceAdapter serviceAdapter;
        if (mode != Mode.CHAT) {
            serviceAdapter = new RoomServiceAdapter(requireContext(), R.layout.item_autocomplete);
            binding.address.setAdapter(serviceAdapter);
            updateServices(serviceAdapter, accountChoice.get());
        } else {
            serviceAdapter = null;
        }
        final MaterialAlertDialogBuilder builder =
                new MaterialAlertDialogBuilder(requireActivity())
                        .setTitle(
                                switch (mode) {
                                    case CHAT -> R.string.start_chat;
                                    case CHANNEL -> R.string.new_chat_join_channel;
                                })
                        .setView(binding.getRoot())
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(
                                mode == Mode.CHANNEL ? R.string.new_chat_check : R.string.new_chat_open,
                                null);
        final AlertDialog dialog = builder.create();
        final String input = requireArguments().getString(INPUT);
        if (input != null) {
            requireArguments().remove(INPUT);
            binding.address.setText(input);
            if (requireArguments().getBoolean(SCANNED)) {
                scannedInput = input.trim();
            }
        }
        dialog.setOnShowListener(
                d -> {
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                            .setOnClickListener(v -> onPositive());
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(hasAccount);
                    if (scannedInput != null || invite() != null) {
                        open();
                    }
                });
        accountChoice.setOnChanged(
                picked -> {
                    if (serviceAdapter != null) {
                        updateServices(serviceAdapter, picked);
                    }
                    resetPreview();
                    final Button positive = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
                    if (positive != null) {
                        positive.setEnabled(true);
                    }
                });
        final TextView.OnEditorActionListener go =
                (v, actionId, event) -> {
                    onPositive();
                    return true;
                };
        binding.address.setOnEditorActionListener(go);
        binding.password.setOnEditorActionListener(go);
        binding.address.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

                    @Override
                    public void onTextChanged(CharSequence s, int a, int b, int c) {
                        resetPreview();
                    }

                    @Override
                    public void afterTextChanged(Editable s) {}
                });
        binding.addressLayout.setEndIconOnClickListener(v -> scan());
        binding.openAnyway.setOnClickListener(v -> openAnyway());
        if (invite() != null) {
            binding.address.setEnabled(false);
            binding.addressLayout.setEndIconVisible(false);
        }
        return dialog;
    }

    private void scan() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            scanQrCode.launch(null);
        } else {
            requestCamera.launch(Manifest.permission.CAMERA);
        }
    }

    private void scanned(final String code) {
        if (code == null || binding == null) {
            return;
        }
        BisatLog.d("new_chat_scanned");
        scannedInput = code.trim();
        binding.address.setText(code);
        open();
    }

    @Nullable
    private String invite() {
        return requireArguments().getString(INVITE);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        accountChoice = null;
        super.onDestroyView();
    }

    private void open() {
        final var activity = (XmppActivity) requireActivity();
        if (resolving || activity.xmppConnectionService == null) {
            return;
        }
        final Account account = accountChoice.get();
        String input = CharSequences.nullToEmpty(binding.address.getText()).trim();
        if (mode == Mode.CHANNEL
                && !input.isEmpty()
                && !input.contains("@")
                && !input.contains(".")
                && account != null) {
            final Jid service =
                    account.getXmppConnection().getManager(MultiUserChatManager.class).getService();
            if (service != null) {
                input = input + "@" + service;
            }
        }
        inputScanned = input.equals(scannedInput);
        binding.addressLayout.setError(null);
        binding.passwordLayout.setError(null);
        binding.error.setVisibility(View.GONE);
        binding.openAnyway.setVisibility(View.GONE);
        binding.openPage.setVisibility(View.GONE);
        binding.roomInfo.setVisibility(View.GONE);
        unreachable = null;
        final Waiting w = waiting;
        if (w != null && w.account() == account && w.input().equals(input)) {
            final String password = CharSequences.nullToEmpty(binding.password.getText());
            if (password.isEmpty()) {
                binding.passwordLayout.setError(getString(R.string.new_chat_password_needed));
                return;
            }
            BisatLog.d("new_chat_password", "account", jid(account), "address", w.address().address());
            land(activity, account, w.address(), NewChatLanding.JOIN_ROOM, password);
            return;
        }
        waiting = null;
        binding.passwordLayout.setVisibility(View.GONE);
        final var parsed = ChatAddress.parse(input);
        final GlueError parseError = parsed.error();
        if (parseError != null && "invitePage".equals(parseError.code())) {
            BisatLog.d("new_chat_invite_page", "account", jid(account), "host", host(input));
        } else if (parseError != null) {
            BisatLog.d("new_chat_parse", "account", jid(account), "code", parseError.code());
            showError(parseError);
            return;
        } else {
            BisatLog.d(
                    "new_chat_parse",
                    "account",
                    jid(account),
                    "kind",
                    parsed.address().kind(),
                    "action",
                    parsed.address().action());
            if (NewChatLanding.of(parsed.address(), false, false) == NewChatLanding.REGISTER) {
                register(parsed.address());
                return;
            }
        }
        if (account == null) {
            return;
        }
        final String resolveInput = input;
        setResolving(true);
        account.getXmppConnection()
                .call(
                        "ResolveAddress",
                        glue -> glue.resolveAddress(resolveInput),
                        result ->
                                activity.runOnUiThread(
                                        () ->
                                                resolved(
                                                        account,
                                                        resolveInput,
                                                        parsed.address(),
                                                        ChatAddress.resolved(result))));
    }

    private void resolved(
            final Account account,
            final String input,
            @Nullable final ChatAddress parsed,
            final ChatAddress.Outcome outcome) {
        if (!isAdded() || binding == null) {
            BisatLog.d("new_chat_dropped", "account", jid(account), "reason", "closed");
            return;
        }
        setResolving(false);
        if (isStateSaved()) {
            BisatLog.d("new_chat_dropped", "account", jid(account), "reason", "stopped");
            return;
        }
        if (outcome.error() != null) {
            final boolean anyway =
                    invite() == null
                            && "notReachable".equals(outcome.error().code())
                            && parsed != null
                            && NewChatLanding.canOpenAnyway(parsed);
            BisatLog.d(
                    "new_chat_resolve",
                    "account",
                    jid(account),
                    "code",
                    outcome.error().code(),
                    "open_anyway",
                    anyway);
            showError(outcome.error());
            if (anyway) {
                unreachable = new Waiting(account, input, parsed);
                binding.openAnyway.setVisibility(View.VISIBLE);
            }
            if ("noInviteLink".equals(outcome.error().code())) {
                binding.openPage.setOnClickListener(v -> browse(requireContext(), input));
                binding.openPage.setVisibility(View.VISIBLE);
            }
            return;
        }
        final var activity = (XmppActivity) requireActivity();
        if (activity.xmppConnectionService == null) {
            BisatLog.d("new_chat_dropped", "account", jid(account), "reason", "no_service");
            return;
        }
        final ChatAddress a = outcome.address();
        if (invite() != null && !(ChatAddress.ROOM.equals(a.kind()) && a.room() != null)) {
            BisatLog.d("new_chat_invite_not_room", "account", jid(account), "kind", a.kind());
            binding.addressLayout.setError(getString(R.string.invite_not_room));
            return;
        }
        if (invite() != null && !a.room().exists()) {
            BisatLog.d("new_chat_invite_no_room", "account", jid(account));
            binding.addressLayout.setError(getString(R.string.invite_no_room));
            return;
        }
        if (ChatAddress.ROOM.equals(a.kind()) && a.room() != null) {
            preview = new Waiting(account, input, a);
            showPreview(a.room());
            return;
        }
        landOrAsk(activity, account, input, a);
    }

    private void landOrAsk(
            final XmppActivity activity,
            final Account account,
            final String input,
            final ChatAddress a) {
        final Jid jid = jidOrNull(a.address());
        boolean known = false;
        boolean hasPassword = !a.password().isEmpty();
        if (jid != null && ChatAddress.PERSON.equals(a.kind())) {
            known = known(account, jid);
        } else if (jid != null && ChatAddress.ROOM.equals(a.kind())) {
            final Bookmark bookmark = bookmarks(account).getBookmark(jid);
            hasPassword |= bookmark != null && bookmark.getPassword() != null;
        }
        final NewChatLanding landing =
                jid == null ? NewChatLanding.NOT_SUPPORTED : NewChatLanding.of(a, known, hasPassword);
        BisatLog.d(
                "new_chat_landing",
                "account",
                jid(account),
                "kind",
                a.kind(),
                "action",
                a.action(),
                "address",
                a.address(),
                "landing",
                landing);
        switch (landing) {
            case NOT_SUPPORTED ->
                    binding.addressLayout.setError(getString(R.string.new_chat_not_supported));
            case SERVER -> binding.addressLayout.setError(getString(R.string.new_chat_server));
            case UNKNOWN -> binding.addressLayout.setError(getString(R.string.new_chat_unknown));
            case REGISTER -> register(a);
            case ASK_PASSWORD -> {
                waiting = new Waiting(account, input, a);
                binding.passwordLayout.setVisibility(View.VISIBLE);
                binding.password.requestFocus();
                final var dialog = (AlertDialog) getDialog();
                if (dialog != null && dialog.getButton(DialogInterface.BUTTON_POSITIVE) != null) {
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE).setText(R.string.join);
                }
            }
            case CREATE_ROOM -> {
                dismiss();
                CreatePublicChannelDialog.newInstance(
                                jid(account), jid.getDomain().toString(), jid.getLocal())
                        .show(activity.getSupportFragmentManager(), "create_public_channel");
            }
            default -> land(activity, account, a, landing, null);
        }
    }

    private void onPositive() {
        if (preview != null) {
            joinOrCreate();
        } else {
            open();
        }
    }

    private void showPreview(final ChatAddress.Room room) {
        final boolean exists = room.exists();
        binding.roomInfoTitle.setText(
                exists ? R.string.new_chat_room_found : R.string.new_chat_name_available);
        if (exists) {
            setOrHide(binding.roomName, room.name());
            if (room.occupants() >= 0) {
                binding.roomParticipants.setVisibility(View.VISIBLE);
                binding.roomParticipants.setText(
                        getString(R.string.new_chat_participants, room.occupants()));
            } else {
                binding.roomParticipants.setVisibility(View.GONE);
            }
            setOrHide(binding.roomDescription, room.description());
            setOrHide(binding.roomSubject, room.subject());
        } else {
            binding.roomName.setVisibility(View.GONE);
            binding.roomParticipants.setVisibility(View.GONE);
            binding.roomDescription.setVisibility(View.GONE);
            binding.roomSubject.setVisibility(View.GONE);
        }
        binding.roomInfo.setVisibility(View.VISIBLE);
        final var dialog = (AlertDialog) getDialog();
        if (dialog != null) {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                    .setText(exists ? R.string.join : R.string.create);
        }
    }

    private static void setOrHide(final TextView view, final String text) {
        if (text.isEmpty()) {
            view.setVisibility(View.GONE);
        } else {
            view.setText(text);
            view.setVisibility(View.VISIBLE);
        }
    }

    private void joinOrCreate() {
        final Waiting p = preview;
        final var activity = (XmppActivity) requireActivity();
        if (p == null || activity.xmppConnectionService == null) {
            return;
        }
        resetPreview();
        final ChatAddress a = p.address();
        final ChatAddress.Room room = a.room();
        if (invite() != null) {
            dismiss();
            ((InvitesActivity) activity).joinInvite(invite());
            return;
        }
        if (room != null && room.exists()) {
            landOrAsk(activity, p.account(), p.input(), a);
            return;
        }
        final Jid jid = jidOrNull(a.address());
        if (jid == null) {
            return;
        }
        dismiss();
        activity.onCreatePublicChannel(p.account(), jid.getLocal(), jid);
    }

    private void resetPreview() {
        preview = null;
        binding.roomInfo.setVisibility(View.GONE);
        final var dialog = (AlertDialog) getDialog();
        if (dialog != null) {
            final Button positive = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            if (positive != null) {
                positive.setText(mode == Mode.CHANNEL ? R.string.new_chat_check : R.string.new_chat_open);
            }
        }
    }

    private void register(final ChatAddress a) {
        final Jid jid = jidOrNull(a.address());
        if (jid == null) {
            binding.addressLayout.setError(getString(R.string.new_chat_not_supported));
            return;
        }
        BisatLog.d(
                "new_chat_register",
                "domain",
                jid.getDomain(),
                "preauth_dropped",
                !a.preauth().isEmpty());
        dismiss();
        startActivity(registerIntent(requireContext(), jid));
    }

    static Intent registerIntent(final Context context, final Jid jid) {
        return new Intent(context, CreateAccountActivity.class)
                .putExtra(CreateAccountActivity.EXTRA_DOMAIN, jid.getDomain().toString());
    }

    private void openAnyway() {
        final var activity = (XmppActivity) requireActivity();
        final Waiting w = unreachable;
        if (w == null || resolving || activity.xmppConnectionService == null) {
            return;
        }
        final String input = CharSequences.nullToEmpty(binding.address.getText()).trim();
        if (w.account() != accountChoice.get() || !w.input().equals(input)) {
            open();
            return;
        }
        final Jid jid = Jid.of(w.address().address());
        final NewChatLanding landing =
                known(w.account(), jid) ? NewChatLanding.OPEN_CHAT : NewChatLanding.ADD_CONTACT;
        BisatLog.d(
                "new_chat_open_anyway",
                "account",
                jid(w.account()),
                "address",
                w.address().address(),
                "landing",
                landing);
        land(activity, w.account(), w.address(), landing, null);
    }

    private void land(
            final XmppActivity activity,
            final Account account,
            final ChatAddress a,
            final NewChatLanding landing,
            final String typedPassword) {
        final XmppConnectionService service = activity.xmppConnectionService;
        final Jid jid = Jid.of(a.address());
        final Conversation conversation;
        if (landing == NewChatLanding.JOIN_ROOM) {
            final String password = a.password().isEmpty() ? typedPassword : a.password();
            final Bookmark existing = bookmarks(account).getBookmark(jid);
            if (existing != null && password == null) {
                dismiss();
                activity.openConversationsForBookmark(existing);
                return;
            }
            if (existing == null) {
                service.createBookmark(
                        account,
                        ImmutableBookmark.builder()
                                .account(account)
                                .address(jid)
                                .nick(Bookmark.nickOfAddress(account, jid))
                                .isAutoJoin(true)
                                .password(password)
                                .build());
            }
            if (password == null) {
                conversation = service.findOrCreateConversation(account, jid, true, true, true);
            } else {
                conversation = service.findOrCreateConversation(account, jid, true, false, false);
                service.providePasswordForMuc(conversation, password);
            }
        } else {
            final Contact contact = account.getRoster().getContact(jid);
            if (landing == NewChatLanding.ADD_CONTACT) {
                if (!a.name().isEmpty()) {
                    contact.setServerName(a.name());
                }
                service.createContact(contact, Strings.emptyToNull(a.preauth()));
            }
            if (!a.omemo().isEmpty() && inputScanned) {
                BisatLog.d(
                        "new_chat_fingerprints", "account", jid(account), "count", a.omemo().size());
                service.verifyFingerprints(
                        account,
                        jid,
                        a.omemo(),
                        outcome -> activity.runOnUiThread(() -> activity.toastVerify(outcome)));
            }
            conversation =
                    service.findOrCreateConversation(account, contact.getAddress(), false, true);
        }
        dismiss();
        activity.switchToConversationDoNotAppend(conversation, Strings.emptyToNull(a.body()));
    }

    private static boolean known(final Account account, final Jid jid) {
        final Contact contact = account.getRoster().getContact(jid);
        return contact.showInRoster() || contact.isSelf();
    }

    private void setResolving(final boolean on) {
        resolving = on;
        binding.progress.setVisibility(on ? View.VISIBLE : View.GONE);
        final var dialog = (AlertDialog) getDialog();
        if (dialog != null) {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(!on);
        }
    }

    private void showError(final GlueError error) {
        final String text = describe(requireContext(), error);
        if ("invalidArgument".equals(error.code())) {
            binding.addressLayout.setError(text);
        } else {
            binding.error.setText(text);
            binding.error.setVisibility(View.VISIBLE);
        }
    }

    static String describe(final Context context, final GlueError error) {
        return switch (error.code()) {
            case "invalidArgument" -> context.getString(R.string.invalid_jid);
            case "timeout" -> context.getString(R.string.new_chat_timeout);
            case "notReachable" -> context.getString(R.string.new_chat_not_reachable);
            case "notConnected" -> context.getString(R.string.not_connected_try_again);
            case "noInviteLink" -> context.getString(R.string.new_chat_no_invite_link);
            case "proxy", "net" ->
                    context.getString(
                            RegisterHandler.stateFor(context, error.code()).getReadableId());
            default -> {
                if (!error.text().isEmpty()) {
                    yield error.text();
                }
                yield error.serverText().isEmpty() ? error.toString() : error.serverText();
            }
        };
    }

    static void browse(final Context context, final String link) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)));
        } catch (final ActivityNotFoundException e) {
            Toast.makeText(context, R.string.no_application_found_to_open_link, Toast.LENGTH_SHORT)
                    .show();
        }
    }

    static String host(final String link) {
        return Strings.nullToEmpty(Uri.parse(link).getHost());
    }

    private static void updateServices(final RoomServiceAdapter adapter, final Account account) {
        if (account == null) {
            adapter.setServices(List.of());
            return;
        }
        final var manager = account.getXmppConnection().getManager(MultiUserChatManager.class);
        adapter.setServices(manager.getServices().stream().map(Jid::toString).toList());
    }

    private static BookmarkManager bookmarks(final Account account) {
        return account.getXmppConnection().getManager(BookmarkManager.class);
    }

    static Jid jidOrNull(final String address) {
        if (address.isEmpty()) {
            return null;
        }
        try {
            return Jid.of(address);
        } catch (final IllegalArgumentException e) {
            BisatLog.w("new_chat_jid_bad");
            return null;
        }
    }

    private static String jid(final Account account) {
        if (account == null) {
            return "none";
        }
        return account.getJid().asBareJid().toString();
    }
}
