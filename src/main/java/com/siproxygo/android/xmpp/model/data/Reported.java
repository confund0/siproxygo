package com.siproxygo.android.xmpp.model.data;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Reported extends Extension {

    public Reported() {
        super(Reported.class);
    }
}
