package com.siproxygo.android.xmpp.model.jabber;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Subject extends Extension {

    public Subject() {
        super(Subject.class);
    }

    public Subject(final String subject) {
        this();
        this.setContent(subject);
    }
}
