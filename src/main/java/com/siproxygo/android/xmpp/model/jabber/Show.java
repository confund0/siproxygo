package com.siproxygo.android.xmpp.model.jabber;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Show extends Extension {
    public Show() {
        super(Show.class);
    }
}
