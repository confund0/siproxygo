package com.siproxygo.android.xmpp.model.muc.owner;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Destroy extends Extension {

    public Destroy() {
        super(Destroy.class);
    }
}
