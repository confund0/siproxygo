package com.siproxygo.android.xmpp.model.jabber;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Priority extends Extension {

    public Priority() {
        super(Priority.class);
    }
}
