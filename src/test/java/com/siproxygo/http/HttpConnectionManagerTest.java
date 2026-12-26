package com.siproxygo.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.Jid;
import java.io.IOException;
import java.net.Proxy;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class HttpConnectionManagerTest {

    @Test
    public void noProxySetReturnsNull() throws Exception {
        assertNull(HttpConnectionManager.getProxy(accountsWithProxy("")));
    }

    @Test
    public void socks5BuildsSocksProxy() throws Exception {
        final Proxy proxy = HttpConnectionManager.getProxy(accountsWithProxy("socks5://10.0.0.1:1080"));
        assertEquals(Proxy.Type.SOCKS, proxy.type());
        assertEquals(1080, ((java.net.InetSocketAddress) proxy.address()).getPort());
    }

    @Test
    public void socks5hBuildsSocksProxy() throws Exception {
        final Proxy proxy =
                HttpConnectionManager.getProxy(accountsWithProxy("socks5h://10.0.0.1:1080"));
        assertEquals(Proxy.Type.SOCKS, proxy.type());
    }

    @Test
    public void httpBuildsHttpProxy() throws Exception {
        final Proxy proxy = HttpConnectionManager.getProxy(accountsWithProxy("http://10.0.0.1:8118"));
        assertEquals(Proxy.Type.HTTP, proxy.type());
    }

    @Test
    public void credentialsInUrlFailInsteadOfGoingUnproxied() throws Exception {
        final Account account = new Account(Jid.of("alice@example.org"), "pw");
        account.setProxyType("socks5h");
        account.setProxyHost("10.0.0.1");
        account.setProxyPort(1080);
        account.setProxyUser("user");
        account.setProxyPassword("secret");
        final var accounts = List.of(account);
        assertThrows(IOException.class, () -> HttpConnectionManager.getProxy(accounts));
    }

    private static List<Account> accountsWithProxy(final String url) {
        final Account account = new Account(Jid.of("alice@example.org"), "pw");
        if (!url.isEmpty()) {
            final var uri = java.net.URI.create(url);
            account.setProxyType(uri.getScheme());
            account.setProxyHost(uri.getHost());
            account.setProxyPort(uri.getPort());
        }
        return List.of(account);
    }
}
