package com.siproxygo.android.xmpp.model.pgp;

import com.siproxygo.xml.Namespace;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement(name = "x", namespace = Namespace.PGP_SIGNED)
public class Signed extends Extension {

    public Signed() {
        super(Signed.class);
    }

    public Signed(final String signature) {
        this();
        this.setContent(signature);
    }
}
