package com.siproxygo.android.xmpp.model.push;

import com.siproxygo.xmpp.Jid;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Disable extends Extension {

    public Disable() {
        super(Disable.class);
    }

    public void setJid(final Jid address) {
        this.setAttribute("jid", address);
    }

    public void setNode(final String node) {
        this.setAttribute("node", node);
    }
}
