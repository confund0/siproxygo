package com.siproxygo.crypto.axolotl;

import android.util.Base64;
import android.util.Log;
import com.siproxygo.Config;
import com.siproxygo.xml.Element;
import com.siproxygo.xmpp.Jid;
import java.util.ArrayList;
import java.util.List;

public class XmppAxolotlMessage {
    public static final String CONTAINERTAG = "encrypted";
    private static final String HEADER = "header";
    private static final String SOURCEID = "sid";
    private static final String KEYTAG = "key";
    private static final String REMOTEID = "rid";
    private static final String IVTAG = "iv";
    private static final String PAYLOAD = "payload";

    private static final String KEYTYPE = "AES";
    private static final String CIPHERMODE = "AES/GCM/NoPadding";
    private static final String PROVIDER = "BC";
    private final List<AxolotlKey> keys;
    private final Jid from;
    private final int sourceDeviceId;
    private byte[] innerKey;
    private byte[] ciphertext = null;
    private byte[] iv = null;

    private XmppAxolotlMessage(final Element axolotlMessage, final Jid from)
            throws IllegalArgumentException {
        this.from = from;
        final var header = axolotlMessage.findChild(HEADER);
        if (header == null) {
            throw new IllegalArgumentException("Axolotl message missing header");
        }
        try {
            this.sourceDeviceId = Integer.parseInt(header.getAttribute(SOURCEID));
        } catch (final NumberFormatException e) {
            throw new IllegalArgumentException("invalid source id");
        }
        this.keys = new ArrayList<>();
        for (final var headerItem : header.getChildren()) {
            switch (headerItem.getName()) {
                case KEYTAG:
                    try {
                        int recipientId = Integer.parseInt(headerItem.getAttribute(REMOTEID));
                        byte[] key = Base64.decode(headerItem.getContent().trim(), Base64.DEFAULT);
                        boolean isPreKey = headerItem.getAttributeAsBoolean("prekey");
                        this.keys.add(
                                new AxolotlKey(recipientId, key, isPreKey));
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("invalid remote id");
                    }
                    break;
                case IVTAG:
                    if (this.iv != null) {
                        throw new IllegalArgumentException("Duplicate iv entry");
                    }
                    iv = Base64.decode(headerItem.getContent().trim(), Base64.DEFAULT);
                    break;
                default:
                    Log.w(Config.LOGTAG, "Unexpected element in header: " + headerItem);
                    break;
            }
        }
        if (iv == null) {
            throw new IllegalArgumentException("Did not find IV in header");
        }
        if (iv.length != 12 && iv.length != 16) {
            throw new IllegalArgumentException("Invalid IV length: " + iv.length);
        }
        final Element payloadElement =
                axolotlMessage.findChildEnsureSingle(PAYLOAD, AxolotlService.PEP_PREFIX);
        if (payloadElement != null) {
            ciphertext = Base64.decode(payloadElement.getContent().trim(), Base64.DEFAULT);
        }
    }

    public static XmppAxolotlMessage fromElement(final Element element, final Jid from) {
        return new XmppAxolotlMessage(element, from);
    }

    public static XmppAxolotlMessage fromElementOrNull(final Element element, final Jid from) {
        try {
            return fromElement(element, from);
        } catch (final Exception e) {
            return null;
        }
    }

    public byte[] getInnerKey() {
        return innerKey;
    }

    public byte[] getIV() {
        return this.iv;
    }

    public Element toElement() {
        Element encryptionElement = new Element(CONTAINERTAG, AxolotlService.PEP_PREFIX);
        Element headerElement = encryptionElement.addChild(HEADER);
        headerElement.setAttribute(SOURCEID, sourceDeviceId);
        for (AxolotlKey key : keys) {
            Element keyElement = new Element(KEYTAG);
            keyElement.setAttribute(REMOTEID, key.deviceId());
            if (key.prekey()) {
                keyElement.setAttribute("prekey", "true");
            }
            keyElement.setContent(Base64.encodeToString(key.key(), Base64.NO_WRAP));
            headerElement.addChild(keyElement);
        }
        headerElement.addChild(IVTAG).setContent(Base64.encodeToString(iv, Base64.NO_WRAP));
        if (ciphertext != null) {
            Element payload = encryptionElement.addChild(PAYLOAD);
            payload.setContent(Base64.encodeToString(ciphertext, Base64.NO_WRAP));
        }
        return encryptionElement;
    }

    public static class XmppAxolotlKeyTransportMessage {
        private final String fingerprint;
        private final byte[] key;
        private final byte[] iv;

        XmppAxolotlKeyTransportMessage(String fingerprint, byte[] key, byte[] iv) {
            this.fingerprint = fingerprint;
            this.key = key;
            this.iv = iv;
        }

        public String getFingerprint() {
            return fingerprint;
        }

        public byte[] getKey() {
            return key;
        }

        public byte[] getIv() {
            return iv;
        }
    }

    record AxolotlKey(int deviceId, byte[] key, boolean prekey) {}
}
