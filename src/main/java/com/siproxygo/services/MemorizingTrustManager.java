/* MemorizingTrustManager - a TrustManager which asks the user about invalid
 *  certificates and memorizes their decision.
 *
 * Copyright (c) 2010 Georg Lukas <georg@op-co.de>
 *
 * MemorizingTrustManager.java contains the actual trust manager.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package com.siproxygo.services;

import android.app.Application;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.util.Log;
import androidx.appcompat.app.AppCompatActivity;
import de.gultsch.common.TrustManagers;
import com.siproxygo.Config;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.X509Certificate;
import java.util.Enumeration;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.net.ssl.X509TrustManager;

public class MemorizingTrustManager {

    static final String NO_TRUST_ANCHOR = "Trust anchor for certification path not found.";
    private static final Logger LOGGER = Logger.getLogger(MemorizingTrustManager.class.getName());
    static String KEYSTORE_DIR = "KeyStore";
    static String KEYSTORE_FILE = "KeyStore.bks";
    Context master;
    NotificationManager notificationManager;
    private File keyStoreFile;
    private KeyStore appKeyStore;
    private final X509TrustManager defaultTrustManager;

    public MemorizingTrustManager(
            final Context context, final X509TrustManager defaultTrustManager) {
        init(context);
        this.defaultTrustManager = defaultTrustManager;
    }

    public MemorizingTrustManager(final Context context) {
        init(context);
        try {
            this.defaultTrustManager = TrustManagers.createForAndroidVersion(context);
        } catch (final NoSuchAlgorithmException
                | KeyStoreException
                | CertificateException
                | IOException e) {
            throw new RuntimeException(e);
        }
    }

    void init(final Context context) {
        master = context;
        notificationManager = master.getSystemService(NotificationManager.class);

        final Application app =
                switch (context) {
                    case Application application -> application;
                    case Service service -> service.getApplication();
                    case AppCompatActivity appCompatActivity -> appCompatActivity.getApplication();
                    default ->
                            throw new ClassCastException(
                                    "MemorizingTrustManager context must be either Activity or"
                                            + " Service!");
                };

        final var dir = app.getDir(KEYSTORE_DIR, Context.MODE_PRIVATE);
        keyStoreFile = new File(dir + File.separator + KEYSTORE_FILE);

        appKeyStore = loadAppKeyStore();
    }

    public Enumeration<String> getCertificates() {
        try {
            return appKeyStore.aliases();
        } catch (final KeyStoreException e) {
            throw new RuntimeException(e);
        }
    }

    public void deleteCertificate(String alias) throws KeyStoreException {
        appKeyStore.deleteEntry(alias);
        keyStoreUpdated();
    }

    KeyStore loadAppKeyStore() {
        final KeyStore ks;
        try {
            ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
        } catch (final KeyStoreException
                | IOException
                | NoSuchAlgorithmException
                | CertificateException e) {
            LOGGER.log(Level.SEVERE, "getAppKeyStore()", e);
            return null;
        }
        try (final var fileInputStream = new FileInputStream(keyStoreFile)) {
            ks.load(fileInputStream, "MTM".toCharArray());
        } catch (final Exception e) {
            LOGGER.log(Level.SEVERE, "getAppKeyStore(" + keyStoreFile + ")", e);
        }
        return ks;
    }

    void keyStoreUpdated() {
        try (final var fos = new FileOutputStream(keyStoreFile)) {
            appKeyStore.store(fos, "MTM".toCharArray());
        } catch (final Exception e) {
            LOGGER.log(Level.SEVERE, "storeCert(" + keyStoreFile + ")", e);
        }
    }

    private boolean isCertKnown(final X509Certificate cert) {
        if (appKeyStore == null) {
            return false;
        }
        final String alias;
        try {
            alias = appKeyStore.getCertificateAlias(cert);
        } catch (final KeyStoreException e) {
            return false;
        }
        if (alias == null) {
            return false;
        }
        try {
            cert.checkValidity();
            return true;
        } catch (final CertificateExpiredException | CertificateNotYetValidException e) {
            LOGGER.log(
                    Level.INFO,
                    "isCertKnown: stored certificate '" + alias + "' is not currently valid",
                    e);
            return false;
        }
    }

    private void checkCertTrusted(
            X509Certificate[] chain, String authType, String domain, boolean isServer)
            throws CertificateException {
        LOGGER.log(
                Level.FINE, "checkCertTrusted(" + chain + ", " + authType + ", " + isServer + ")");
        if (chain == null || chain.length == 0) {
            throw new IllegalArgumentException("null or zero-length certificate chain");
        }
        if (isCertKnown(chain[0])) {
            LOGGER.log(Level.INFO, "checkCertTrusted: accepting cert already stored in keystore");
            return;
        }
        if (defaultTrustManager == null) {
            throw new CertificateException(new CertPathValidatorException(NO_TRUST_ANCHOR));
        }
        if (isServer) {
            this.defaultTrustManager.checkServerTrusted(chain, authType);
        } else {
            this.defaultTrustManager.checkClientTrusted(chain, authType);
        }
    }

    private X509Certificate[] getAcceptedIssuers() {
        return defaultTrustManager == null
                ? new X509Certificate[0]
                : defaultTrustManager.getAcceptedIssuers();
    }

    public X509TrustManager getNonInteractive(String domain) {
        return new NonInteractiveMemorizingTrustManager(domain);
    }

    public X509TrustManager getNonInteractive() {
        return new NonInteractiveMemorizingTrustManager(null);
    }

    private class NonInteractiveMemorizingTrustManager implements X509TrustManager {

        private final String domain;

        public NonInteractiveMemorizingTrustManager(String domain) {
            this.domain = domain;
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
            MemorizingTrustManager.this.checkCertTrusted(chain, authType, domain, false);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType)
                throws CertificateException {
            MemorizingTrustManager.this.checkCertTrusted(chain, authType, domain, true);
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return MemorizingTrustManager.this.getAcceptedIssuers();
        }
    }
}
