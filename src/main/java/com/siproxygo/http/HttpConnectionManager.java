package com.siproxygo.http;

import android.content.Context;
import android.util.Log;
import de.gultsch.common.TrustManagers;
import com.siproxygo.BuildConfig;
import com.siproxygo.Config;
import com.siproxygo.entities.Account;
import com.siproxygo.services.AbstractConnectionManager;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.TLSSocketFactory;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.security.KeyManagementException;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;
import okhttp3.OkHttpClient;
import okhttp3.Request;

public class HttpConnectionManager extends AbstractConnectionManager {

    public static final OkHttpClient OK_HTTP_CLIENT;

    static {
        OK_HTTP_CLIENT =
                new OkHttpClient.Builder()
                        .addInterceptor(chain -> {
                            final Request original = chain.request();
                            final Request modified =
                                    original.newBuilder()
                                            .header("User-Agent", getUserAgent())
                                            .build();
                            return chain.proceed(modified);
                        })
                        .build();
    }

    public static String getUserAgent() {
        return String.format("%s/%s", BuildConfig.APP_NAME, BuildConfig.VERSION_NAME);
    }

    public HttpConnectionManager(XmppConnectionService service) {
        super(service);
    }

    private static volatile boolean loggedProxyAuthUnsupported = false;

    public static Proxy getProxy(final List<Account> accounts) throws IOException {
        return toProxy(proxyUrl(accounts));
    }

    public static String proxyUrl(final List<Account> accounts) {
        for (final Account account : accounts) {
            if (!account.isEnabled()) {
                continue;
            }
            final String url = account.proxyUrl();
            if (!url.isEmpty()) {
                return url;
            }
        }
        return "";
    }

    public static Proxy toProxy(final String url) throws IOException {
        if (url.isEmpty()) {
            return null;
        }
        final URI uri;
        try {
            uri = new URI(url);
        } catch (final URISyntaxException e) {
            return null;
        }
        if (uri.getUserInfo() != null) {
            if (!loggedProxyAuthUnsupported) {
                loggedProxyAuthUnsupported = true;
                Log.d(Config.LOGTAG, "event=app_http_proxy_auth");
            }
            throw new IOException("proxy URL with credentials is not supported");
        }
        final Proxy.Type type =
                "http".equals(uri.getScheme()) ? Proxy.Type.HTTP : Proxy.Type.SOCKS;
        final InetSocketAddress address =
                InetSocketAddress.createUnresolved(uri.getHost(), uri.getPort());
        return new Proxy(type, address);
    }

    public static OkHttpClient okHttpClient(final Context context) {
        final OkHttpClient.Builder builder = HttpConnectionManager.OK_HTTP_CLIENT.newBuilder();
        try {
            final X509TrustManager trustManager = TrustManagers.createForAndroidVersion(context);
            final SSLSocketFactory socketFactory =
                    new TLSSocketFactory(new X509TrustManager[] {trustManager}, context);
            builder.sslSocketFactory(socketFactory, trustManager);
        } catch (final IOException
                | KeyManagementException
                | NoSuchAlgorithmException
                | KeyStoreException
                | CertificateException e) {
            Log.d(Config.LOGTAG, "not reconfiguring service to work with bundled LetsEncrypt");
            throw new RuntimeException(e);
        }
        return builder.build();
    }
}
