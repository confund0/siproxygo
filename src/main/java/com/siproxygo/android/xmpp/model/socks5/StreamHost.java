package com.siproxygo.android.xmpp.model.socks5;

import com.siproxygo.xmpp.Jid;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement(name = "streamhost")
public class StreamHost extends Extension {

    public StreamHost() {
        super(StreamHost.class);
    }

    public Jid getJid() {
        return this.getAttributeAsJid("jid");
    }

    public String getHost() {
        return this.getAttribute("host");
    }

    public Integer getPort() {
        return this.getOptionalIntAttribute("port").orNull();
    }
}
