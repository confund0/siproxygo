package com.siproxygo.android.xmpp.model.socks5;

import com.siproxygo.xmpp.Jid;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Activate extends Extension {

    public Activate() {
        super(Activate.class);
    }

    public Activate(final Jid jid) {
        this();
        this.setContent(jid.toString());
    }
}
