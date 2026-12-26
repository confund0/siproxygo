package com.siproxygo.android.xmpp.model.up;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.ByteContent;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Push extends Extension implements ByteContent {

    public Push() {
        super(Push.class);
    }
}
