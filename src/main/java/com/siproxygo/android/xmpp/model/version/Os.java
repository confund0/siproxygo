package com.siproxygo.android.xmpp.model.version;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Os extends Extension {

    public Os() {
        super(Os.class);
    }

    public Os(final String os) {
        this();
        this.setContent(os);
    }
}
