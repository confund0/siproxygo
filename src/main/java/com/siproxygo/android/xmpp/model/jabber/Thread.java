package com.siproxygo.android.xmpp.model.jabber;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Thread extends Extension {

    public Thread() {
        super(Thread.class);
    }
}
