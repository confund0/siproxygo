package com.siproxygo.android.xmpp.model.version;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Name extends Extension {

    public Name() {
        super(Name.class);
    }

    public Name(final String name) {
        this();
        this.setContent(name);
    }
}
