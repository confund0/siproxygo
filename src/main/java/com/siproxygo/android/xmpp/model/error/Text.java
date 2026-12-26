package com.siproxygo.android.xmpp.model.error;

import com.siproxygo.xml.Namespace;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement(namespace = Namespace.XMPP_STANZAS)
public class Text extends Extension {

    public Text() {
        super(Text.class);
    }

    public Text(final String text) {
        this();
        this.setContent(text);
    }
}
