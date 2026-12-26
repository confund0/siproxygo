package com.siproxygo.android.xmpp.model.file;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Length extends Extension {

    public Length() {
        super(Length.class);
    }
}
