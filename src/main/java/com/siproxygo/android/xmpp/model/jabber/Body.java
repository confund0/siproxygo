package com.siproxygo.android.xmpp.model.jabber;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Body extends Extension {

    public Body() {
        super(Body.class);
    }

    public Body(final String content) {
        this();
        setContent(content);
    }

    public String getLang() {
        return this.getAttribute("xml:lang");
    }
}
