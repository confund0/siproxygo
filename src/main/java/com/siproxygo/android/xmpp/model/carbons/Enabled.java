package com.siproxygo.android.xmpp.model.carbons;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Enabled extends Extension {

    public Enabled() {
        super(Enabled.class);
    }
}
