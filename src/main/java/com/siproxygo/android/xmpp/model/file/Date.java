package com.siproxygo.android.xmpp.model.file;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Date extends Extension {
    public Date() {
        super(Date.class);
    }
}
