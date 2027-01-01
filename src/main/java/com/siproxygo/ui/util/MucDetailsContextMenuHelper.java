package com.siproxygo.ui.util;

import android.app.Activity;
import android.util.Log;
import android.view.ContextMenu;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;
import android.widget.RadioButton;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.databinding.DialogMucAccessRoleBinding;
import com.siproxygo.databinding.DialogMucKickBinding;
import com.siproxygo.databinding.DialogMucUserBanBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.MucOptions.User;
import com.siproxygo.ui.ConferenceDetailsActivity;
import com.siproxygo.ui.ConversationFragment;
import com.siproxygo.ui.ConversationsActivity;
import com.siproxygo.ui.XmppActivity;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.ModerationManager;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import com.siproxygo.android.xmpp.model.muc.Affiliation;
import com.siproxygo.android.xmpp.model.muc.Role;
import java.util.Collections;
import java.util.Set;

public final class MucDetailsContextMenuHelper {

    public static void onCreateContextMenu(ContextMenu menu, View v) {
        final XmppActivity activity = XmppActivity.find(v);
        final Object tag = v.getTag();
        if (tag instanceof User user && activity != null) {
            activity.getMenuInflater().inflate(R.menu.muc_details_context, menu);
            menu.setHeaderTitle(user.getDisplayName());
            MucDetailsContextMenuHelper.configureMucDetailsContextMenu(activity, menu, user);
        }
    }

    public static void configureMucDetailsContextMenu(
            final Activity activity, final Menu menu, final User user) {
        final var mucOptions = user.getMucOptions();
        final var sendPrivateMessage = menu.findItem(R.id.send_private_message);
        sendPrivateMessage.setVisible(true);
        sendPrivateMessage.setEnabled(mucOptions.allowPm() && user.ranks(Role.VISITOR));

        final var self = mucOptions.getSelf();
        final var accessRole = menu.findItem(R.id.access_role);
        final var hasAffiliationChoice =
                !MucAccessRules.settableAffiliations(self, user).isEmpty();
        final var hasRoleChoice =
                user.getRole() != Role.NONE
                        && !MucAccessRules.settableRoles(self, user).isEmpty();
        accessRole.setVisible(
                !user.realJidMatchesAccount() && (hasAffiliationChoice || hasRoleChoice));

        final var hasRealJid = user.getRealJid() != null;
        final var showContactDetails = menu.findItem(R.id.action_contact_details);
        final var startConversation = menu.findItem(R.id.start_conversation);
        showContactDetails.setVisible(true);
        showContactDetails.setEnabled(hasRealJid);
        if (user.realJidMatchesAccount()) {
            showContactDetails.setTitle(R.string.account_details);
        } else {
            showContactDetails.setTitle(R.string.show_contact);
            startConversation.setVisible(true);
            startConversation.setEnabled(hasRealJid);
        }

        if (!hasRealJid) {
            return;
        }
        final var showAllOptions = activity instanceof ConferenceDetailsActivity;
        final var invite = menu.findItem(R.id.invite);
        if (showAllOptions && user.getRole() == Role.NONE) {
            invite.setVisible(true);
        }
        final var kickBan = menu.findItem(R.id.kick_ban);
        final var kick = menu.findItem(R.id.kick);
        final var ban = menu.findItem(R.id.ban);
        final var mayKick = MucAccessRules.mayKick(self, user);
        final var mayBan = MucAccessRules.mayBan(self, user);
        kick.setVisible(mayKick);
        ban.setVisible(mayBan);
        kickBan.setVisible(mayKick || mayBan);
    }

    public static boolean onContextItemSelected(
            final MenuItem item, final User user, final XmppActivity activity) {
        Log.d(Config.LOGTAG, "occupant id of " + user.getFullJid() + ": " + user.getOccupantId());
        return onContextItemSelected(item, user, activity, null);
    }

    public static boolean onContextItemSelected(
            final MenuItem item, User user, final XmppActivity activity, final String fingerprint) {
        final Conversation conversation = user.getConversation();
        Jid jid = user.getRealJid();
        final int itemId = item.getItemId();
        if (itemId == R.id.action_contact_details) {
            final Jid realJid = user.getRealJid();
            final Account account = conversation.getAccount();
            final Contact contact =
                    realJid == null ? null : account.getRoster().getContact(realJid);
            if (contact != null) {
                if (contact.isSelf()) {
                    activity.switchToAccount(account);
                } else {
                    activity.switchToContactDetails(contact, fingerprint);
                }
            }
            return true;
        } else if (itemId == R.id.start_conversation) {
            startConversation(user, activity);
            return true;
        } else if (itemId == R.id.access_role) {
            showAccessRoleDialog(activity, user);
            return true;
        } else if (itemId == R.id.kick) {
            showKickDialog(user, activity);
            return true;
        } else if (itemId == R.id.ban) {
            showBanDialog(user, activity);
            return true;
        } else if (itemId == R.id.send_private_message) {
            if (activity instanceof ConversationsActivity) {
                ConversationFragment conversationFragment = ConversationFragment.get(activity);
                if (conversationFragment != null) {
                    conversationFragment.privateMessageWith(user.getFullJid());
                    return true;
                }
            }
            activity.privateMsgInMuc(conversation, user.resource());
            return true;
        } else if (itemId == R.id.invite) {
            activity.inviteToRoom(conversation, jid);
            return true;
        } else {
            return false;
        }
    }

