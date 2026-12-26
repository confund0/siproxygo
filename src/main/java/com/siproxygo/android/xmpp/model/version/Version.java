package com.siproxygo.android.xmpp.model.version;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Version extends Extension {

    public Version() {
        super(Version.class);
    }

    public Version(final String version) {
        this();
        this.setContent(version);
    }
}
