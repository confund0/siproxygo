package com.siproxygo.ui;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.provider.ContactsContract.CommonDataKinds;
import android.provider.ContactsContract.Contacts;
import android.provider.ContactsContract.Intents;
import android.provider.Settings;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.CompoundButton.OnCheckedChangeListener;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayoutMediator;
import de.gultsch.common.MiniUri;
import com.siproxygo.AppSettings;
import com.siproxygo.R;
import com.siproxygo.crypto.axolotl.AxolotlService;
import com.siproxygo.databinding.ActivityContactDetailsBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.services.QuickConversationsService;
import com.siproxygo.services.XmppConnectionService.OnAccountUpdate;
import com.siproxygo.services.XmppConnectionService.OnRosterUpdate;
import com.siproxygo.ui.util.AvatarWorkerTask;
import com.siproxygo.ui.util.JidDialog;
import com.siproxygo.ui.util.MenuDoubleTabUtil;
import com.siproxygo.utils.IrregularUnicodeDetector;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.OnKeyStatusUpdated;
import com.siproxygo.xmpp.OnUpdateBlocklist;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.BlockingManager;
import com.siproxygo.xmpp.manager.PresenceManager;
import com.siproxygo.xmpp.manager.RosterManager;

public class ContactDetailsActivity extends OmemoActivity
        implements OnAccountUpdate, OnRosterUpdate, OnUpdateBlocklist, OnKeyStatusUpdated {
    public static final String ACTION_VIEW_CONTACT = "view_contact";
    private static final int OMEMO_TAB = 1;
    private static final int PGP_TAB = 2;
    private static final int MEDIA_TAB = 3;
    private final int REQUEST_SYNC_CONTACTS = 0x28cf;
    ActivityContactDetailsBinding binding;

    private Contact contact;
    private final DialogInterface.OnClickListener removeFromRoster =
            new DialogInterface.OnClickListener() {

                @Override
                public void onClick(DialogInterface dialog, int which) {
                    xmppConnectionService.deleteContactOnServer(contact);
                }
            };
    private final OnCheckedChangeListener mOnSendCheckedChange =
            new OnCheckedChangeListener() {

                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    if (isChecked) {
                        if (contact.getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST)) {
                            contact.resetOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST);
                            contact.getAccount()
                                    .getXmppConnection()
                                    .getManager(PresenceManager.class)
                                    .subscribed(contact.getAddress().asBareJid());
                        } else {
                            contact.setOption(Contact.Options.PREEMPTIVE_GRANT);
                        }
                    } else {
                        contact.resetOption(Contact.Options.PREEMPTIVE_GRANT);
                        final var connection = contact.getAccount().getXmppConnection();
                        connection
                                .getManager(PresenceManager.class)
                                .unsubscribed(contact.getAddress().asBareJid());
                    }
                }
            };
    private final OnCheckedChangeListener mOnReceiveCheckedChange =
            new OnCheckedChangeListener() {

                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    final var connection = contact.getAccount().getXmppConnection();
                    if (isChecked) {
                        connection
                                .getManager(PresenceManager.class)
                                .subscribe(contact.getAddress().asBareJid());
                    } else {
                        connection
                                .getManager(PresenceManager.class)
                                .unsubscribe(contact.getAddress().asBareJid());
                    }
                }
            };
    private Jid accountJid;
    private Jid contactJid;
    private boolean showDynamicTags = false;
    private boolean showLastSeen = false;
    private boolean showInactiveOmemo = false;
    private String messageFingerprint;

    private void checkContactPermissionAndShowAddDialog() {
        if (hasContactsPermission()) {
            showAddToPhoneBookDialog();
        } else if (QuickConversationsService.isContactListIntegration(this)) {
            requestPermissions(
                    new String[] {Manifest.permission.READ_CONTACTS}, REQUEST_SYNC_CONTACTS);
        }
    }

    private boolean hasContactsPermission() {
        if (QuickConversationsService.isContactListIntegration(this)) {
            return checkSelfPermission(Manifest.permission.READ_CONTACTS)
                    == PackageManager.PERMISSION_GRANTED;
        } else {
            return true;
        }
    }

    private void showAddToPhoneBookDialog() {
        final Jid jid = contact.getAddress();
        final String value = jid.toString();
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(getString(R.string.save_to_contact));
        builder.setMessage(getString(R.string.add_phone_book_text, value));
        builder.setNegativeButton(getString(R.string.cancel), null);
        builder.setPositiveButton(
                getString(R.string.add),
                (dialog, which) -> {
                    final Intent intent = new Intent(Intent.ACTION_INSERT_OR_EDIT);
                    intent.setType(Contacts.CONTENT_ITEM_TYPE);
                    intent.putExtra(Intents.Insert.IM_HANDLE, value);
                    intent.putExtra(
                            Intents.Insert.IM_PROTOCOL, CommonDataKinds.Im.PROTOCOL_JABBER);
                    intent.putExtra("finishActivityOnSaveCompleted", true);
                    try {
                        startActivityForResult(intent, 0);
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(
                                        ContactDetailsActivity.this,
                                        R.string.no_application_found_to_view_contact,
                                        Toast.LENGTH_SHORT)
                                .show();
                    }
                });
        builder.create().show();
    }

    @Override
    public void onRosterUpdate() {
        refreshUi();
    }

    @Override
    public void onAccountUpdate() {
        refreshUi();
    }

    @Override
    public void OnUpdateBlocklist(final Status status) {
        refreshUi();
    }

    @Override
    protected void refreshUiReal() {
        invalidateOptionsMenu();
        updateView();
    }

    @Override
    protected MiniUri getShareableUri(final boolean http) {
        final var uri = new MiniUri.Xmpp(contact.getAddress());
        return http ? uri.asInvitationUri() : uri;
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        showInactiveOmemo =
                savedInstanceState != null
                        && savedInstanceState.getBoolean("show_inactive_omemo", false);
        if (getIntent().getAction().equals(ACTION_VIEW_CONTACT)) {
            try {
                this.accountJid = Jid.of(getIntent().getExtras().getString(EXTRA_ACCOUNT));
            } catch (final IllegalArgumentException ignored) {
            }
            try {
                this.contactJid = Jid.of(getIntent().getExtras().getString("contact"));
            } catch (final IllegalArgumentException ignored) {
            }
        }
        this.messageFingerprint = getIntent().getStringExtra("fingerprint");
        this.binding = DataBindingUtil.setContentView(this, R.layout.activity_contact_details);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());

        setSupportActionBar(binding.toolbar);
        configureActionBar(getSupportActionBar());
        binding.viewPager.setAdapter(new ContactTabAdapter(this));
        new TabLayoutMediator(
                        binding.tabLayout,
                        binding.viewPager,
                        true,
                        false,
                        (tab, position) ->
                                tab.setText(
                                        switch (position) {
                                            case MEDIA_TAB -> R.string.room_tab_media;
                                            case OMEMO_TAB -> R.string.room_tab_omemo;
                                            case PGP_TAB -> R.string.contact_tab_pgp;
                                            default -> R.string.room_tab_info;
                                        }))
                .attach();
    }

    private static final class ContactTabAdapter extends FragmentStateAdapter {

        private final ContactDetailsActivity activity;

        ContactTabAdapter(@NonNull final ContactDetailsActivity activity) {
            super(activity);
            this.activity = activity;
        }

        @NonNull
        @Override
        public Fragment createFragment(final int position) {
            return switch (position) {
                case MEDIA_TAB -> mediaFragment(activity);
                case OMEMO_TAB -> new ContactOmemoFragment();
                case PGP_TAB -> new ContactPgpFragment();
                default -> new ContactBasicFragment();
            };
        }

        private static Fragment mediaFragment(final ContactDetailsActivity activity) {
            final Contact contact = activity.getContact();
            return contact == null
                    ? new MediaGalleryFragment()
                    : MediaGalleryFragment.of(
                            contact.getAccount().getUuid(),
                            contact.getAddress(),
                            contact.getDisplayName());
        }

        @Override
        public int getItemCount() {
            return 4;
        }
    }

    @Override
    public void onSaveInstanceState(final Bundle savedInstanceState) {
        savedInstanceState.putBoolean("show_inactive_omemo", showInactiveOmemo);
        super.onSaveInstanceState(savedInstanceState);
    }

    @Override
    public void onStart() {
        super.onStart();
        final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(this);
        this.showDynamicTags = preferences.getBoolean(AppSettings.SHOW_DYNAMIC_TAGS, false);
        this.showLastSeen = preferences.getBoolean("last_activity", false);
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (grantResults.length == 0) {
            return;
        }
        if (requestCode == REQUEST_SYNC_CONTACTS && xmppConnectionServiceBound) {
            if (grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                showAddToPhoneBookDialog();
                xmppConnectionService.loadPhoneContacts();
                xmppConnectionService.startContactObserver();
            } else {
                showRedirectToAppSettings();
            }
        }
    }

    private void showRedirectToAppSettings() {
        final var dialogBuilder = new MaterialAlertDialogBuilder(this);
        dialogBuilder.setTitle(R.string.save_to_contact);
        dialogBuilder.setMessage(
                getString(R.string.no_contacts_permission, getString(R.string.app_name)));
        dialogBuilder.setPositiveButton(
                R.string.continue_btn,
                (d, w) -> {
                    Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    Uri uri = Uri.fromParts("package", getPackageName(), null);
                    intent.setData(uri);
                    startActivity(intent);
                });
        dialogBuilder.setNegativeButton(R.string.cancel, null);
        dialogBuilder.create().show();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem menuItem) {
        if (MenuDoubleTabUtil.shouldIgnoreTap()) {
            return false;
        }
        final int itemId = menuItem.getItemId();
        if (itemId == android.R.id.home) {
            finish();
            return true;
        } else if (itemId == R.id.action_share_http) {
            shareLink(true);
            return true;
        } else if (itemId == R.id.action_share_uri) {
            shareLink(false);
            return true;
        } else if (itemId == R.id.action_delete_contact) {
            final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
            builder.setNegativeButton(getString(R.string.cancel), null);
            builder.setTitle(getString(R.string.action_delete_contact))
                    .setMessage(
                            JidDialog.style(
                                    this,
                                    R.string.remove_contact_text,
                                    contact.getAddress().toString()))
                    .setPositiveButton(getString(R.string.delete), removeFromRoster)
                    .create()
                    .show();
            return true;
        } else if (itemId == R.id.action_edit_contact) {
            final Uri systemAccount = contact.getSystemAccount();
            if (systemAccount == null) {
                quickEdit(
                        contact.getServerName(),
                        R.string.contact_name,
                        value -> {
                            contact.setServerName(value);
                            final var connection = contact.getAccount().getXmppConnection();
                            connection.getManager(RosterManager.class).addRosterItem(contact, null);
                            updateView();
                            return null;
                        },
                        true);
            } else {
                Intent intent = new Intent(Intent.ACTION_EDIT);
                intent.setDataAndType(systemAccount, Contacts.CONTENT_ITEM_TYPE);
                intent.putExtra("finishActivityOnSaveCompleted", true);
                try {
                    startActivity(intent);
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(
                                    ContactDetailsActivity.this,
                                    R.string.no_application_found_to_view_contact,
                                    Toast.LENGTH_SHORT)
                            .show();
                }
            }
            return true;
        } else if (itemId == R.id.action_block || itemId == R.id.action_unblock) {
            BlockContactDialog.show(this, contact);
            return true;
        } else if (itemId == R.id.action_custom_notifications) {
            configureCustomNotifications(contact);
            return true;
        } else {
            return super.onOptionsItemSelected(menuItem);
        }
    }

    private void configureCustomNotifications(final Contact contact) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return;
        }
        final var shortcut = xmppConnectionService.getShortcutService().getShortcutInfo(contact);
        configureCustomNotification(shortcut);
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.contact_details, menu);
        final MenuItem block = menu.findItem(R.id.action_block);
        final MenuItem unblock = menu.findItem(R.id.action_unblock);
        final MenuItem edit = menu.findItem(R.id.action_edit_contact);
        final MenuItem delete = menu.findItem(R.id.action_delete_contact);
        final MenuItem customNotifications = menu.findItem(R.id.action_custom_notifications);
        customNotifications.setVisible(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R);
        if (contact == null) {
            return true;
        }
        final XmppConnection connection = contact.getAccount().getXmppConnection();
        if (connection != null && connection.getManager(BlockingManager.class).hasFeature()) {
            if (this.contact.isBlocked()) {
                block.setVisible(false);
            } else {
                unblock.setVisible(false);
            }
        } else {
            unblock.setVisible(false);
            block.setVisible(false);
        }
        if (!contact.showInRoster()) {
            edit.setVisible(false);
            delete.setVisible(false);
        }
        return super.onCreateOptionsMenu(menu);
    }

    private void updateView() {
        if (contact == null) {
            return;
        }
        invalidateOptionsMenu();
        setTitle(contact.getDisplayName());
        for (final Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof ContactBasicFragment basicFragment) {
                basicFragment.refresh(contact);
            } else if (fragment instanceof ContactOmemoFragment omemoFragment) {
                omemoFragment.refresh(contact);
            } else if (fragment instanceof ContactPgpFragment pgpFragment) {
                pgpFragment.refresh(contact);
            }
        }
    }

    Contact getContact() {
        return contact;
    }

    boolean isShowInactiveOmemo() {
        return showInactiveOmemo;
    }

    void toggleShowInactiveOmemo() {
        showInactiveOmemo = !showInactiveOmemo;
        updateView();
    }

    boolean isShowDynamicTags() {
        return showDynamicTags;
    }

    String getMessageFingerprint() {
        return messageFingerprint;
    }

    OnCheckedChangeListener getSendPresenceListener() {
        return mOnSendCheckedChange;
    }

    OnCheckedChangeListener getReceivePresenceListener() {
        return mOnReceiveCheckedChange;
    }

    void onDetailsAccountClicked(final View view) {
        final var contact = this.contact;
        if (contact == null) {
            return;
        }
        switchToAccount(contact.getAccount());
    }

    void onAvatarClicked(final View view) {
        final var contact = this.contact;
        if (contact == null) {
            return;
        }
        final var avatar = contact.getAvatar();
        if (avatar == null) {
            return;
        }
        final var intent = new Intent(this, ViewProfilePictureActivity.class);
        intent.setData(Uri.fromParts("avatar", avatar, null));
        intent.putExtra(ViewProfilePictureActivity.EXTRA_DISPLAY_NAME, contact.getDisplayName());
        startActivity(intent);
    }

    void onAddToAddressBookClick(final View view) {
        if (QuickConversationsService.isContactListIntegration(this)) {
            final Uri systemAccount = contact.getSystemAccount();
            if (systemAccount == null) {
                checkContactPermissionAndShowAddDialog();
            } else {
                final Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setData(systemAccount);
                try {
                    startActivity(intent);
                } catch (final ActivityNotFoundException e) {
                    Toast.makeText(
                                    this,
                                    R.string.no_application_found_to_view_contact,
                                    Toast.LENGTH_SHORT)
                            .show();
                }
            }
        } else {
            Toast.makeText(
                            this,
                            R.string.contact_list_integration_not_available,
                            Toast.LENGTH_SHORT)
                    .show();
        }
    }

    public void onBackendConnected() {
        if (accountJid != null && contactJid != null) {
            Account account = xmppConnectionService.findAccountByJid(accountJid);
            if (account == null) {
                return;
            }
            this.contact = account.getRoster().getContact(contactJid);
            account.getAxolotlService().fetchDeviceIds(contact.getAddress());
            if (mPendingFingerprintVerificationUri != null) {
                processFingerprintVerification(mPendingFingerprintVerificationUri);
                mPendingFingerprintVerificationUri = null;
            }
            updateView();
        }
    }

    @Override
    public void onKeyStatusUpdated(AxolotlService.FetchStatus report) {
        refreshUi();
    }

    @Override
    protected void processFingerprintVerification(final MiniUri.Xmpp uri) {
        if (contact != null
                && contact.getAddress().asBareJid().equals(uri.asJid())
                && uri.hasOmemoFingerprints()) {
            xmppConnectionService.verifyFingerprints(
                    contact.getAccount(),
                    contact.getAddress(),
                    uri.getOmemoFingerprints(),
                    outcome -> runOnUiThread(() -> toastVerify(outcome)));
        } else {
            Toast.makeText(this, R.string.invalid_barcode, Toast.LENGTH_SHORT).show();
        }
    }
}