    private static void changeAffiliationInConference(
            final XmppActivity activity,
            final Conversation conversation,
            final Jid user,
            final Affiliation affiliation,
            final String reason) {
        final var account = conversation.getAccount();
        final var future =
                account.getXmppConnection()
                        .getManager(MultiUserChatManager.class)
                        .setAffiliation(conversation, affiliation, user, reason);
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(Void result) {
                        activity.refreshUi();
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Log.d(Config.LOGTAG, "could not change affiliation", t);
                        Toast.makeText(
                                        activity,
                                        R.string.could_not_change_rights,
                                        Toast.LENGTH_LONG)
                                .show();
                    }
                },
                ContextCompat.getMainExecutor(activity));
    }

    private static void showAccessRoleDialog(final XmppActivity activity, final User user) {
        final var self = user.getMucOptions().getSelf();
        final var showAccess = user.getRealJid() != null;
        final var showRole = user.getRole() != Role.NONE;
        final var settableAffiliations = MucAccessRules.settableAffiliations(self, user);
        final var settableRoles =
                showRole ? MucAccessRules.settableRoles(self, user) : Set.<Role>of();
        final DialogMucAccessRoleBinding binding =
                DataBindingUtil.inflate(
                        activity.getLayoutInflater(), R.layout.dialog_muc_access_role, null, false);
        binding.accessLabel.setVisibility(showAccess ? View.VISIBLE : View.GONE);
        binding.accessGroup.setVisibility(showAccess ? View.VISIBLE : View.GONE);
        binding.accessDivider.setVisibility(showAccess && showRole ? View.VISIBLE : View.GONE);
        if (showAccess) {
            setAffiliationOption(binding.accessOwner, Affiliation.OWNER, user, settableAffiliations);
            setAffiliationOption(binding.accessAdmin, Affiliation.ADMIN, user, settableAffiliations);
            setAffiliationOption(
                    binding.accessMember, Affiliation.MEMBER, user, settableAffiliations);
            setAffiliationOption(binding.accessNone, Affiliation.NONE, user, settableAffiliations);
        }
        binding.roleLabel.setVisibility(showRole ? View.VISIBLE : View.GONE);
        binding.roleGroup.setVisibility(showRole ? View.VISIBLE : View.GONE);
        if (showRole) {
            setRoleOption(binding.roleModerator, Role.MODERATOR, user, settableRoles);
            setRoleOption(binding.roleParticipant, Role.PARTICIPANT, user, settableRoles);
            setRoleOption(binding.roleVisitor, Role.VISITOR, user, settableRoles);
        }
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity);
        builder.setTitle(R.string.access_role);
        builder.setView(binding.getRoot());
        builder.setNegativeButton(R.string.cancel, null);
        builder.setPositiveButton(
                R.string.apply,
                (dialog, which) -> {
                    final var newAffiliation =
                            showAccess
                                    ? checkedAffiliation(binding, user.getAffiliation())
                                    : user.getAffiliation();
                    final var newRole =
                            showRole ? checkedRole(binding, user.getRole()) : user.getRole();
                    applyAccessRole(activity, user, newAffiliation, newRole);
                });
        builder.create().show();
    }

    private static void setAffiliationOption(
            final RadioButton button,
            final Affiliation affiliation,
            final User user,
            final Set<Affiliation> settable) {
        button.setChecked(user.getAffiliation() == affiliation);
        button.setEnabled(settable.contains(affiliation));
    }

    private static void setRoleOption(
            final RadioButton button, final Role role, final User user, final Set<Role> settable) {
        button.setChecked(user.getRole() == role);
        button.setEnabled(settable.contains(role));
    }

    private static Affiliation checkedAffiliation(
            final DialogMucAccessRoleBinding binding, final Affiliation fallback) {
        final int id = binding.accessGroup.getCheckedRadioButtonId();
        if (id == R.id.access_owner) {
            return Affiliation.OWNER;
        } else if (id == R.id.access_admin) {
            return Affiliation.ADMIN;
        } else if (id == R.id.access_member) {
            return Affiliation.MEMBER;
        } else if (id == R.id.access_none) {
            return Affiliation.NONE;
        }
        return fallback;
    }

    private static Role checkedRole(final DialogMucAccessRoleBinding binding, final Role fallback) {
        final int id = binding.roleGroup.getCheckedRadioButtonId();
        if (id == R.id.role_moderator) {
            return Role.MODERATOR;
        } else if (id == R.id.role_participant) {
            return Role.PARTICIPANT;
        } else if (id == R.id.role_visitor) {
            return Role.VISITOR;
        }
        return fallback;
    }

    private static void applyAccessRole(
            final XmppActivity activity,
            final User user,
            final Affiliation newAffiliation,
            final Role newRole) {
        final Conversation conversation = user.getConversation();
        if (newAffiliation != user.getAffiliation()) {
            changeAffiliationInConference(
                    activity, conversation, user.getRealJid(), newAffiliation, "");
        }
        if (newRole != user.getRole()) {
            changeRoleInConference(activity, conversation, user.resource(), newRole, "");
        }
    }

    private static void changeRoleInConference(
            final XmppActivity activity,
            final Conversation conversation,
            final String nick,
            final Role role,
            final String reason) {
        final var account = conversation.getAccount();
        final var future =
                account.getXmppConnection()
                        .getManager(MultiUserChatManager.class)
                        .setRole(conversation.getAddress().asBareJid(), role, nick, reason);
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(Void result) {
                        activity.refreshUi();
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Log.d(Config.LOGTAG, "could not change role", t);
                        Toast.makeText(
                                        activity,
                                        R.string.could_not_change_rights,
                                        Toast.LENGTH_LONG)
                                .show();
                    }
                },
                ContextCompat.getMainExecutor(activity));
    }

    private static void showKickDialog(final User user, final XmppActivity activity) {
        final DialogMucKickBinding binding =
                DataBindingUtil.inflate(
                        activity.getLayoutInflater(), R.layout.dialog_muc_kick, null, false);
        binding.jid.setText(user.getDisplayName());
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity);
        builder.setTitle(R.string.kick);
        builder.setView(binding.getRoot());
        builder.setNegativeButton(R.string.cancel, null);
        builder.setPositiveButton(
                R.string.kick,
                (dialog, which) -> {
                    final var reason =
                            String.valueOf(binding.reason.getText()).trim();
                    changeRoleInConference(
                            activity, user.getConversation(), user.resource(), Role.NONE, reason);
                });
        builder.create().show();
    }

    private static void showBanDialog(final User user, final XmppActivity activity) {
        final var mucOptions = user.getMucOptions();
        final Conversation conversation = mucOptions.getConversation();
        final var messages =
                conversation.findMessagesWithOccupantIdOrRealJid(
                        user.getRealJid(), user.getOccupantId());
        final DialogMucUserBanBinding binding =
                DataBindingUtil.inflate(
                        activity.getLayoutInflater(), R.layout.dialog_muc_user_ban, null, false);
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity);
        builder.setTitle(R.string.ban);
        if (!mucOptions.isPrivateAndNonAnonymous()
                && mucOptions.moderation()
                && !messages.isEmpty()) {
            binding.deleteMessage.setText(
                    activity.getResources()
                            .getQuantityString(
                                    R.plurals.delete_n_messages, messages.size(), messages.size()));
        } else {
            binding.deleteMessage.setVisibility(View.GONE);
        }
        binding.jid.setText(user.getRealJid().asBareJid().toString());
        builder.setView(binding.getRoot());
        builder.setNegativeButton(R.string.cancel, null);
        builder.setPositiveButton(
                R.string.ban,
                (dialog, which) -> {
                    final var reason = String.valueOf(binding.reason.getText()).trim();
                    if (!mucOptions.isPrivateAndNonAnonymous()
                            && mucOptions.moderation()
                            && binding.deleteMessage.isChecked()) {
                        banUser(activity, user, messages, reason);
                    } else {
                        banUser(activity, user, Collections.emptySet(), reason);
                    }
                });
        builder.create().show();
    }

    private static void banUser(
            final XmppActivity activity,
            final User user,
            final Set<Message> messages,
            final String reason) {
        final var account = user.getAccount();
        final var conversation = user.getConversation();
        final var future =
                account.getXmppConnection()
                        .getManager(MultiUserChatManager.class)
                        .setAffiliation(conversation, Affiliation.OUTCAST, user.getRealJid(), reason);
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(Void result) {
                        final var moderation =
                                account.getXmppConnection().getManager(ModerationManager.class);
                        for (final var message : messages) {
                            moderation.moderate(message);
                        }
                        activity.refreshUi();
                    }

                    @Override
                    public void onFailure(Throwable t) {
                        Log.d(Config.LOGTAG, "could not change affiliation", t);
                        Toast.makeText(
                                        activity,
                                        R.string.could_not_change_rights,
                                        Toast.LENGTH_LONG)
                                .show();
                    }
                },
                ContextCompat.getMainExecutor(activity));
    }

    private static void startConversation(final User user, final XmppActivity activity) {
        if (user.getRealJid() != null) {
            Conversation newConversation =
                    activity.xmppConnectionService.findOrCreateConversation(
                            user.getAccount(), user.getRealJid().asBareJid(), false, true);
            activity.switchToConversation(newConversation);
        }
    }
}
