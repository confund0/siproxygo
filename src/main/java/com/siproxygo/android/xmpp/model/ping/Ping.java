package com.siproxygo.android.xmpp.model.ping;

import com.siproxygo.xml.Namespace;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement(namespace = Namespace.PING)
public class Ping extends Extension {

    public Ping() {
        super(Ping.class);
    }
}
