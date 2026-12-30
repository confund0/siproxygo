package com.siproxygo.bisat;

import android.content.Context;
import android.security.KeyChain;
import android.security.KeyChainException;
import java.io.ByteArrayOutputStream;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.X509Certificate;

final class KeyChainClientKey implements GoGlue.ClientKey {

    private final Context context;
    final String alias;

    KeyChainClientKey(final Context context, final String alias) {
        this.context = context;
        this.alias = alias;
    }

    @Override
    public byte[] chainDER() throws Exception {
        final X509Certificate[] chain = KeyChain.getCertificateChain(context, alias);
        if (chain == null || chain.length == 0) {
            throw new KeyChainException("no certificate chain for alias " + alias);
        }
        final ByteArrayOutputStream der = new ByteArrayOutputStream();
        for (final X509Certificate certificate : chain) {
            der.write(certificate.getEncoded());
        }
        return der.toByteArray();
    }

    @Override
    public byte[] sign(final byte[] message, final String algorithm) throws Exception {
        try {
            final PrivateKey key = KeyChain.getPrivateKey(context, alias);
            if (key == null) {
                throw new KeyChainException("no private key for alias " + alias);
            }
            final Signature signature = Signature.getInstance(algorithm);
            signature.initSign(key);
            signature.update(message);
            return signature.sign();
        } catch (final Exception e) {
            BisatLog.d(
                    "glue_client_key_sign_failed",
                    "alias",
                    alias,
                    "algorithm",
                    algorithm,
                    "error",
                    e.toString());
            throw e;
        }
    }
}
