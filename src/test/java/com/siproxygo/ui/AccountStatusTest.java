package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;

import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.android.xmpp.model.stanza.Presence;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AccountStatusTest {

    private Account account() {
        return new Account(Jid.of("alice@example.org"), "pw");
    }

    private AccountStatus of(final Account.State state) {
        final Account account = account();
        account.setStatus(state);
        return AccountStatus.of(null, account);
    }

    @Test
    public void connecting() {
        final AccountStatus status = of(Account.State.CONNECTING);
        assertEquals(R.string.account_status_connecting, status.textResId);
        assertEquals(AccountStatus.Action.NONE, status.action);
    }

    @Test
    public void registrationSuccessfulLooksLikeConnecting() {
        final AccountStatus status = of(Account.State.REGISTRATION_SUCCESSFUL);
        assertEquals(R.string.account_status_connecting, status.textResId);
        assertEquals(AccountStatus.Action.NONE, status.action);
    }

    @Test
    public void disabledOffersEnable() {
        final AccountStatus status = of(Account.State.DISABLED);
        assertEquals(R.string.enable, status.textResId);
        assertEquals(AccountStatus.Action.ENABLE, status.action);
    }

    @Test
    public void missingLocalNetworkPermissionOffersGrant() {
        final AccountStatus status = of(Account.State.MISSING_LOCAL_NETWORK_PERMISSION);
        assertEquals(R.string.grant_permission, status.textResId);
        assertEquals(AccountStatus.Action.GRANT_PERMISSION, status.action);
    }

    @Test
    public void pendingOauthOffersNext() {
        final AccountStatus status = of(Account.State.PENDING_OAUTH_AUTHORIZATION);
        assertEquals(R.string.next, status.textResId);
        assertEquals(AccountStatus.Action.NONE, status.action);
    }

    @Test
    public void offlineOffersConnect() {
        final AccountStatus status = of(Account.State.OFFLINE);
        assertEquals(R.string.connect, status.textResId);
        assertEquals(AccountStatus.Action.CONNECT, status.action);
    }

    @Test
    public void onlineShowsOnline() {
        final Account account =
                new Account(Jid.of("alice@example.org"), "pw") {
                    @Override
                    public boolean isOnlineAndConnected() {
                        return true;
                    }
                };
        account.setStatus(Account.State.ONLINE);
        final AccountStatus status = AccountStatus.of(null, account);
        assertEquals(R.string.account_status_connected, status.textResId);
        assertEquals(AccountStatus.Action.NONE, status.action);
    }

    @Test
    public void proxyNotAvailableOnOrbotUrlOffersInstall() {
        final var context = RuntimeEnvironment.getApplication();
        final Account account = account();
        account.setProxyType("socks5");
        account.setProxyHost("127.0.0.1");
        account.setProxyPort(9050);
        account.setStatus(Account.State.PROXY_NOT_AVAILABLE);
        final AccountStatus status = AccountStatus.of(context, account);
        assertEquals(R.string.install_orbot, status.textResId);
        assertEquals(AccountStatus.Action.INSTALL_ORBOT, status.action);
    }

    @Test
    public void proxyNotAvailableOnOrbotUrlWithOrbotInstalledOffersStart() {
        final var context = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(context.getPackageManager()).addPackage("org.torproject.android");
        final Account account = account();
        account.setProxyType("socks5");
        account.setProxyHost("127.0.0.1");
        account.setProxyPort(9050);
        account.setStatus(Account.State.PROXY_NOT_AVAILABLE);
        final AccountStatus status = AccountStatus.of(context, account);
        assertEquals(R.string.start_orbot, status.textResId);
        assertEquals(AccountStatus.Action.START_ORBOT, status.action);
    }

    @Test
    public void tlsErrorWithOfferedSpkiOffersTrustCert() {
        final Account account = account();
        account.setOfferedSpki("ab".repeat(32));
        account.setStatus(Account.State.TLS_ERROR);
        final AccountStatus status = AccountStatus.of(null, account);
        assertEquals(R.string.trust_this_certificate, status.textResId);
        assertEquals(AccountStatus.Action.TRUST_CERT, status.action);
    }

    @Test
    public void tlsErrorWithoutOfferedSpkiOffersConnect() {
        final Account account = account();
        account.setStatus(Account.State.TLS_ERROR);
        final AccountStatus status = AccountStatus.of(null, account);
        assertEquals(R.string.connect, status.textResId);
        assertEquals(AccountStatus.Action.CONNECT, status.action);
    }

    @Test
    public void presenceColorPerStatus() {
        assertEquals(R.color.green_500, AccountStatus.presenceColorRes(Presence.Availability.CHAT));
        assertEquals(R.color.green_500, AccountStatus.presenceColorRes(Presence.Availability.ONLINE));
        assertEquals(R.color.orange_500, AccountStatus.presenceColorRes(Presence.Availability.AWAY));
        assertEquals(R.color.orange_500, AccountStatus.presenceColorRes(Presence.Availability.XA));
        assertEquals(R.color.red_500, AccountStatus.presenceColorRes(Presence.Availability.DND));
        assertEquals(0, AccountStatus.presenceColorRes(Presence.Availability.OFFLINE));
    }

    @Test
    public void downgradeAttackOffersAcceptViaLastErrorStatus() {
        final Account account = account();
        account.setStatus(Account.State.DOWNGRADE_ATTACK);
        account.setStatus(Account.State.OFFLINE);
        account.setPinnedMechanism(new com.siproxygo.crypto.sasl.Plain(account));
        final AccountStatus status = AccountStatus.of(null, account);
        assertEquals(R.string.accept, status.textResId);
        assertEquals(AccountStatus.Action.ACCEPT, status.action);
    }
}
